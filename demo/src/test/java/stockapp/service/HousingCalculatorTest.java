package stockapp.service;

import org.junit.jupiter.api.Test;
import stockapp.service.HousingCalculator.Funds;
import stockapp.service.HousingCalculator.Inputs;
import stockapp.service.HousingCalculator.Limit;
import stockapp.service.HousingCalculator.Option;
import stockapp.service.HousingCalculator.Ownership;
import stockapp.service.HousingCalculator.Rates;
import stockapp.service.HousingCalculator.Result;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The housing arithmetic, checked against the figures in the original brief:
 * a 2 420 000 loan costs about 13 740 a month at 5.5 % and 18 600 at 8.5 %,
 * a 620 000 salary with a 680 000 student loan leaves G = 2 420 000, and
 * K = 1 000 000 buys at most about 3 337 000 as selveier.
 */
class HousingCalculatorTest {

    private static final Rates RATES = Rates.NORWAY_2027;

    private static BigDecimal kr(String value) {
        return new BigDecimal(value);
    }

    /** The brief's buyer, with K fixed at exactly 1 000 000 and a stress test that never binds. */
    private static Inputs.Builder brief() {
        return Inputs.builder()
                .annualIncome(kr("620000"))
                .studentLoan(kr("680000"))
                .studentLoanRate(kr("0.055"))
                .studentLoanYears(20)
                .otherDebt(BigDecimal.ZERO)
                .netMonthlyIncome(kr("1000000"))
                .livingCosts(BigDecimal.ZERO)
                .price(kr("3000000"))
                .ownership(Ownership.SELVEIER)
                .sharedDebt(BigDecimal.ZERO)
                .monthlyCommonCosts(BigDecimal.ZERO)
                .rate(kr("0.055"))
                .years(30)
                .buffer(BigDecimal.ZERO)
                .guarantee(BigDecimal.ZERO)
                .extraEquity(BigDecimal.ZERO)
                .expectedReturn(kr("0.07"))
                .funds(new Funds(kr("1000000"), BigDecimal.ZERO, BigDecimal.ZERO));
    }

    // --- the brief's test figures -------------------------------------------

    @Test
    void annuityMatchesTheBrief() {
        assertEquals(kr("13740.49"), HousingCalculator.annuity(kr("2420000"), kr("0.055"), 30));
        assertEquals(kr("18607.71"), HousingCalculator.annuity(kr("2420000"), kr("0.085"), 30));
    }

    @Test
    void annuityAtZeroRateIsStraightRepayment() {
        assertEquals(kr("1000.00"), HousingCalculator.annuity(kr("360000"), BigDecimal.ZERO, 30));
    }

    @Test
    void debtRoomIsFiveTimesIncomeLessStudentLoan() {
        Result result = HousingCalculator.compute(brief().build(), RATES);
        assertEquals(kr("2420000.00"), result.debtRoom());
    }

    @Test
    void minimumEquityAtThreeMillionSelveier() {
        Result result = HousingCalculator.compute(brief().build(), RATES);
        Option min = result.purchase().minimum();
        assertEquals(kr("2420000.00"), min.loan());
        assertEquals(kr("580000.00"), min.equity());
        assertEquals(kr("75000.00"), result.purchase().costs());
    }

    @Test
    void maxPriceWithAMillionIsLimitedByIncome() {
        Result result = HousingCalculator.compute(brief().build(), RATES);
        assertEquals(kr("3336585.37"), result.maxPrice().price());
        assertEquals(Limit.INCOME, result.maxPrice().limitedBy());
        assertEquals(kr("8000000.00"), result.maxPrice().byEquity());
    }

    @Test
    void breakEvenReturnIsAboutSixPointNinePercent() {
        Result result = HousingCalculator.compute(brief().build(), RATES);
        assertEquals(kr("6.90"), result.breakEvenReturnPercent());
    }

    // --- what K is made of ---------------------------------------------------

    @Test
    void gainTaxAndBufferComeOffAvailableMoney() {
        Inputs inputs = brief()
                .buffer(kr("100000"))
                .funds(new Funds(kr("500000"), kr("600000"), kr("100000")))
                .build();
        Result result = HousingCalculator.compute(inputs, RATES);
        assertEquals(kr("1100000.00"), result.available());
        assertEquals(kr("37840.00"), result.gainTax());
        assertEquals(kr("962160.00"), result.equityAvailable());
    }

    @Test
    void aNetLossIsNotTaxed() {
        Inputs inputs = brief().funds(new Funds(kr("500000"), kr("600000"), kr("-50000"))).build();
        assertEquals(kr("0.00"), HousingCalculator.compute(inputs, RATES).gainTax());
    }

    @Test
    void savingBeforeAndAfterTheJobIsAdded() {
        Inputs inputs = brief()
                .monthlySavingBeforeJob(kr("2000")).monthsBeforeJob(7)
                .monthlySavingWithJob(kr("10000")).monthsWithJob(5)
                .build();
        Result result = HousingCalculator.compute(inputs, RATES);
        assertEquals(kr("64000.00"), result.savings());
        assertEquals(kr("1064000.00"), result.available());
    }

    // --- the other limits ----------------------------------------------------

    @Test
    void stressRateIsRatePlusThreeButAtLeastSeven() {
        assertEquals(kr("0.085"), HousingCalculator.stressRate(kr("0.055"), RATES));
        assertEquals(kr("0.07"), HousingCalculator.stressRate(kr("0.035"), RATES));
    }

    @Test
    void equityLimitsWhenThereIsLittleMoney() {
        Inputs inputs = brief().funds(new Funds(kr("200000"), BigDecimal.ZERO, BigDecimal.ZERO)).build();
        Result result = HousingCalculator.compute(inputs, RATES);
        assertEquals(Limit.EQUITY, result.maxPrice().limitedBy());
        assertEquals(kr("1600000.00"), result.maxPrice().price());
    }

    @Test
    void guaranteeRaisesTheEquityLimitButNotTheIncomeLimit() {
        Inputs inputs = brief()
                .funds(new Funds(kr("200000"), BigDecimal.ZERO, BigDecimal.ZERO))
                .guarantee(kr("100000"))
                .build();
        Result result = HousingCalculator.compute(inputs, RATES);
        assertEquals(kr("2400000.00"), result.maxPrice().byEquity());
        assertEquals(kr("2556097.56"), result.maxPrice().byIncome());
    }

    @Test
    void stressTestLimitsWhenTheBudgetIsTight() {
        // 20 000 a month is left for debt. The student loan at 8.5 % over 20 years
        // takes 5 901.20 of it, and the rest carries about 1.83 million at 8.5 %.
        Inputs inputs = brief()
                .netMonthlyIncome(kr("38000"))
                .livingCosts(kr("18000"))
                .build();
        Result result = HousingCalculator.compute(inputs, RATES);
        assertEquals(Limit.STRESS_TEST, result.maxPrice().limitedBy());
        assertTrue(result.maxLoanByStress().compareTo(kr("2420000")) < 0);
        assertEquals(result.maxLoanByStress(), result.purchase().minimum().loan());
    }

    @Test
    void borettslagHasNoDocumentDutyAndCountsSharedDebt() {
        Inputs inputs = brief()
                .ownership(Ownership.BORETTSLAG)
                .price(kr("2000000"))
                .sharedDebt(kr("500000"))
                .build();
        Result result = HousingCalculator.compute(inputs, RATES);
        assertEquals(kr("0.00"), result.purchase().costs());
        // 5 x 620 000 - 680 000 - 500 000 shared debt
        assertEquals(kr("1920000.00"), result.debtRoom());
        // loan + shared debt may be 90 % of 2.5 million: 1 750 000
        assertEquals(kr("1750000.00"), result.purchase().minimum().loan());
        assertEquals(kr("90.00"), result.purchase().minimum().ltvPercent());
    }

    // --- minimum against more equity -----------------------------------------

    @Test
    void moreEquityMeansASmallerLoanAndLessLeft() {
        Result result = HousingCalculator.compute(brief().build(), RATES);
        Option min = result.purchase().minimum();
        Option max = result.purchase().maximum();
        // K 1 000 000 - 75 000 duty = 925 000 can go in
        assertEquals(kr("925000.00"), max.equity());
        assertEquals(kr("2075000.00"), max.loan());
        assertEquals(kr("0.00"), max.leftAfter());
        assertEquals(kr("345000.00"), min.leftAfter());
        assertTrue(max.monthly().compareTo(min.monthly()) < 0);
    }

    @Test
    void interestOnlyIsShownOnlyAtSixtyPercentOrLess() {
        Inputs inputs = brief().funds(new Funds(kr("2000000"), BigDecimal.ZERO, BigDecimal.ZERO)).build();
        Result result = HousingCalculator.compute(inputs, RATES);
        assertNull(result.purchase().minimum().interestOnlyMonthly());
        Option max = result.purchase().maximum();
        assertEquals(kr("1075000.00"), max.loan());
        assertEquals(kr("4927.08"), max.interestOnlyMonthly());
    }

    @Test
    void aLongTermOverSixtyPercentBreaksTheRepaymentRule() {
        Result thirty = HousingCalculator.compute(brief().build(), RATES);
        assertTrue(thirty.purchase().minimum().meetsRepaymentRule());
        Result fifty = HousingCalculator.compute(brief().years(50).build(), RATES);
        assertFalse(fifty.purchase().minimum().meetsRepaymentRule());
    }

    @Test
    void chosenExtraEquitySitsBetweenMinimumAndMaximum() {
        Result result = HousingCalculator.compute(brief().extraEquity(kr("200000")).build(), RATES);
        Option chosen = result.purchase().chosen();
        assertEquals(kr("780000.00"), chosen.equity());
        assertEquals(kr("2220000.00"), chosen.loan());
    }

    @Test
    void monthlyCostIsComparedWithNetIncome() {
        Inputs inputs = brief().netMonthlyIncome(kr("38000")).monthlyCommonCosts(kr("3000")).build();
        Option min = HousingCalculator.compute(inputs, RATES).purchase().minimum();
        // 13 740.49 mortgage + 4 677.63 student loan + 3 000 common costs
        assertEquals(kr("21418.12"), min.monthlyTotal());
        assertEquals(kr("56.36"), min.shareOfNetIncomePercent());
        assertTrue(min.monthlyTotalStress().compareTo(min.monthlyTotal()) > 0);
    }

    @Test
    void aPriceAboveTheMaximumIsNotAffordable() {
        Result result = HousingCalculator.compute(brief().price(kr("4000000")).build(), RATES);
        assertFalse(result.purchase().affordable());
        assertTrue(result.purchase().minimum().leftAfter().signum() < 0);
    }

    // --- scenarios -----------------------------------------------------------

    @Test
    void marketFallLowersTheMaximumPrice() {
        Inputs inputs = brief()
                .funds(new Funds(kr("400000"), kr("600000"), kr("100000")))
                .build();
        Result result = HousingCalculator.compute(inputs, RATES);
        HousingCalculator.Scenario fall = result.scenario("MARKET_FALL");
        // 30 % of 600 000 is gone, and with it all of the 100 000 gain
        assertEquals(kr("820000.00"), fall.equityAvailable());
        assertTrue(fall.maxPrice().compareTo(result.maxPrice().price()) < 0);
    }

    @Test
    void lowerStudentLoanRaisesTheIncomeLimit() {
        Result result = HousingCalculator.compute(brief().scenarioStudentLoanReduction(kr("100000")).build(), RATES);
        HousingCalculator.Scenario lower = result.scenario("LOWER_STUDENT_LOAN");
        assertEquals(kr("3434146.34"), lower.maxPrice());
    }

    @Test
    void moreSavingRaisesEquity() {
        Result result = HousingCalculator.compute(brief()
                .monthsWithJob(5)
                .scenarioExtraMonthlySaving(kr("5000"))
                .build(), RATES);
        assertEquals(kr("1025000.00"), result.scenario("MORE_SAVING").equityAvailable());
    }

    // --- saving months -------------------------------------------------------

    @Test
    void savingMonthsSplitAtTheJobStart() {
        int[] months = HousingCalculator.savingMonths(
                java.time.LocalDate.of(2026, 12, 18),
                java.time.LocalDate.of(2027, 8, 1),
                java.time.LocalDate.of(2028, 1, 1));
        // January to July 2027 without the job, August to December with it
        assertEquals(7, months[0]);
        assertEquals(5, months[1]);
    }

    @Test
    void savingMonthsWhenTheJobHasAlreadyStarted() {
        int[] months = HousingCalculator.savingMonths(
                java.time.LocalDate.of(2027, 9, 10),
                java.time.LocalDate.of(2027, 8, 1),
                java.time.LocalDate.of(2028, 1, 1));
        assertEquals(0, months[0]);
        assertEquals(3, months[1]);
    }

    @Test
    void savingMonthsAreZeroWhenThePurchaseIsPast() {
        int[] months = HousingCalculator.savingMonths(
                java.time.LocalDate.of(2028, 3, 1),
                java.time.LocalDate.of(2027, 8, 1),
                java.time.LocalDate.of(2028, 1, 1));
        assertEquals(0, months[0]);
        assertEquals(0, months[1]);
    }

    // --- review fixes ----------------------------------------------------------

    @Test
    void anUnknownGainCountsAsNoGain() {
        Funds funds = new Funds(kr("500000"), kr("600000"), null);
        assertEquals(BigDecimal.ZERO, funds.unrealizedGain());
        Result result = HousingCalculator.compute(brief().funds(funds).build(), RATES);
        assertEquals(kr("0.00"), result.gainTax());
        assertEquals(kr("1100000.00"), result.scenario("MARKET_FALL").equityAvailable()
                .add(kr("180000")));
    }

    @Test
    void otherDebtPaymentsCountInTheBudgetAndTheMonthlyCost() {
        Inputs without = brief().netMonthlyIncome(kr("38000")).livingCosts(kr("18000")).build();
        Inputs with = brief().netMonthlyIncome(kr("38000")).livingCosts(kr("18000"))
                .otherDebtMonthly(kr("2000")).build();
        Result a = HousingCalculator.compute(without, RATES);
        Result b = HousingCalculator.compute(with, RATES);
        assertTrue(b.maxLoanByStress().compareTo(a.maxLoanByStress()) < 0);
        assertEquals(kr("2000.00"), b.purchase().minimum().monthlyTotal()
                .subtract(a.purchase().minimum().monthlyTotal())
                .add(a.purchase().minimum().monthly().subtract(b.purchase().minimum().monthly())));
    }
}
