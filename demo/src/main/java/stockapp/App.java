package stockapp;

import io.javalin.Javalin;
import io.javalin.http.staticfiles.Location;
import okhttp3.OkHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import stockapp.enablebanking.EnableBankingClient;
import stockapp.etoro.EtoroClient;
import stockapp.market.InstrumentResolver;
import stockapp.norgesbank.NorgesBankClient;
import stockapp.repo.AccountRepo;
import stockapp.repo.BankLinkRepo;
import stockapp.repo.ClosingPriceRepo;
import stockapp.repo.FxRepo;
import stockapp.repo.InstrumentRepo;
import stockapp.service.EtoroSyncService;
import stockapp.service.FxService;
import stockapp.service.HoldingsHistorySync;
import stockapp.service.ImportService;
import stockapp.service.BankSyncService;
import stockapp.service.Scheduler;
import stockapp.service.ValuationService;
import stockapp.web.AccessGuard;
import stockapp.web.AggregatorApi;
import stockapp.web.Api;
import stockapp.web.ErrorHandlers;
import stockapp.web.GsonMapper;
import stockapp.web.HousingApi;
import stockapp.yahoo.YahooClient;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Entry point: builds the object graph, seeds first-run data, starts the server.
 *
 * <p>Startup is ordered so that a misconfiguration is reported before anything
 * expensive happens - credentials, then the database, then the network.
 */
public final class App {

    private static final Logger log = LoggerFactory.getLogger(App.class);

    /**
     * Loopback only - Jetty's default is every interface. The app serves real
     * holdings, and AccessGuard trusts the identity headers Tailscale Serve
     * adds only because nothing else on the network can reach this port.
     */
    private static final String BIND_HOST = "127.0.0.1";


    public static void main(String[] args) {
        banner();
        Config.validate();
        log.info("Configuration:\n{}", Config.summary());

        Db db = new Db();
        db.migrate();

        // One HTTP client for every upstream: each API client derives its own
        // timeouts from it, but they share a connection pool and dispatcher.
        OkHttpClient http = new OkHttpClient();

        // Real holdings from DNB, Nordnet and eToro, valued in NOK: prices from
        // Yahoo, exchange rates from Norges Bank.
        AccountRepo accountRepo = new AccountRepo(db);
        InstrumentRepo instrumentRepo = new InstrumentRepo(db);
        FxRepo fxRepo = new FxRepo(db);
        ClosingPriceRepo closingPrices = new ClosingPriceRepo(db);
        YahooClient yahoo = new YahooClient(http);
        FxService fxService = new FxService(new NorgesBankClient(http), fxRepo);
        InstrumentResolver resolver = new InstrumentResolver(yahoo, fxService::toNok);
        ImportService importService = new ImportService(accountRepo, instrumentRepo, resolver);
        ValuationService valuation = new ValuationService(accountRepo, closingPrices, yahoo, fxService);
        // Fills in the closes and rates the value history is computed from.
        HoldingsHistorySync historySync = new HoldingsHistorySync(accountRepo, closingPrices, yahoo, fxService);

        // eToro is the one broker here with a real personal API, so its holdings
        // arrive live rather than through a file. Optional: absent keys simply
        // hide the feature.
        EtoroClient etoroClient = new EtoroClient(http);
        EtoroSyncService etoroSync = new EtoroSyncService(etoroClient, accountRepo, instrumentRepo, fxService);

        // Bank balances through Enable Banking, consented with BankID at the
        // bank. Optional like eToro: without an application ID and key file
        // the feature hides itself.
        EnableBankingClient enableBanking = new EnableBankingClient(http, Config.ENABLE_BANKING_API_URL,
                Config.ENABLE_BANKING_APP_ID, keyFile(Config.ENABLE_BANKING_KEY_FILE));
        BankSyncService bankSync = new BankSyncService(enableBanking, new BankLinkRepo(db), accountRepo,
                instrumentRepo, fxService, Config.ENABLE_BANKING_COUNTRY, Config.ENABLE_BANKING_REDIRECT_URL);
        if (!Config.ENABLE_BANKING_APP_ID.isBlank() && !enableBanking.configured()) {
            // Otherwise a mistyped path just makes the feature vanish without a word.
            log.warn("Bank balances are off: ENABLE_BANKING_KEY_FILE ({}) is not a readable file.",
                    Config.ENABLE_BANKING_KEY_FILE.isBlank() ? "not set" : Config.ENABLE_BANKING_KEY_FILE);
        }

        Scheduler scheduler = new Scheduler(etoroSync, bankSync, historySync);
        scheduler.start();
        historySync.refreshInBackground();

        Api api = new Api();
        AggregatorApi aggregatorApi = new AggregatorApi(
                accountRepo, instrumentRepo, importService, valuation, historySync, yahoo, etoroSync, etoroClient, bankSync);
        HousingApi housingApi = new HousingApi(valuation);

        Javalin app = Javalin.create(config -> {
            config.jsonMapper(new GsonMapper());
            config.staticFiles.add(staticFiles -> {
                staticFiles.hostedPath = "/";
                staticFiles.directory = "/public";
                staticFiles.location = Location.CLASSPATH;
                // Force revalidation on every request. The default max-age=0 is
                // weak enough that browsers still serve ES modules from cache
                // after an edit, which makes a shipped change look like it never
                // happened. There is no CDN here and the files are a few KB, so
                // correctness beats caching.
                staticFiles.headers = Map.of(
                        "Cache-Control", "no-cache, must-revalidate");
            });
            // The UI is one page with a client-side router. Serving index.html
            // for any unmatched path is what makes /holdings and /housing work as
            // real URLs - shareable, bookmarkable, and correct on reload.
            config.spaRoot.addFile("/", "/public/index.html", Location.CLASSPATH);
            config.startup.showJavalinBanner = false;

            // Javalin 7 moved routing off the Javalin instance and into the
            // config block; handlers are registered against config.routes.
            ErrorHandlers.register(config.routes);
            new AccessGuard(Config.TAILSCALE_HOST, Config.TAILSCALE_LOGIN).register(config.routes);
            aggregatorApi.register(config.routes);
            housingApi.register(config.routes);
            // Registered last because Api ends with a /api/* catch-all.
            api.register(config.routes);
        });

        app.start(BIND_HOST, Config.SERVER_PORT);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            log.info("Stopping...");
            scheduler.close();
            app.stop();
            shutdown(http);
            db.close();
            log.info("Stopped");
        }, "moneyball-shutdown"));

        System.out.println();
        System.out.println("  Moneyball is running -> http://localhost:" + Config.SERVER_PORT);
        System.out.println("  Press Ctrl-C to stop.");
        System.out.println();
    }

    /** A key file path from .env, with a leading ~ expanded; null when unset. */
    private static Path keyFile(String configured) {
        if (configured == null || configured.isBlank()) {
            return null;
        }
        String path = configured.trim();
        if (path.startsWith("~/")) {
            path = System.getProperty("user.home") + path.substring(1);
        }
        return Path.of(path);
    }

    /** Releases the shared HTTP client's threads and pooled connections. */
    private static void shutdown(OkHttpClient http) {
        http.dispatcher().executorService().shutdown();
        http.connectionPool().evictAll();
        try {
            http.dispatcher().executorService().awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void banner() {
        System.out.println();
        System.out.println("  Moneyball - your holdings, bank balances and what a home would cost");
        System.out.println();
    }
}
