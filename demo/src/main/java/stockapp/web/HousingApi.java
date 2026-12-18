package stockapp.web;

import com.google.gson.JsonObject;
import io.javalin.config.RoutesConfig;
import io.javalin.http.Context;
import stockapp.service.HousingCalculator;
import stockapp.service.HousingCalculator.Funds;
import stockapp.service.HousingCalculator.Inputs;
import stockapp.service.HousingCalculator.Ownership;
import stockapp.service.Valuation;
import stockapp.service.ValuationService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The housing calculator. Reads the buyer's answers from the request body and
 * the money from the holdings, so cash, investments and the gain on them come
 * from the same figures as the holdings page unless the body overrides them.
 */
public final class HousingApi {

    private final ValuationService valuation;

    public HousingApi(ValuationService valuation) {
        this.valuation = valuation;
    }

    public void register(RoutesConfig routes) {
        routes.post("/api/housing/calculate", this::calculate);
    }

    private void calculate(Context ctx) {
        Valuation.Totals totals = valuation.valueEverything();
        Funds holdings = new Funds(totals.cashNok(), totals.investmentsNok(), totals.gainNok());

        Inputs inputs = parse(Json.parseObject(ctx.body()), holdings, LocalDate.now());
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("holdings", holdings);
        response.put("inputs", inputs);
        response.put("rates", HousingCalculator.Rates.NORWAY_2027);
        response.put("result", HousingCalculator.compute(inputs, HousingCalculator.Rates.NORWAY_2027));
        ctx.json(response);
    }

    /**
     * Turns a request body into calculator inputs. Every field is optional:
     * amounts default to zero, the funds to {@code holdings}, and the dates to
     * a job starting now and a purchase in a year. Rates are shares, not
     * percentages ({@code 0.055}).
     */
    static Inputs parse(JsonObject body, Funds holdings, LocalDate today) {
        LocalDate jobStart = date(body, "jobStart", today);
        LocalDate purchase = date(body, "purchaseDate", today.plusYears(1));
        int[] months = HousingCalculator.savingMonths(today, jobStart, purchase);

        Funds funds = new Funds(
                amount(body, "cash", holdings.cash()),
                amount(body, "investments", holdings.investments()),
                signed(body, "unrealizedGain", holdings.unrealizedGain()));

        return Inputs.builder()
                .annualIncome(amount(body, "annualIncome", BigDecimal.ZERO))
                .studentLoan(amount(body, "studentLoan", BigDecimal.ZERO))
                .studentLoanRate(share(body, "studentLoanRate", BigDecimal.ZERO))
                .studentLoanYears(years(body, "studentLoanYears", 20))
                .otherDebt(amount(body, "otherDebt", BigDecimal.ZERO))
                .otherDebtMonthly(amount(body, "otherDebtMonthly", BigDecimal.ZERO))
                .netMonthlyIncome(amount(body, "netMonthlyIncome", BigDecimal.ZERO))
                .livingCosts(amount(body, "livingCosts", BigDecimal.ZERO))
                .price(amount(body, "price", BigDecimal.ZERO))
                .ownership(body.has("ownership")
                        ? Ownership.valueOf(Json.requireOneOf(body, "ownership", "SELVEIER", "BORETTSLAG"))
                        : Ownership.SELVEIER)
                .sharedDebt(amount(body, "sharedDebt", BigDecimal.ZERO))
                .monthlyCommonCosts(amount(body, "monthlyCommonCosts", BigDecimal.ZERO))
                .rate(share(body, "rate", BigDecimal.ZERO))
                .years(years(body, "years", 30))
                .buffer(amount(body, "buffer", BigDecimal.ZERO))
                .guarantee(amount(body, "guarantee", BigDecimal.ZERO))
                .extraEquity(amount(body, "extraEquity", BigDecimal.ZERO))
                .expectedReturn(share(body, "expectedReturn", BigDecimal.ZERO))
                .monthlySavingBeforeJob(amount(body, "monthlySavingBeforeJob", BigDecimal.ZERO))
                .monthsBeforeJob(months[0])
                .monthlySavingWithJob(amount(body, "monthlySavingWithJob", BigDecimal.ZERO))
                .monthsWithJob(months[1])
                .scenarioExtraMonthlySaving(amount(body, "scenarioExtraMonthlySaving", BigDecimal.ZERO))
                .scenarioStudentLoanReduction(amount(body, "scenarioStudentLoanReduction", BigDecimal.ZERO))
                .scenarioMarketFall(share(body, "scenarioMarketFall", new BigDecimal("0.30")))
                .funds(funds)
                .build();
    }

    private static BigDecimal amount(JsonObject body, String field, BigDecimal fallback) {
        return Json.optNonNegativeDecimal(body, field, fallback);
    }

    /**
     * A rate or a fall, as a share from 0 to 1. Catches a percentage sent
     * where a share belongs: 5.5 would otherwise be a 550 % rate.
     */
    private static BigDecimal share(JsonObject body, String field, BigDecimal fallback) {
        BigDecimal value = amount(body, field, fallback);
        if (value.compareTo(BigDecimal.ONE) > 0) {
            throw new BadRequest("\"" + field + "\" is a share from 0 to 1, such as 0.055 for 5.5 %.");
        }
        return value;
    }

    /** The gain may be negative: a net loss. */
    private static BigDecimal signed(JsonObject body, String field, BigDecimal fallback) {
        if (!body.has(field) || body.get(field).isJsonNull()) {
            return fallback;
        }
        try {
            return new BigDecimal(body.get(field).getAsString().trim());
        } catch (NumberFormatException | UnsupportedOperationException | IllegalStateException e) {
            throw new BadRequest("\"" + field + "\" must be a number.");
        }
    }

    private static int years(JsonObject body, String field, int fallback) {
        BigDecimal value = amount(body, field, BigDecimal.valueOf(fallback));
        if (value.compareTo(BigDecimal.ONE) < 0 || value.compareTo(BigDecimal.valueOf(50)) > 0) {
            throw new BadRequest("\"" + field + "\" must be between 1 and 50 years.");
        }
        return value.intValue();
    }

    private static LocalDate date(JsonObject body, String field, LocalDate fallback) {
        String value = Json.optString(body, field);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException e) {
            throw new BadRequest("\"" + field + "\" must be a date like 2027-08-01.");
        }
    }
}
