package stockapp;

import io.github.cdimascio.dotenv.Dotenv;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import stockapp.web.AccessGuard;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Application configuration, resolved once at startup.
 *
 * <p>Values are read in this order, first hit wins:
 * <ol>
 *   <li>JVM system properties ({@code -Dserver.port=9000}) - handy for tests</li>
 *   <li>OS environment variables</li>
 *   <li>the nearest {@code .env} file at or above the working directory</li>
 *   <li>the built-in default</li>
 * </ol>
 *
 * <p>The {@code .env} lookup walks up from the working directory instead of
 * hard-coding {@code "../"}, so the app behaves identically whether it is
 * started from the repository root, from {@code demo/}, or from a packaged jar
 * somewhere else entirely.
 */
public final class Config {

    // Declared first: static fields initialise in order, and the lookups below
    // can already need to warn.
    private static final Logger log = LoggerFactory.getLogger(Config.class);

    private static final Dotenv DOTENV = loadDotenv();

    // --- Database -----------------------------------------------------------
    public static final String DB_URL = get("DB_URL", "jdbc:postgresql://localhost:5433/postgres");
    public static final String DB_USERNAME = get("DB_USERNAME", "postgres");
    public static final String DB_PASSWORD = get("DB_PASSWORD", "");
    public static final int DB_POOL_SIZE = getInt("DB_POOL_SIZE", 8);

    // --- eToro --------------------------------------------------------------
    /**
     * Static keys from Settings &gt; Trading &gt; API Key Management. Read
     * permission is enough; this app never places an order through eToro.
     * Optional - the feature hides itself when they are absent.
     */
    public static final String ETORO_API_KEY = get("ETORO_API_KEY", "");
    public static final String ETORO_USER_KEY = get("ETORO_USER_KEY", "");
    /** Demo and Real are separate environments with separate keys. */
    public static final boolean ETORO_DEMO = getBool("ETORO_DEMO", false);

    // --- Server -------------------------------------------------------------
    public static final int SERVER_PORT = getInt("SERVER_PORT", 9090);

    // --- Phone access -------------------------------------------------------
    /**
     * Access from the owner's phone through Tailscale Serve: this machine's
     * name on the tailnet (mac.example.ts.net) and the Tailscale login that may
     * use it. Off unless both are set; see web/AccessGuard.
     */
    public static final String TAILSCALE_HOST = get("TAILSCALE_HOST", "");
    public static final String TAILSCALE_LOGIN = get("TAILSCALE_LOGIN", "");

    // --- Enable Banking -----------------------------------------------------
    /**
     * Bank account balances through Enable Banking. Optional - the feature
     * hides itself when these are absent. The application ID and its private
     * key (the .pem the control panel downloads) come from the Enable Banking
     * control panel. Keep the key file outside the repository.
     */
    public static final String ENABLE_BANKING_APP_ID = get("ENABLE_BANKING_APP_ID", "");
    public static final String ENABLE_BANKING_KEY_FILE = get("ENABLE_BANKING_KEY_FILE", "");
    public static final String ENABLE_BANKING_API_URL =
            trimTrailingSlash(get("ENABLE_BANKING_API_URL", "https://api.enablebanking.com"));
    /** Banks are listed for this country. */
    public static final String ENABLE_BANKING_COUNTRY = get("ENABLE_BANKING_COUNTRY", "NO");
    /**
     * Where the bank sends the browser after BankID. It must also be registered
     * on the application in the control panel. If Enable Banking will not take
     * a localhost address, register https://enablebanking.com/ there and here,
     * and paste the address you land on into Moneyball instead.
     */
    public static final String ENABLE_BANKING_REDIRECT_URL = get("ENABLE_BANKING_REDIRECT_URL",
            "http://localhost:" + SERVER_PORT + "/api/holdings/banks/callback");

    private Config() {
    }

    /**
     * Warns about settings that will fail later. Nothing is required: eToro and
     * bank balances hide themselves when their keys are absent.
     */
    public static void validate() {
        if (DB_PASSWORD.isBlank()) {
            log.warn("DB_PASSWORD is empty; the database connection will likely fail.");
        }
        if (TAILSCALE_HOST.isBlank() != TAILSCALE_LOGIN.isBlank()) {
            log.warn("Phone access is off: set both TAILSCALE_HOST and TAILSCALE_LOGIN.");
        }
    }

    /** The startup configuration. Never contains a secret. */
    public static String summary() {
        return """
                  database : %s (user %s, pool %d)
                  eToro    : %s
                  banks    : %s
                  phone    : %s
                  port     : %d"""
                .formatted(DB_URL, DB_USERNAME, DB_POOL_SIZE,
                        ETORO_API_KEY.isBlank() ? "off" : "on",
                        ENABLE_BANKING_APP_ID.isBlank() ? "off" : "on",
                        AccessGuard.remoteAccess(TAILSCALE_HOST, TAILSCALE_LOGIN) ? "on" : "off",
                        SERVER_PORT);
    }

    // --- Lookup -------------------------------------------------------------

    static String get(String key, String defaultValue) {
        String fromSystemProperty = System.getProperty(toPropertyKey(key));
        if (isSet(fromSystemProperty)) {
            return fromSystemProperty;
        }
        String fromEnv = System.getenv(key);
        if (isSet(fromEnv)) {
            return fromEnv;
        }
        String fromDotenv = DOTENV == null ? null : DOTENV.get(key);
        return isSet(fromDotenv) ? fromDotenv : defaultValue;
    }

    static int getInt(String key, int defaultValue) {
        String raw = get(key, String.valueOf(defaultValue));
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            log.warn("{}=\"{}\" is not a number; using {}.", key, raw, defaultValue);
            return defaultValue;
        }
    }

    static boolean getBool(String key, boolean defaultValue) {
        String raw = get(key, String.valueOf(defaultValue)).trim();
        return raw.equalsIgnoreCase("true") || raw.equals("1") || raw.equalsIgnoreCase("yes");
    }

    /** DB_POOL_SIZE -> db.pool.size */
    private static String toPropertyKey(String envKey) {
        return envKey.toLowerCase().replace('_', '.');
    }

    private static boolean isSet(String value) {
        return value != null && !value.isBlank();
    }

    private static String trimTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    /** Walks up from the working directory looking for a .env file. */
    private static Dotenv loadDotenv() {
        Path dir = Paths.get("").toAbsolutePath();
        for (int depth = 0; dir != null && depth < 5; depth++, dir = dir.getParent()) {
            if (Files.isRegularFile(dir.resolve(".env"))) {
                return Dotenv.configure()
                        .directory(dir.toString())
                        .ignoreIfMalformed()
                        .ignoreIfMissing()
                        .load();
            }
        }
        return Dotenv.configure().ignoreIfMissing().load();
    }
}
