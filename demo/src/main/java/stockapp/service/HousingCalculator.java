package stockapp.service;

import stockapp.model.Money;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What a home costs and what you can borrow for it, under the Norwegian
 * lending regulation (utlånsforskriften) and the tax rates in {@link Rates}.
 *
 * <p>Pure arithmetic, no I/O, the same way {@link Valuation} is: the caller
 * passes the money it found in the holdings and the answers it typed in. Every
 * amount is {@code BigDecimal}; results are rounded through {@link Money}.
 *
 * <p>The core sums, with K the money that can go into the purchase and G the
 * room left under the debt cap:
 * <pre>
 *   K = cash + investments + savings - tax on gain - buffer
 *   G = 5 x income - student loan - other debt - shared debt
 *   o = purchase costs as a share of price (0.025 for selveier)
 *   max price = min( (K + G) / (1 + o),                      the income limit
 *                    (K + guarantee - (1 - m) F) / (1 - m + o), the equity limit
 *                    (K + stress loan) / (1 + o) )             the stress test
 * </pre>
 * where m is the maximum loan-to-value and F the shared debt of a borettslag.
 */
public final class HousingCalculator {

    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal TWELVE = BigDecimal.valueOf(12);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private HousingCalculator() {
    }

    public enum Ownership { SELVEIER, BORETTSLAG }

    /** Which rule sets the maximum price. */
    public enum Limit { INCOME, EQUITY, STRESS_TEST }

    /**
     * The rules and rates, in one place so a change in the law is a change of
     * numbers, not of code. {@link #NORWAY_2027} lists where each came from.
     *
     * @param maxLtv            loan (with shared debt) over value, at most
     * @param debtToIncome      total debt over gross annual income, at most
     * @param interestOnlyLtv   loan-to-value at or under which no repayment is required
     * @param minRepaymentShare the yearly repayment over that limit: the lower of
     *                          this share of the loan and a {@code referenceYears} annuity
     * @param referenceYears    the annuity term the repayment rule compares with
     * @param stressAddition    added to the rate in the stress test
     * @param stressFloor       the lowest rate the stress test may use
     * @param documentDuty      dokumentavgift on a selveier, as a share of price
     * @param shareGainTax      effective tax on share gains (22 % x 1.72)
     * @param incomeTax         tax on ordinary income, and so the interest deduction
     */
    public record Rates(BigDecimal maxLtv,
                        BigDecimal debtToIncome,
                        BigDecimal interestOnlyLtv,
                        BigDecimal minRepaymentShare,
                        int referenceYears,
                        BigDecimal stressAddition,
                        BigDecimal stressFloor,
                        BigDecimal documentDuty,
                        BigDecimal shareGainTax,
                        BigDecimal incomeTax) {

        /**
         * Checked 18 Dec 2026. Lending rules: regjeringen.no, "Utlånsforskriften"
         * (rules from 31 Dec 2024, no expiry date, no change announced for 2027).
         * Tax: Prop. 1 LS (2026–2027) keeps 22 % and the 1.72 factor for 2027.
         * Dokumentavgift: 2.5 % on transfer of title; not on a borettslag share.
         */
        public static final Rates NORWAY_2027 = new Rates(
                new BigDecimal("0.90"),
                new BigDecimal("5"),
                new BigDecimal("0.60"),
                new BigDecimal("0.025"),
                30,
                new BigDecimal("0.03"),
                new BigDecimal("0.07"),
                new BigDecimal("0.025"),
                new BigDecimal("0.3784"),
                new BigDecimal("0.22"));
    }

    /**
     * The money the holdings page knows about, in NOK.
     *
     * @param unrealizedGain value minus cost over the holdings; negative for a net loss
     */
    public record Funds(BigDecimal cash, BigDecimal investments, BigDecimal unrealizedGain) {

        /**
         * A missing figure counts as zero. The holdings report no gain at all
         * when no holding has a known cost basis, which is not a reason to fail.
         */
        public Funds {
            cash = cash == null ? BigDecimal.ZERO : cash;
            investments = investments == null ? BigDecimal.ZERO : investments;
            unrealizedGain = unrealizedGain == null ? BigDecimal.ZERO : unrealizedGain;
        }
    }

    /**
     * Everything the buyer can change. Rates are shares ({@code 0.055}), not
     * percentages. {@code netMonthlyIncome} and {@code livingCosts} feed the
     * stress test the way a bank's budget does; {@code otherDebtMonthly} is
     * what the other debt costs each month, and counts there too.
     */
    public record Inputs(BigDecimal annualIncome,
                         BigDecimal studentLoan,
                         BigDecimal studentLoanRate,
                         int studentLoanYears,
                         BigDecimal otherDebt,
                         BigDecimal otherDebtMonthly,
                         BigDecimal netMonthlyIncome,
                         BigDecimal livingCosts,
                         BigDecimal price,
                         Ownership ownership,
                         BigDecimal sharedDebt,
                         BigDecimal monthlyCommonCosts,
                         BigDecimal rate,
                         int years,
                         BigDecimal buffer,
                         BigDecimal guarantee,
                         BigDecimal extraEquity,
                         BigDecimal expectedReturn,
                         BigDecimal monthlySavingBeforeJob,
                         int monthsBeforeJob,
                         BigDecimal monthlySavingWithJob,
                         int monthsWithJob,
                         BigDecimal scenarioExtraMonthlySaving,
                         BigDecimal scenarioStudentLoanReduction,
                         BigDecimal scenarioMarketFall,
                         Funds funds) {

        public static Builder builder() {
            return new Builder();
        }

        Builder toBuilder() {
            return new Builder().annualIncome(annualIncome).studentLoan(studentLoan)
                    .studentLoanRate(studentLoanRate).studentLoanYears(studentLoanYears).otherDebt(otherDebt)
                    .otherDebtMonthly(otherDebtMonthly).netMonthlyIncome(netMonthlyIncome).livingCosts(livingCosts).price(price).ownership(ownership)
                    .sharedDebt(sharedDebt).monthlyCommonCosts(monthlyCommonCosts).rate(rate).years(years)
                    .buffer(buffer).guarantee(guarantee).extraEquity(extraEquity).expectedReturn(expectedReturn)
                    .monthlySavingBeforeJob(monthlySavingBeforeJob).monthsBeforeJob(monthsBeforeJob)
                    .monthlySavingWithJob(monthlySavingWithJob).monthsWithJob(monthsWithJob)
                    .scenarioExtraMonthlySaving(scenarioExtraMonthlySaving)
                    .scenarioStudentLoanReduction(scenarioStudentLoanReduction)
                    .scenarioMarketFall(scenarioMarketFall).funds(funds);
        }

        /** Every amount starts at zero, so a test sets only what it is about. */
        public static final class Builder {
            private BigDecimal annualIncome = BigDecimal.ZERO;
            private BigDecimal studentLoan = BigDecimal.ZERO;
            private BigDecimal studentLoanRate = BigDecimal.ZERO;
            private int studentLoanYears = 20;
            private BigDecimal otherDebt = BigDecimal.ZERO;
            private BigDecimal otherDebtMonthly = BigDecimal.ZERO;
            private BigDecimal netMonthlyIncome = BigDecimal.ZERO;
            private BigDecimal livingCosts = BigDecimal.ZERO;
            private BigDecimal price = BigDecimal.ZERO;
            private Ownership ownership = Ownership.SELVEIER;
            private BigDecimal sharedDebt = BigDecimal.ZERO;
            private BigDecimal monthlyCommonCosts = BigDecimal.ZERO;
            private BigDecimal rate = BigDecimal.ZERO;
            private int years = 30;
            private BigDecimal buffer = BigDecimal.ZERO;
            private BigDecimal guarantee = BigDecimal.ZERO;
            private BigDecimal extraEquity = BigDecimal.ZERO;
            private BigDecimal expectedReturn = BigDecimal.ZERO;
            private BigDecimal monthlySavingBeforeJob = BigDecimal.ZERO;
            private int monthsBeforeJob;
            private BigDecimal monthlySavingWithJob = BigDecimal.ZERO;
            private int monthsWithJob;
            private BigDecimal scenarioExtraMonthlySaving = BigDecimal.ZERO;
            private BigDecimal scenarioStudentLoanReduction = BigDecimal.ZERO;
            private BigDecimal scenarioMarketFall = new BigDecimal("0.30");
            private Funds funds = new Funds(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);

            public Builder annualIncome(BigDecimal v) { annualIncome = v; return this; }
            public Builder studentLoan(BigDecimal v) { studentLoan = v; return this; }
            public Builder studentLoanRate(BigDecimal v) { studentLoanRate = v; return this; }
            public Builder studentLoanYears(int v) { studentLoanYears = v; return this; }
            public Builder otherDebt(BigDecimal v) { otherDebt = v; return this; }
            public Builder otherDebtMonthly(BigDecimal v) { otherDebtMonthly = v; return this; }
            public Builder netMonthlyIncome(BigDecimal v) { netMonthlyIncome = v; return this; }
            public Builder livingCosts(BigDecimal v) { livingCosts = v; return this; }
            public Builder price(BigDecimal v) { price = v; return this; }
            public Builder ownership(Ownership v) { ownership = v; return this; }
            public Builder sharedDebt(BigDecimal v) { sharedDebt = v; return this; }
            public Builder monthlyCommonCosts(BigDecimal v) { monthlyCommonCosts = v; return this; }
            public Builder rate(BigDecimal v) { rate = v; return this; }
            public Builder years(int v) { years = v; return this; }
            public Builder buffer(BigDecimal v) { buffer = v; return this; }
            public Builder guarantee(BigDecimal v) { guarantee = v; return this; }
            public Builder extraEquity(BigDecimal v) { extraEquity = v; return this; }
            public Builder expectedReturn(BigDecimal v) { expectedReturn = v; return this; }
            public Builder monthlySavingBeforeJob(BigDecimal v) { monthlySavingBeforeJob = v; return this; }
            public Builder monthsBeforeJob(int v) { monthsBeforeJob = v; return this; }
            public Builder monthlySavingWithJob(BigDecimal v) { monthlySavingWithJob = v; return this; }
            public Builder monthsWithJob(int v) { monthsWithJob = v; return this; }
            public Builder scenarioExtraMonthlySaving(BigDecimal v) { scenarioExtraMonthlySaving = v; return this; }
            public Builder scenarioStudentLoanReduction(BigDecimal v) { scenarioStudentLoanReduction = v; return this; }
            public Builder scenarioMarketFall(BigDecimal v) { scenarioMarketFall = v; return this; }
            public Builder funds(Funds v) { funds = v; return this; }

            public Inputs build() {
                return new Inputs(annualIncome, studentLoan, studentLoanRate, studentLoanYears, otherDebt,
                        otherDebtMonthly, netMonthlyIncome, livingCosts, price, ownership, sharedDebt, monthlyCommonCosts, rate,
                        years, buffer, guarantee, extraEquity, expectedReturn, monthlySavingBeforeJob,
                        monthsBeforeJob, monthlySavingWithJob, monthsWithJob, scenarioExtraMonthlySaving,
                        scenarioStudentLoanReduction, scenarioMarketFall, Objects.requireNonNull(funds));
            }
        }
    }

    /**
     * The maximum price and the three limits behind it.
     *
     * @param byStress null when nothing is left in the budget for a loan at the stress rate
     */
    public record MaxPrice(BigDecimal price, Limit limitedBy,
                           BigDecimal byIncome, BigDecimal byEquity, BigDecimal byStress) {
    }

    /**
     * One way to finance the chosen price.
     *
     * @param equity              what goes into the price; costs come on top
     * @param leftAfter           K after equity and costs: money left above the buffer;
     *                            negative when K is not enough
     * @param monthly             mortgage annuity at the rate
     * @param interestOnlyMonthly interest alone, or null when the loan-to-value is over the limit
     * @param stressMonthly       mortgage annuity at the stress rate
     * @param monthlyTotal        mortgage + student loan + other debt + common costs
     * @param monthlyTotalStress  the same with both loans at their stress rates
     * @param meetsRepaymentRule  false when the term repays less than the rule asks
     */
    public record Option(BigDecimal equity,
                         BigDecimal loan,
                         BigDecimal ltvPercent,
                         BigDecimal leftAfter,
                         BigDecimal monthly,
                         BigDecimal interestOnlyMonthly,
                         BigDecimal stressMonthly,
                         BigDecimal monthlyTotal,
                         BigDecimal monthlyTotalStress,
                         BigDecimal shareOfNetIncomePercent,
                         BigDecimal shareOfNetIncomeStressPercent,
                         boolean meetsRepaymentRule) {
    }

    /**
     * The chosen price, financed three ways.
     *
     * @param affordable false when K does not cover the minimum equity and the costs
     * @param chosen     minimum equity plus {@code extraEquity}, capped at the maximum
     */
    public record Purchase(BigDecimal price, BigDecimal costs, boolean affordable,
                           Option minimum, Option chosen, Option maximum) {
    }

    /** The maximum price if one thing were different. */
    public record Scenario(String id, BigDecimal equityAvailable, BigDecimal debtRoom,
                           BigDecimal maxPrice, BigDecimal maxPriceChange) {
    }

    public record Result(BigDecimal savings,
                         BigDecimal available,
                         BigDecimal gainTax,
                         BigDecimal equityAvailable,
                         BigDecimal debtRoom,
                         BigDecimal costShare,
                         BigDecimal stressRatePercent,
                         BigDecimal maxLoanByStress,
                         BigDecimal breakEvenReturnPercent,
                         MaxPrice maxPrice,
                         Purchase purchase,
                         List<Scenario> scenarios) {

        public Scenario scenario(String id) {
            return scenarios.stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow();
        }
    }

    // --- computation ---------------------------------------------------------

    public static Result compute(Inputs in, Rates rates) {
        Core base = core(in, rates);
        Purchase purchase = purchase(in, rates, base);

        List<Scenario> scenarios = new ArrayList<>();
        scenarios.add(scenario("MORE_SAVING", base, core(moreSaving(in), rates)));
        scenarios.add(scenario("LOWER_STUDENT_LOAN", base, core(lowerStudentLoan(in), rates)));
        scenarios.add(scenario("MARKET_FALL", base, core(marketFall(in), rates)));

        return new Result(
                Money.money(base.savings),
                Money.money(base.available),
                Money.money(base.gainTax),
                Money.money(base.k),
                Money.money(base.g),
                base.o,
                percent(stressRate(in.rate(), rates)),
                base.stressLoan == null ? null : Money.money(base.stressLoan),
                percent(breakEvenReturn(in.rate(), rates)),
                base.maxPrice,
                purchase,
                List.copyOf(scenarios));
    }

    /** The figures every scenario recomputes. Unrounded. */
    private record Core(BigDecimal savings, BigDecimal available, BigDecimal gainTax, BigDecimal k,
                        BigDecimal g, BigDecimal o, BigDecimal stressLoan, MaxPrice maxPrice) {
    }

    private static Core core(Inputs in, Rates rates) {
        Funds f = in.funds();
        BigDecimal savings = in.monthlySavingBeforeJob().multiply(BigDecimal.valueOf(in.monthsBeforeJob()))
                .add(in.monthlySavingWithJob().multiply(BigDecimal.valueOf(in.monthsWithJob())));
        BigDecimal available = f.cash().add(f.investments()).add(savings);
        BigDecimal gainTax = f.unrealizedGain().max(BigDecimal.ZERO).multiply(rates.shareGainTax());
        BigDecimal k = available.subtract(gainTax).subtract(in.buffer());
        BigDecimal g = in.annualIncome().multiply(rates.debtToIncome())
                .subtract(in.studentLoan()).subtract(in.otherDebt()).subtract(in.sharedDebt());
        BigDecimal o = in.ownership() == Ownership.SELVEIER ? rates.documentDuty() : BigDecimal.ZERO;
        BigDecimal stressLoan = maxLoanByStress(in, rates);

        BigDecimal onePlusO = BigDecimal.ONE.add(o);
        BigDecimal byIncome = k.add(g).divide(onePlusO, MC).max(BigDecimal.ZERO);
        BigDecimal ownShare = BigDecimal.ONE.subtract(rates.maxLtv());
        BigDecimal byEquity = k.add(in.guarantee()).subtract(ownShare.multiply(in.sharedDebt()))
                .divide(ownShare.add(o), MC).max(BigDecimal.ZERO);
        BigDecimal byStress = stressLoan == null ? null : k.add(stressLoan).divide(onePlusO, MC).max(BigDecimal.ZERO);

        BigDecimal price = byIncome;
        Limit limit = Limit.INCOME;
        if (byEquity.compareTo(price) < 0) {
            price = byEquity;
            limit = Limit.EQUITY;
        }
        if (byStress != null && byStress.compareTo(price) < 0) {
            price = byStress;
            limit = Limit.STRESS_TEST;
        }
        MaxPrice max = new MaxPrice(Money.money(price), limit, Money.money(byIncome), Money.money(byEquity),
                byStress == null ? null : Money.money(byStress));
        return new Core(savings, available, gainTax, k, g, o, stressLoan, max);
    }

    /**
     * The largest mortgage whose stress-rate annuity fits the budget: net income
     * less living costs, common costs, other debt payments and the student
     * loan at its stress rate.
     * Null when the buyer gave no net income, so the test is not run.
     */
    private static BigDecimal maxLoanByStress(Inputs in, Rates rates) {
        if (in.netMonthlyIncome().signum() <= 0) {
            return null;
        }
        BigDecimal studentStress = annuityExact(in.studentLoan(), stressRate(in.studentLoanRate(), rates),
                in.studentLoanYears());
        BigDecimal budget = in.netMonthlyIncome().subtract(in.livingCosts())
                .subtract(in.monthlyCommonCosts()).subtract(in.otherDebtMonthly()).subtract(studentStress);
        if (budget.signum() <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal perKrone = annuityExact(BigDecimal.ONE, stressRate(in.rate(), rates), in.years());
        return budget.divide(perKrone, MC);
    }

    private static Purchase purchase(Inputs in, Rates rates, Core c) {
        BigDecimal price = in.price();
        BigDecimal costs = price.multiply(c.o);
        BigDecimal value = price.add(in.sharedDebt());

        BigDecimal maxLoan = c.g.min(rates.maxLtv().multiply(value).subtract(in.sharedDebt()).add(in.guarantee()));
        if (c.stressLoan != null) {
            maxLoan = maxLoan.min(c.stressLoan);
        }
        maxLoan = maxLoan.max(BigDecimal.ZERO).min(price);

        BigDecimal minEquity = price.subtract(maxLoan);
        BigDecimal maxEquity = c.k.subtract(costs).min(price).max(minEquity);
        BigDecimal chosenEquity = minEquity.add(in.extraEquity().max(BigDecimal.ZERO)).min(maxEquity);
        boolean affordable = c.k.subtract(costs).compareTo(minEquity) >= 0;

        return new Purchase(Money.money(price), Money.money(costs), affordable,
                option(in, rates, c, minEquity, costs, value),
                option(in, rates, c, chosenEquity, costs, value),
                option(in, rates, c, maxEquity, costs, value));
    }

    private static Option option(Inputs in, Rates rates, Core c, BigDecimal equity, BigDecimal costs,
                                 BigDecimal value) {
        BigDecimal loan = in.price().subtract(equity);
        BigDecimal ltv = value.signum() == 0 ? BigDecimal.ZERO : loan.add(in.sharedDebt()).divide(value, MC);
        BigDecimal stress = stressRate(in.rate(), rates);

        BigDecimal monthly = annuity(loan, in.rate(), in.years());
        BigDecimal interestOnly = ltv.compareTo(rates.interestOnlyLtv()) <= 0
                ? Money.money(loan.multiply(in.rate()).divide(TWELVE, MC))
                : null;
        BigDecimal stressMonthly = annuity(loan, stress, in.years());
        BigDecimal student = annuity(in.studentLoan(), in.studentLoanRate(), in.studentLoanYears());
        BigDecimal studentStress = annuity(in.studentLoan(), stressRate(in.studentLoanRate(), rates),
                in.studentLoanYears());
        BigDecimal fixed = Money.money(in.monthlyCommonCosts().add(in.otherDebtMonthly()));
        BigDecimal total = monthly.add(student).add(fixed);
        BigDecimal totalStress = stressMonthly.add(studentStress).add(fixed);

        return new Option(
                Money.money(equity),
                Money.money(loan),
                percent(ltv),
                Money.money(c.k.subtract(equity).subtract(costs)),
                monthly,
                interestOnly,
                stressMonthly,
                total,
                totalStress,
                Money.percent(total, in.netMonthlyIncome()),
                Money.percent(totalStress, in.netMonthlyIncome()),
                meetsRepaymentRule(loan, ltv, in, rates));
    }

    /**
     * Over the interest-only limit, the first year must repay at least the
     * lower of {@code minRepaymentShare} of the loan and what a
     * {@code referenceYears} annuity repays in its first year.
     */
    private static boolean meetsRepaymentRule(BigDecimal loan, BigDecimal ltv, Inputs in, Rates rates) {
        if (ltv.compareTo(rates.interestOnlyLtv()) <= 0 || loan.signum() <= 0) {
            return true;
        }
        BigDecimal required = loan.multiply(rates.minRepaymentShare())
                .min(firstYearPrincipal(loan, in.rate(), rates.referenceYears()));
        BigDecimal repaid = firstYearPrincipal(loan, in.rate(), in.years());
        // One krone of slack: equal terms must pass despite rounding.
        return repaid.add(BigDecimal.ONE).compareTo(required) >= 0;
    }

    private static BigDecimal firstYearPrincipal(BigDecimal loan, BigDecimal rate, int years) {
        BigDecimal payment = annuityExact(loan, rate, years);
        BigDecimal r = rate.divide(TWELVE, MC);
        BigDecimal balance = loan;
        for (int month = 0; month < 12; month++) {
            balance = balance.add(balance.multiply(r)).subtract(payment);
        }
        return loan.subtract(balance);
    }

    // --- scenarios -----------------------------------------------------------

    private static Inputs moreSaving(Inputs in) {
        return in.toBuilder()
                .monthlySavingBeforeJob(in.monthlySavingBeforeJob().add(in.scenarioExtraMonthlySaving()))
                .monthlySavingWithJob(in.monthlySavingWithJob().add(in.scenarioExtraMonthlySaving()))
                .build();
    }

    private static Inputs lowerStudentLoan(Inputs in) {
        BigDecimal lower = in.studentLoan().subtract(in.scenarioStudentLoanReduction()).max(BigDecimal.ZERO);
        return in.toBuilder().studentLoan(lower).build();
    }

    /** Investments fall by {@code scenarioMarketFall}; the loss comes off the gain first. */
    private static Inputs marketFall(Inputs in) {
        Funds f = in.funds();
        BigDecimal loss = f.investments().multiply(in.scenarioMarketFall());
        Funds fallen = new Funds(f.cash(), f.investments().subtract(loss),
                f.unrealizedGain().subtract(loss).max(BigDecimal.ZERO));
        return in.toBuilder().funds(fallen).build();
    }

    private static Scenario scenario(String id, Core base, Core changed) {
        return new Scenario(id, Money.money(changed.k), Money.money(changed.g), changed.maxPrice.price(),
                changed.maxPrice.price().subtract(base.maxPrice.price()));
    }

    // --- saving months -------------------------------------------------------

    /**
     * Whole months of saving left before the purchase, split at the job start:
     * {@code [months without the job, months with it]}. Saving starts in the
     * month after {@code today}, so the current month is never counted twice.
     */
    public static int[] savingMonths(LocalDate today, LocalDate jobStart, LocalDate purchase) {
        LocalDate from = today.withDayOfMonth(1).plusMonths(1);
        LocalDate job = jobStart.withDayOfMonth(1);
        LocalDate end = purchase.withDayOfMonth(1);
        int before = monthsBetween(from, job.isBefore(end) ? job : end);
        int with = monthsBetween(job.isAfter(from) ? job : from, end);
        return new int[] {before, with};
    }

    private static int monthsBetween(LocalDate from, LocalDate to) {
        return (int) Math.max(0, ChronoUnit.MONTHS.between(from, to));
    }

    // --- formulas ------------------------------------------------------------

    /** The highest of rate + the stress addition and the stress floor. */
    public static BigDecimal stressRate(BigDecimal rate, Rates rates) {
        return rate.add(rates.stressAddition()).max(rates.stressFloor());
    }

    /**
     * The pre-tax return an investment must beat to be worth more than paying
     * the loan down: rate after the interest deduction, grossed up for share tax.
     */
    public static BigDecimal breakEvenReturn(BigDecimal rate, Rates rates) {
        return rate.multiply(BigDecimal.ONE.subtract(rates.incomeTax()))
                .divide(BigDecimal.ONE.subtract(rates.shareGainTax()), MC);
    }

    /** Monthly payment on an annuity loan: {@code L r / (1 - (1 + r)^-n)}, rounded to øre. */
    public static BigDecimal annuity(BigDecimal loan, BigDecimal annualRate, int years) {
        return Money.money(annuityExact(loan, annualRate, years));
    }

    private static BigDecimal annuityExact(BigDecimal loan, BigDecimal annualRate, int years) {
        int n = years * 12;
        if (loan.signum() <= 0 || n <= 0) {
            return BigDecimal.ZERO;
        }
        if (annualRate.signum() == 0) {
            return loan.divide(BigDecimal.valueOf(n), MC);
        }
        BigDecimal r = annualRate.divide(TWELVE, MC);
        BigDecimal growth = BigDecimal.ONE.add(r).pow(n, MC);
        return loan.multiply(r).multiply(growth).divide(growth.subtract(BigDecimal.ONE), MC);
    }

    private static BigDecimal percent(BigDecimal share) {
        return share.multiply(HUNDRED).setScale(Money.PERCENT_SCALE, RoundingMode.HALF_UP);
    }
}
