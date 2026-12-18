package stockapp.service;

import org.junit.jupiter.api.Test;
import stockapp.importer.ImportException;
import stockapp.importer.ParsedHolding;
import stockapp.repo.AccountRepo;
import stockapp.repo.InstrumentRepo;
import stockapp.yahoo.YahooClient;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The order in which a row's labels are used to remember and find a match,
 * and the checks on a match fixed after the import.
 */
class ImportServiceTest {

    @Test
    void anIsinComesFirstThenTheTickerThenTheName() {
        assertEquals(List.of("NO0010000001", "MOWI", "MOWI ASA"),
                ImportService.aliasKeys("NO0010000001", "MOWI", "MOWI ASA"));
    }

    @Test
    void theNameStillComesAfterAnIsin() {
        // A match remembered under the name, before the file carried an ISIN,
        // must still be found once it does.
        assertEquals(List.of("NO0010000001", "MOWI ASA"),
                ImportService.aliasKeys("NO0010000001", null, "MOWI ASA"));
    }

    @Test
    void blanksAndDuplicatesAreSkipped() {
        // DNB's report gives its ticker as both the ticker and the name.
        assertEquals(List.of("TEL"), ImportService.aliasKeys(" ", "TEL", "TEL"));
        assertEquals(List.of("AEye A"), ImportService.aliasKeys(null, null, " AEye A "));
    }

    // --- fixing a match after the import -------------------------------------

    private static YahooClient.Quote quote(String symbol, String currency) {
        return new YahooClient.Quote(symbol, 100.0, currency, symbol + " Inc", 0L, 99.0);
    }

    @Test
    void aListingInTheHoldingsCurrencyIsAccepted() {
        assertNull(ImportService.currencyRefusal("USD", quote("LIDR", "USD")));
        assertNull(ImportService.currencyRefusal("nok", quote("EQNR.OL", "NOK")), "case does not matter");
    }

    @Test
    void aListingInAnotherCurrencyIsRefused() {
        // Valuation converts the live price from the holding's currency, so
        // Equinor's NYSE listing would value an Oslo holding wrong by the rate.
        String refusal = ImportService.currencyRefusal("NOK", quote("EQNR", "USD"));
        assertTrue(refusal != null && refusal.contains("EQNR trades in USD"), refusal);
    }

    @Test
    void anUnknownCurrencyOnEitherSideIsNotARefusal() {
        assertNull(ImportService.currencyRefusal(null, quote("LIDR", "USD")));
        assertNull(ImportService.currencyRefusal("USD", quote("LIDR", "")));
    }

    @Test
    void aFundMayBePricedInAnyCurrencyWithARate() {
        assertNull(ImportService.fundRefusal(quote("0P1.F", "EUR"), true));
        assertTrue(ImportService.fundRefusal(quote("0P1.T", "JPY"), false).contains("JPY"));
        assertTrue(ImportService.fundRefusal(quote("0P1.X", ""), true) != null, "an unknown currency is not NOK");
    }

    private static InstrumentRepo.Instrument instrument(String symbol, String name) {
        return new InstrumentRepo.Instrument(1, null, symbol, name, "USD", "STOCK", "YAHOO", false);
    }

    @Test
    void aFixIsRememberedUnderTheLabelTheRowCameInUnder() {
        assertEquals("AEye A", ImportService.rememberUnder(" AEye A ", instrument("AEYE", "AudioEye, Inc.")));
    }

    @Test
    void anOldUnmatchedHoldingIsRememberedUnderItsOwnName() {
        // The import never matched it, so the instrument still has the row's name.
        assertEquals("AEye A", ImportService.rememberUnder(null, instrument(null, "AEye A")));
    }

    @Test
    void anOldWronglyMatchedHoldingIsNotRemembered() {
        // Its instrument carries the wrong match's name, not the row's, and
        // remembering that would map a real AudioEye row to the fix.
        assertNull(ImportService.rememberUnder(null, instrument("AEYE", "AudioEye, Inc.")));
    }

    // --- funds ---------------------------------------------------------------

    private static final LocalDate TODAY = LocalDate.parse("2026-12-18");

    private static ImportService.ManualFund typed(String isin, String units, LocalDate valueAsOf) {
        return new ImportService.ManualFund("Indeksfond A", isin, units == null ? null : new BigDecimal(units),
                new BigDecimal("17000"), new BigDecimal("15000"), valueAsOf);
    }

    @Test
    void aTypedFundGetsItsNavFromValueOverUnits() {
        ParsedHolding fund = ImportService.holdingFor(typed(" no0010582984 ", "20", LocalDate.parse("2026-12-16")), TODAY);
        assertTrue(fund.fund());
        assertEquals("NO0010582984", fund.isin());
        assertEquals(0, new BigDecimal("850").compareTo(fund.lastPrice()));
        assertEquals(0, new BigDecimal("750").compareTo(fund.avgCost()));
    }

    @Test
    void aFundWithoutUnitsIsRefused() {
        // A holding cannot be stored without a quantity.
        assertThrows(ImportException.class, () -> ImportService.holdingFor(typed(null, null, null), TODAY));
        assertThrows(ImportException.class, () -> ImportService.holdingFor(typed(null, "0", null), TODAY));
    }

    @Test
    void aMistypedIsinIsRefusedRatherThanIgnored() {
        assertThrows(ImportException.class, () -> ImportService.holdingFor(typed("NO00105829", "20", null), TODAY));
    }

    @Test
    void aValueFromTheFutureIsRefused() {
        assertThrows(ImportException.class,
                () -> ImportService.holdingFor(typed(null, "20", TODAY.plusDays(1)), TODAY));
    }

    private static InstrumentRepo.Instrument fund(int id, String isin, String symbol, String name) {
        return new InstrumentRepo.Instrument(id, isin, symbol, name, "NOK", "FUND", "YAHOO", true);
    }

    @Test
    void aRememberedMatchDoesNotOverruleADifferentIsin() {
        // Class A was remembered by name; the user now types class B's ISIN.
        InstrumentRepo.Instrument classA = fund(1, "NO0010582984", "0PA.IR", "Indeksfond A");
        assertFalse(ImportService.stillSame(classA, ImportService.holdingFor(typed("NO0010337678", "20", null), TODAY)));
        assertTrue(ImportService.stillSame(classA, ImportService.holdingFor(typed("NO0010582984", "20", null), TODAY)));
        assertTrue(ImportService.stillSame(classA, ImportService.holdingFor(typed(null, "20", null), TODAY)));
    }

    @Test
    void aShareKeepsItsRememberedMatchWhateverTheIsin() {
        ParsedHolding share = new ParsedHolding("MOWI ASA", null, "NO0010000001", "NOK",
                BigDecimal.TEN, null, null, null, BigDecimal.TEN);
        assertTrue(ImportService.stillSame(instrument("MOWI.OL", "Mowi ASA"), share));
    }

    private static AccountRepo.StoredHolding held(String isin, String symbol, String name) {
        return new AccountRepo.StoredHolding(1, symbol, name, "NOK", "FUND", "YAHOO", true,
                BigDecimal.TEN, null, BigDecimal.TEN, null, null, isin, null);
    }

    private static ImportService.PreviewRow row(String isin, String symbol, String name, boolean fund) {
        return new ImportService.PreviewRow(0, name, null, isin, "NOK", BigDecimal.TEN, null, null, BigDecimal.TEN,
                "CONFIRMED", symbol, name, null, null, false, fund, null, "NOK");
    }

    @Test
    void theFundsAFileLeavesOutAreNamed() {
        List<AccountRepo.StoredHolding> held = List.of(
                held("NO0010582984", null, "By isin"), held(null, "0PB.IR", "By symbol"),
                held(null, null, "By name"), held("NO0010337678", "0PD.IR", "Gone"));
        assertEquals(List.of("Gone"), ImportService.dropped(held, List.of(
                row("NO0010582984", null, "x", true), row(null, "0PB.IR", "y", true),
                row(null, null, "by name", true), row("NO0010337678", "0PD.IR", "Gone", false))));
    }

    @Test
    void aFileWithoutFundsDropsNone() {
        assertEquals(List.of(), ImportService.dropped(List.of(held(null, "0PB.IR", "Kept")),
                List.of(row(null, "MOWI.OL", "MOWI ASA", false))));
    }
}
