# Fund Entry By ISIN Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan wave by wave. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Enter each fund once by ISIN, get the right share class, and see how old its price is.

**Architecture:** A `fund` flag travels from the parsed row to the preview row. Fund rows resolve through a new `InstrumentResolver.resolveFund`, are stored with their ISIN and kind `FUND`, and go to their own account. Valuation reports the date behind each price and counts a fund's move as today's only when its NAV is dated today.

**Tech Stack:** Java 17, Javalin 7, PostgreSQL, JUnit 5, OkHttp, vanilla ES modules.

**Spec:** bounded change, no spec. Intent: `docs/superpowers/changes/2026-12-fund-entry-by-isin/intent.md`.

## Global Constraints

- Share rows resolve, match and store exactly as before. `InstrumentResolver.resolve` is not edited, and only fund rows write or look up `instrument.isin`.
- Yahoo stays the price source. Money is `BigDecimal`.
- Shipped migrations are never edited. The new one is `V015__holding_value_date.sql`, listed in `Db.MIGRATIONS`.
- Every folder README and `docs/API.md` stays true.
- No test or browser check writes to the real database.

## Risks (worst first)

1. **R1 A wrong share class is confirmed.** It misprices real money silently. Task 1 gets the most tests.
2. **R2 A DNB import removes funds or counts them twice.** Task 3 splits accounts and names the funds that would go.
3. **R3 The unique ISIN column rejects or misdirects a write.** CI has no database, so Task 4 drives the SQL in a throwaway cluster.
4. **R4 Share imports change.** The share path stays separate and the existing tests must pass unedited, apart from new constructor arguments.
5. **R5 A wrong class is the only candidate Yahoo returns within 6%.** Accepted for entry by name; the form asks for the ISIN first.
6. Ruled out: scraping DNB's fund pages, and importing Nordnet transactions without a real file.

---

### Task 1: Resolve a fund by ISIN, or by the closest NAV

**Files:**
- Modify: `demo/src/main/java/stockapp/market/InstrumentResolver.java`, `demo/src/main/java/stockapp/market/README.md`
- Modify: `demo/src/main/java/stockapp/web/AggregatorApi.java` (`lookup`)
- Test: `demo/src/test/java/stockapp/market/FundResolutionTest.java`

**Depends on:** none

**Model:** session

**Interfaces:**
- Produces: `Resolution resolveFund(String isin, String name, String currency, BigDecimal expectedNav)`; `static boolean isIsin(String)`.

**Brief:** An ISIN is exact: its search result is used, the NAV is still checked, and the name is never tried after a known ISIN. An ISIN that Yahoo does not know may be matched by name, but always goes to review. Without an ISIN, up to 10 funds from the name searches are priced, other currencies are dropped, and the closest NAV wins. A second fund within 6% sends the row to review. The manual lookup offers funds whatever their suffix, in the holding's currency only.

Tests, through a real `YahooClient` whose OkHttp interceptor returns canned JSON:
- KLP by name at NAV 1654.64, with N (1688.69) listed before S-100 (1654.64): review, suggesting S-100, with N named in the note.
- The same search at NAV 3868.99: class P is confirmed, and it is the closest.
- ISIN: confirmed without any name search. ISIN with a NAV 20% off: review, no name search.
- Unknown ISIN with a matching name: review.
- A DKK class at the same number is never chosen. Nothing found: unresolved.

**Steps:**
- [x] Write the tests; see them fail to compile.
- [x] Implement; run `./mvnw -q test -Dtest='FundResolutionTest,InstrumentResolverTest'`; see it pass.
- [x] Update the README. Commit.

### Task 2: Date every price, and count a fund's move only on its own day

**Files:**
- Create: `demo/src/main/resources/db/migration/V015__holding_value_date.sql`
- Modify: `demo/src/main/java/stockapp/Db.java`, `demo/src/main/java/stockapp/repo/AccountRepo.java`, `demo/src/main/java/stockapp/service/Valuation.java`, `demo/src/main/java/stockapp/service/ValuationService.java`
- Test: `demo/src/test/java/stockapp/service/ValuationTest.java`

**Depends on:** none

**Model:** session

**Interfaces:**
- Produces: `StoredHolding` gains trailing `String isin, LocalDate valueAsOf`, and the 10- and 12-argument constructors keep working; `ValuedHolding` gains `String isin, LocalDate pricedOn`.

**Brief:** `pricedOn` is the quote's Oslo date when the holding is live, else the stored value date, which is null when it is the snapshot's own. A `FUND` whose quote is not dated today has a null day change.

Tests: a fund NAV two days old has no day change but is live with `pricedOn` set; a NAV dated today has one; a share with an old quote keeps its day change; an unpriced holding reports its stored value date.

**Steps:**
- [x] Write the tests; see them fail.
- [x] Implement; run `./mvnw -q test -Dtest='ValuationTest,MigrationsTest'`; see it pass. Commit.

### Task 3: Store funds with their ISIN, kind, date and own account

**Files:**
- Modify: `demo/src/main/java/stockapp/importer/ParsedHolding.java`, `demo/src/main/java/stockapp/importer/DnbBeholdningParser.java`, `demo/src/main/java/stockapp/repo/InstrumentRepo.java`, `demo/src/main/java/stockapp/service/ImportService.java`, `demo/src/main/java/stockapp/web/AggregatorApi.java`
- Test: `demo/src/test/java/stockapp/importer/DnbBeholdningParserTest.java`, `demo/src/test/java/stockapp/service/ImportServiceTest.java`

**Depends on:** 1, 2

**Model:** session

**Interfaces:**
- Produces: `ManualFund` gains `LocalDate valueAsOf`; `PreviewRow` gains `boolean fund, LocalDate valueAsOf`; `Preview` gains `String fundAccountName, List<String> dropped`; `InstrumentRepo.upsertFund(isin, symbol, name, currency, priceSource, verified)`.

**Brief:** Sheets whose name ends in `Fund` produce fund rows. Fund rows from a file are committed to "`<broker>` Fond" and other rows to the broker's account; a file without funds writes no fund account. `dropped` names the stored funds a file leaves out. A typed fund needs units (a missing quantity cannot be stored), and its ISIN must be shaped like one. A remembered match is ignored when its ISIN differs from the row's. A fund match that is not settled is stored without a symbol, so it is never priced from a guess.

Tests: fund sheets set the flag and share and bond sheets do not; a typed fund without units, with a malformed ISIN or with a future value date is refused; a remembered match with another ISIN is not reused; a dropped fund is named, matched by ISIN, symbol or name.

**Steps:**
- [x] Write the tests; see them fail.
- [x] Implement; run `./mvnw clean test`; all pass. Commit.

### Task 4: The form, the holdings table and the end-to-end check

**Files:**
- Modify: `demo/src/main/resources/public/js/holdings.js`, `docs/API.md`, `docs/ARCHITECTURE.md`, `README.md`, and the README of each changed folder

**Depends on:** 3

**Model:** session

**Brief:** The ISIN is the first column and is filled in on edit. An untouched row sends its old date. When only the units change, the value follows from the last price. The preview says where funds go and which ones a file would remove. A live fund shows its NAV date, and an unpriced one shows its own value date.

**Steps:**
- [x] Implement the screen and correct "Neither broker exports funds".
- [x] Start a throwaway PostgreSQL cluster and app copy on spare ports, with no eToro or bank keys.
- [x] Check: enter by ISIN, edit and keep the ISIN, a near tie goes to review and can be fixed, a DNB file splits, a shares-only file leaves funds alone.
- [x] Check 375 px, light, dark and the console.
- [x] Update the docs; run `./mvnw clean test`. Commit.

## Changed While Building

- A fund matched by name is never confirmed, even when only one class fits. Against the real Yahoo, the search left out the right KLP class and the neighbour 2% away was confirmed. The preview gained a "Use this" button to accept the suggestion.
- An unmatched share is stored as kind `OTHER`, not `FUND`, so that the NAV date rule never applies to it.

## Waves

| Wave | Tasks | Why |
|---|---|---|
| 1 | 1, 2 | They own different files. |
| 2 | 3 | It uses both, and edits `AggregatorApi` after Task 1. |
| 3 | 4 | It shows what Task 3 returns. |

After the last wave: the final review, then a pull request.
