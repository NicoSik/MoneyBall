# service

The logic of both halves of the app, between `web/` and `repo/`.

- **Holdings:** `ImportService` (file → preview → snapshot), `EtoroSyncService`,
  `FxService`, `Valuation` + `ValuationService`, and `HoldingsHistorySync`.
- **Both:** `Scheduler` runs the background jobs for each half.

## What's inside


Holdings:
- **`ImportService`** — `preview(filename, bytes)` parses and resolves without writing; `previewFunds(account, broker, funds)` does the same for hand-entered funds, checked by `holdingFor(fund, today)`; `dropped(held, rows)` names the funds a file would remove; `commit(previewId, overrides, skip)` writes the snapshot, funds to their own account, and remembers settled matches. `aliasKeys(isin, ticker, name)` is the order a row's labels are remembered and looked up in, and `stillSame(known, holding)` keeps a remembered fund from overruling another ISIN. `fixMatch(accountId, instrumentId, symbol)` gives a holding that was not settled at import its symbol afterwards, refusing a share listing in another currency (`currencyRefusal`) or a fund whose currency has no exchange rate (`fundRefusal`), and remembers it for the next import.
- **`EtoroSyncService`** — `sync()` writes the live eToro portfolio as a snapshot; `configured()`.
- **`FxService`** — `toNok(amount, currency)`, `rate(currency)`, `latestRates()` (cached for an hour, stored rates as fallback); `rateHistory(from)` reads stored dated rates, `fetchRateHistory(…)` fetches and stores them.
- **`Valuation`** — `compute(…)` produces every figure on the holdings page; `value(holding, …)` values one holding, live or as reported, with the date of its price, converting a fund from the currency it is priced in while its cost stays in NOK, and counts a fund's move only when its NAV is dated today; `history(…)` values every day since the first import at that day's close and rate; `isPriceable(holding)` says which holdings get a market price; `isCash(account)` says which accounts are bank balances, kept out of the investment figures. No I/O; tested.
- **`ValuationService`** — `valueEverything()` feeds `Valuation` the cached prices and starts a background refresh; `history()` feeds it stored closes and rates.
- **`BankSyncService`** — bank balances through Enable Banking: `connect(bank)` starts the BankID login, `complete(code, state)` / `completeFromUrl(url)` store the link and sync it, `syncAll()` writes each linked bank's balances as a snapshot, reporting an expired or refused bank without stopping the others; `links()` reports expiry.
- **`HousingCalculator`** — `compute(inputs, rates)`; `savingMonths(today, jobStart, purchase)` splits the months left at the job start; the most a home can cost and why (income, equity or stress test), minimum equity against more equity, monthly cost now and under stress, and what more saving, a lower student loan or a market fall would change. `annuity(…)`, `stressRate(…)`, `breakEvenReturn(…)`; `Rates.NORWAY_2027` holds the rules with their sources. No I/O; tested.
- **`HoldingsHistorySync`** — `refreshInBackground()` / `refresh()` fetch the closes and rates the history is missing; `missing(need, stored, today)` decides which date ranges those are.

Shared:
- **`Scheduler`** — `start()` / `close()`: once a day after the US close, the holdings day (eToro and bank syncs when configured, then the history refresh). `runHoldingsDay(…)` keeps a failed sync from skipping the others or the refresh.
- **`Cache`** — a small TTL map: `get(key, ttl, loader)`, `peek`, `peekStale`, `put`, `invalidate`.

## Not here

- HTTP concerns — status codes, request parsing (`web/`).
- Talking to an external API directly; that goes through its client package.

## Rules

- **The two halves never mix.** Simulated money must not reach a real total,
  and a simulated eToro account is excluded from every aggregate.
- **Never make a page wait on the network.** Serve what is cached, however old,
  and refresh in the background.
- **Keep sums pure.** Arithmetic worth testing goes in a class with no I/O, the
  way `Valuation` is separate from `ValuationService`.
- A scheduled job catches everything it throws. An uncaught exception cancels a
  `ScheduledExecutorService` task forever, silently.
