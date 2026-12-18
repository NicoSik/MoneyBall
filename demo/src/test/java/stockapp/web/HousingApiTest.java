package stockapp.web;

import org.junit.jupiter.api.Test;
import stockapp.service.HousingCalculator.Funds;
import stockapp.service.HousingCalculator.Inputs;
import stockapp.service.HousingCalculator.Ownership;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Reading the calculator's request body: defaults, the holdings fallback and bad input. */
class HousingApiTest {

    private static final Funds HOLDINGS = new Funds(
            new BigDecimal("400000"), new BigDecimal("600000"), new BigDecimal("100000"));
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    @Test
    void fundsComeFromTheHoldingsWhenTheBodyLeavesThemOut() {
        Inputs in = HousingApi.parse(Json.parseObject("{\"price\": 3000000}"), HOLDINGS, TODAY);
        assertEquals(HOLDINGS, in.funds());
        assertEquals(new BigDecimal("3000000"), in.price());
    }

    @Test
    void fundsInTheBodyOverrideTheHoldings() {
        Inputs in = HousingApi.parse(Json.parseObject(
                "{\"cash\": 1000000, \"investments\": 0, \"unrealizedGain\": 0}"), HOLDINGS, TODAY);
        assertEquals(new BigDecimal("1000000"), in.funds().cash());
        assertEquals(new BigDecimal("0"), in.funds().investments());
    }

    @Test
    void datesBecomeSavingMonths() {
        Inputs in = HousingApi.parse(Json.parseObject(
                "{\"jobStart\": \"2027-08-01\", \"purchaseDate\": \"2028-01-01\"}"), HOLDINGS, TODAY);
        assertEquals(7, in.monthsBeforeJob());
        assertEquals(5, in.monthsWithJob());
    }

    @Test
    void ownershipAndTermAreRead() {
        Inputs in = HousingApi.parse(Json.parseObject(
                "{\"ownership\": \"borettslag\", \"years\": 25, \"rate\": \"0.055\"}"), HOLDINGS, TODAY);
        assertEquals(Ownership.BORETTSLAG, in.ownership());
        assertEquals(25, in.years());
        assertEquals(new BigDecimal("0.055"), in.rate());
    }

    @Test
    void aNegativeAmountIsRefused() {
        assertThrows(BadRequest.class,
                () -> HousingApi.parse(Json.parseObject("{\"price\": -1}"), HOLDINGS, TODAY));
    }

    @Test
    void aTermOutsideOneToFiftyYearsIsRefused() {
        assertThrows(BadRequest.class,
                () -> HousingApi.parse(Json.parseObject("{\"years\": 0}"), HOLDINGS, TODAY));
    }

    @Test
    void aBadDateIsRefused() {
        assertThrows(BadRequest.class,
                () -> HousingApi.parse(Json.parseObject("{\"jobStart\": \"August\"}"), HOLDINGS, TODAY));
    }

    @Test
    void anUnknownHoldingsGainBecomesZero() {
        Funds noCost = new Funds(new BigDecimal("400000"), new BigDecimal("600000"), null);
        Inputs in = HousingApi.parse(Json.parseObject("{}"), noCost, TODAY);
        assertEquals(BigDecimal.ZERO, in.funds().unrealizedGain());
    }

    @Test
    void aMarketFallAboveAHundredPercentIsRefused() {
        assertThrows(BadRequest.class,
                () -> HousingApi.parse(Json.parseObject("{\"scenarioMarketFall\": 1.5}"), HOLDINGS, TODAY));
    }

    @Test
    void aRateAboveAHundredPercentIsRefused() {
        assertThrows(BadRequest.class,
                () -> HousingApi.parse(Json.parseObject("{\"rate\": 5.5}"), HOLDINGS, TODAY));
    }

    @Test
    void otherDebtPaymentIsRead() {
        Inputs in = HousingApi.parse(Json.parseObject("{\"otherDebtMonthly\": 1500}"), HOLDINGS, TODAY);
        assertEquals(new BigDecimal("1500"), in.otherDebtMonthly());
    }
}
