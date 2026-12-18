package stockapp.importer;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One row of a broker export, normalised.
 *
 * <p>Everything is optional except name, quantity and NOK value, because the
 * brokers disagree about what they provide: Nordnet gives an average cost per
 * share but no ticker, DNB's report gives a ticker but no per-holding cost
 * basis, and DNB's other export gives an ISIN. Fields that a broker does not
 * supply stay null rather than being filled with a plausible-looking zero.
 *
 * @param ticker    the broker's ticker, when it gives one
 * @param isin      the ISIN, when the file or the user gives one - the one
 *                  identifier that names an instrument exactly
 *
 * @param lastPrice the broker's own last price, in {@code currency}. This is
 *                  what {@link stockapp.market.InstrumentResolver} verifies a
 *                  resolved symbol against, so it is the single most valuable
 *                  column in either file.
 * @param fund      true for a mutual fund, which is matched, stored and filed
 *                  apart from shares
 * @param valueAsOf the date the value is from, null when it is the export's own
 */
public record ParsedHolding(String name,
                            String ticker,
                            String isin,
                            String currency,
                            BigDecimal quantity,
                            BigDecimal avgCost,
                            BigDecimal lastPrice,
                            BigDecimal valueNative,
                            BigDecimal valueNok,
                            boolean fund,
                            LocalDate valueAsOf) {

    /** Anything that is not a fund, valued on the export's own date. */
    public ParsedHolding(String name, String ticker, String isin, String currency, BigDecimal quantity,
                         BigDecimal avgCost, BigDecimal lastPrice, BigDecimal valueNative, BigDecimal valueNok) {
        this(name, ticker, isin, currency, quantity, avgCost, lastPrice, valueNative, valueNok, false, null);
    }
}
