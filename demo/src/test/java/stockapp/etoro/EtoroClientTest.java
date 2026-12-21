package stockapp.etoro;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * How the portfolio is read when the account copies another trader.
 *
 * <p>{@code /aggregate-portfolio} lists only the positions opened by hand and
 * reports a copy trade as one summary with no positions. Read alone, it shows
 * a sliver of the account. {@code /pnl} lists the copied positions too.
 */
class EtoroClientTest {

    /** One stock opened by hand, one copy trade worth far more, as aggregate-portfolio reports them. */
    private static final String AGGREGATE_WITH_COPY = """
            {"accountCurrency":"USD",
             "accountTotals":{"accountTotalValue":1100.00,"accountAvailableCash":4.00,"accountCurrentPnl":50.00},
             "instrumentAggregates":[
               {"instrumentId":1001,"assetCurrency":"USD","netUnits":10,"avgLeverage":1,
                "netAvgOpenRate":7.5,"netInitialExposureAccountCurrency":75,
                "liquidationValueAccountCurrency":76.00,"pnlAssetCurrency":1.00}],
             "mirrors":[
               {"mirrorId":77,"mirrorAvailableCash":20.00,
                "mirrorTotals":{"mirrorLiquidationValue":1000.00}}]}
            """;

    /** The same account as /pnl reports it: the hand-opened stock and the copied positions. */
    private static final String PNL_WITH_COPY = """
            {"clientPortfolio":{"accountCurrencyId":1,"credit":4.00,
             "positions":[
               {"instrumentID":1001,"isBuy":true,"units":10,"openRate":7.5,"leverage":1,
                "unrealizedPnL":{"marginInAccountCurrency":75.00,"pnL":1.00}}],
             "mirrors":[
               {"mirrorID":77,"availableAmount":20.00,"positions":[
                 {"instrumentID":2001,"isBuy":true,"units":3,"openRate":100,"leverage":1,
                  "unrealizedPnL":{"marginInAccountCurrency":300.00,"pnL":30.00}},
                 {"instrumentID":2002,"isBuy":true,"units":5,"openRate":100,"leverage":1,
                  "unrealizedPnL":{"marginInAccountCurrency":500.00,"pnL":176.00}},
                 {"instrumentID":1001,"isBuy":true,"units":1,"openRate":7.0,"leverage":1,
                  "unrealizedPnL":{"marginInAccountCurrency":7.00,"pnL":-1.00}}]}]}}
            """;

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    private static boolean same(String expected, BigDecimal actual) {
        return actual != null && actual.compareTo(new BigDecimal(expected)) == 0;
    }

    @Test
    void aCopyTradeIsNoticedInAggregatePortfolio() {
        assertTrue(EtoroClient.hasCopyTrades(json(AGGREGATE_WITH_COPY)));
    }

    @Test
    void anAccountWithoutCopyTradesIsReadFromAggregatePortfolioAlone() {
        assertFalse(EtoroClient.hasCopyTrades(json("{\"accountCurrency\":\"USD\",\"mirrors\":[]}")));
        assertFalse(EtoroClient.hasCopyTrades(json("{\"accountCurrency\":\"USD\"}")));
    }

    @Test
    void copiedPositionsAreIncluded() {
        EtoroClient.Portfolio portfolio = EtoroClient.withCopyTrades(
                json(AGGREGATE_WITH_COPY), json(PNL_WITH_COPY));

        List<Long> ids = portfolio.positions().stream().map(EtoroClient.Position::instrumentId).toList();
        assertEquals(List.of(1001L, 2001L, 2002L), ids);
        BigDecimal positionsValue = portfolio.positions().stream()
                .map(EtoroClient.Position::valueAccount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertTrue(same("1088.00", positionsValue), "positions value was " + positionsValue);
    }

    @Test
    void theSameInstrumentHeldByHandAndByCopyIsOneHolding() {
        EtoroClient.Portfolio portfolio = EtoroClient.withCopyTrades(
                json(AGGREGATE_WITH_COPY), json(PNL_WITH_COPY));

        EtoroClient.Position stock = portfolio.positions().stream()
                .filter(p -> p.instrumentId() == 1001L).findFirst().orElseThrow();
        assertTrue(same("11", stock.units()));
        assertTrue(same("82.00", stock.valueAccount()));
    }

    @Test
    void cashCountsTheAccountAndTheCopyTrade() {
        EtoroClient.Portfolio portfolio = EtoroClient.withCopyTrades(
                json(AGGREGATE_WITH_COPY), json(PNL_WITH_COPY));

        assertTrue(same("24.00", portfolio.totals().availableCash()),
                "cash was " + portfolio.totals().availableCash());
        assertTrue(same("1100.00", portfolio.totals().totalValue()));
        assertEquals("USD", portfolio.accountCurrency());
    }

    @Test
    void handOpenedPositionsStillParseFromAggregatePortfolio() {
        EtoroClient.Portfolio portfolio = EtoroClient.parseAggregate(json(AGGREGATE_WITH_COPY));

        assertEquals(1, portfolio.positions().size());
        assertTrue(same("76.00", portfolio.positions().get(0).valueAccount()));
        assertTrue(same("4.00", portfolio.totals().availableCash()));
    }
}
