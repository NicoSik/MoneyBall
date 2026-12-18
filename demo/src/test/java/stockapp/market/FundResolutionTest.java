package stockapp.market;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.jupiter.api.Test;
import stockapp.market.InstrumentResolver.Resolution;
import stockapp.market.InstrumentResolver.Status;
import stockapp.yahoo.YahooClient;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Telling a fund's share classes apart, against canned Yahoo answers. The KLP
 * classes and NAVs are the real ones of 16 December 2026, in Yahoo's order.
 */
class FundResolutionTest {

    private static final String KLP = "KLP AksjeGlobal Indeks";
    private static final String ISIN = "NO0010582984";

    private final Map<String, List<String>> searches = new HashMap<>();
    private final Map<String, String> quotes = new HashMap<>();
    private final List<String> searched = new ArrayList<>();

    private final InstrumentResolver resolver = new InstrumentResolver(new YahooClient(
            new OkHttpClient.Builder().addInterceptor(chain -> {
                String query = chain.request().url().queryParameter("q");
                String json;
                if (query != null) {
                    searched.add(query);
                    json = searches.getOrDefault(query, List.of()).stream()
                            .map(symbol -> "{\"symbol\":\"" + symbol + "\",\"quoteType\":\"MUTUALFUND\"}")
                            .collect(Collectors.joining(",", "{\"quotes\":[", "]}"));
                } else {
                    List<String> path = chain.request().url().pathSegments();
                    json = quotes.getOrDefault(path.get(path.size() - 1), "{}");
                }
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                        .code(200).message("OK")
                        .body(ResponseBody.create(json, MediaType.get("application/json"))).build();
            }).build()), FundResolutionTest::toNok);

    /** 1 EUR = 11 NOK, 1 DKK = 1.5 NOK; no other rate is known. */
    private static BigDecimal toNok(BigDecimal amount, String currency) {
        return switch (currency) {
            case "NOK" -> amount;
            case "EUR" -> amount.multiply(new BigDecimal("11"));
            case "DKK" -> amount.multiply(new BigDecimal("1.5"));
            default -> null;
        };
    }

    private void fund(String query, String symbol, String name, String currency, double nav) {
        searches.computeIfAbsent(query, key -> new ArrayList<>()).add(symbol);
        quotes.put(symbol, """
                {"chart":{"result":[{"meta":{"symbol":"%s","longName":"%s","currency":"%s",
                "regularMarketPrice":%s}}]}}""".formatted(symbol, name, currency, nav));
    }

    private void klpClasses() {
        fund(KLP, "0P00001BHH.IR", "KLP Valutasikret P", "NOK", 4953.30);
        fund(KLP, "0P0001R2RD.IR", "KLP S-100", "NOK", 1520.61);
        fund(KLP, "0P000018EN.IR", "KLP Valutasikret S-1", "NOK", 5481.07);
        fund(KLP, "0P0001OPBL.IR", "KLP N", "NOK", 1854.31);
        fund(KLP, "0P00018V9L.IR", "KLP P", "NOK", 3868.99);
        fund(KLP, "0P0001OPBM.IR", "KLP Valutasikret N", "NOK", 1688.69);
        fund(KLP, "0P0001R2RJ.IR", "KLP Valutasikret S-100", "NOK", 1654.64);
    }

    private static BigDecimal nav(String value) {
        return new BigDecimal(value);
    }

    @Test
    void twoClassesThatBothFitGoToAPersonWithTheClosestSuggested() {
        klpClasses();
        Resolution found = resolver.resolveFund(null, KLP, "NOK", nav("1654.64"));
        assertEquals(Status.NEEDS_REVIEW, found.status());
        assertEquals("0P0001R2RJ.IR", found.symbol(), "the seventh result, not the sixth");
        assertTrue(found.note().contains("KLP Valutasikret N"), found.note());
    }

    @Test
    void theOnlyClassThatFitsIsStillOnlyASuggestion() {
        // Yahoo lists at most seven classes, and not the same ones every time,
        // so the right one can be missing while a neighbour fits.
        klpClasses();
        Resolution found = resolver.resolveFund(null, KLP, "NOK", nav("3868.99"));
        assertEquals(Status.NEEDS_REVIEW, found.status());
        assertEquals("0P00018V9L.IR", found.symbol());
    }

    @Test
    void anIsinYahooKnowsSettlesItWithoutTheName() {
        klpClasses();
        fund(ISIN, "0P0000PS3V.IR", "DNB Global Index A", "NOK", 859.64);
        Resolution found = resolver.resolveFund(" no0010582984 ", KLP, "NOK", nav("859.64"));
        assertEquals(Status.CONFIRMED, found.status());
        assertEquals("0P0000PS3V.IR", found.symbol());
        assertEquals(List.of(ISIN), searched);
    }

    @Test
    void anIsinWhoseNavDisagreesIsReviewedNotReplacedByAName() {
        klpClasses();
        fund(ISIN, "0P0000PS3V.IR", "DNB Global Index A", "NOK", 859.64);
        Resolution found = resolver.resolveFund(ISIN, KLP, "NOK", nav("3868.99"));
        assertEquals(Status.NEEDS_REVIEW, found.status());
        assertEquals("0P0000PS3V.IR", found.symbol());
        assertEquals(List.of(ISIN), searched);
    }

    @Test
    void anIsinYahooDoesNotKnowIsNeverConfirmedByNameAlone() {
        klpClasses();
        Resolution found = resolver.resolveFund(ISIN, KLP, "NOK", nav("3868.99"));
        assertEquals(Status.NEEDS_REVIEW, found.status());
        assertEquals("0P00018V9L.IR", found.symbol());
    }

    @Test
    void aClassInAnotherCurrencyIsNeverPreferred() {
        fund("Fund", "0PDK.CO", "Fund DKK", "DKK", 100.0);
        fund("Fund", "0PNO.IR", "Fund NOK", "NOK", 103.0);
        Resolution found = resolver.resolveFund(null, "Fund", "NOK", nav("100"));
        assertEquals("0PNO.IR", found.symbol());
    }

    @Test
    void nothingFoundIsUnresolved() {
        assertEquals(Status.UNRESOLVED, resolver.resolveFund(null, "Nothing", "NOK", nav("1")).status());
    }

    @Test
    void anIsinIsRecognisedByItsShape() {
        assertTrue(InstrumentResolver.isIsin(" no0010582984 "));
        assertFalse(InstrumentResolver.isIsin("NO001058298"));
        assertFalse(InstrumentResolver.isIsin(null));
    }

    // --- funds priced in another currency -------------------------------------

    private static final String EURO_ISIN = "LU0261952682";

    @Test
    void aEuroFundIsProvenByItsNavConvertedToNok() {
        fund(EURO_ISIN, "0PEUR.F", "Euro 50 A-Acc", "EUR", 28.11);
        Resolution found = resolver.resolveFund(EURO_ISIN, "Euro 50", "NOK", nav("309.21"));
        assertEquals(Status.CONFIRMED, found.status());
        assertEquals("EUR", found.currency(), "the price is in euro, and must be stored as such");
        assertEquals(28.11, found.livePrice());
    }

    @Test
    void aNavThatOnlyMatchesUnconvertedIsNotProof() {
        fund(EURO_ISIN, "0PEUR.F", "Euro 50 A-Acc", "EUR", 28.11);
        assertEquals(Status.NEEDS_REVIEW,
                resolver.resolveFund(EURO_ISIN, "Euro 50", "NOK", nav("28.11")).status());
    }

    @Test
    void aFundWithoutAnExchangeRateIsNotConfirmed() {
        fund(EURO_ISIN, "0PJPY.T", "Yen class", "JPY", 100.0);
        Resolution found = resolver.resolveFund(EURO_ISIN, "Yen", "NOK", nav("100"));
        assertEquals(Status.NEEDS_REVIEW, found.status());
        assertTrue(found.note().contains("JPY"), found.note());
    }

    @Test
    void aEuroFundFoundByNameIsStillOnlyASuggestion() {
        fund("Euro", "0PEUR.F", "Euro 50 A-Acc", "EUR", 28.11);
        Resolution found = resolver.resolveFund(null, "Euro", "NOK", nav("309.21"));
        assertEquals(Status.NEEDS_REVIEW, found.status());
        assertEquals("0PEUR.F", found.symbol());
    }
}
