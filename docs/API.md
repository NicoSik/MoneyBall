# HTTP API

All responses are JSON. Errors are always `{"error": "message"}` with a status
code — one shape for the client to handle. Error messages are written to be
shown to a person.

| Status | Meaning |
|---|---|
| 400 | Malformed request (`BadRequest`) |
| 403 | Not from this machine or the owner's phone, or a write from another website (`Forbidden`); applies to every path |
| 404 | No such account, instrument or endpoint (`NotFound`) |
| 422 | A valid request the app refused — a broker file it could not read or reconcile |
| 502 | An upstream failed — eToro or Enable Banking rejected the keys, rate-limited or is unreachable |
| 500 | Unexpected; details are logged server-side, not returned |

Every mapping lives in `web/ErrorHandlers`.

---

## Meta

### `GET /api/health`
```json
{ "status": "ok", "time": 1786608477028 }
```

---

## Holdings (multi-broker aggregator)

Separate from `/api/portfolio`, which is the simulated one. These are real
imported holdings, valued in NOK.

### `GET /api/holdings`
```json
{ "totalNok": 412500.00, "investmentsNok": 362500.00, "cashNok": 50000.00,
  "liveNok": 361900.00, "asOfNok": 600.00, "livePercent": 99.83,
  "gainNok": 92500.00, "costBasisNok": 320000.00,
  "simulatedNok": 250000.00,
  "oldestAsOf": "2026-08-14", "accountCount": 2, "holdingCount": 12,
  "accounts": [{ "id": 1, "name": "Nordnet", "broker": "NORDNET",
                 "asOf": "2026-08-14", "valueNok": 230000.00, "holdingCount": 8,
                 "simulated": false }],
  "holdings": [{ "symbol": "MOWI.OL", "name": "Mowi ASA",
                 "kind": "STOCK", "currency": "NOK", "quantity": 120,
                 "avgCost": null, "price": 300.25, "valueNok": 36030.00,
                 "costBasisNok": null, "gainNok": null, "gainPercent": null,
                 "weight": 9.94, "live": true, "accountName": "DNB", "instrumentId": 42,
                 "isin": null, "pricedOn": "2026-08-14" }],
  "cash": [{ "name": "Brukskonto", "kind": "OTHER", "currency": "NOK",
             "quantity": 50000.00, "valueNok": 50000.00, "weight": null,
             "live": false, "accountName": "DNB (bank)" }],
  "fxRates": { "USD": 9.4515, "SEK": 0.994 } }
```

`live` is the field that matters: true means the value was computed from a
current price, false means it is the value the broker reported at import.
`pricedOn` is the date of the live price, or of a reported value older than its
account. A fund (`kind: "FUND"`) has a day change only when its NAV is dated
today, and is the only kind that has an `isin`.
`priceCurrency` is the currency of `price`. It differs from `currency`, which
`avgCost` is in, only for a fund priced in another currency than NOK.
`avgCost` and everything derived from it are null for DNB holdings, which
report cost basis only at portfolio level.

`totalNok` counts **real money only**. An account with `simulated: true` — an
eToro demo account — is excluded from it, from the live/as-of split and from
`accountCount`, and its value is reported separately as `simulatedNok`. It still
appears in `accounts` so it can be displayed and labelled.

Bank balances (accounts with `broker: "BANK"`, linked through Enable Banking)
are **cash, not investments**. They count in `totalNok`, which is a net worth,
and are reported as `cashNok`, with each bank account in `cash` rather than
`holdings`. Everything about the investments is measured without them:
`investmentsNok` is the total less `cashNok`, the live/as-of split and
`livePercent` are out of `investmentsNok`, and each holding's `weight` is its
share of `investmentsNok`. A balance has no weight.

### `GET /api/holdings/history`
```json
{ "points": [{ "date": "2026-08-14", "value": 411950.20 }] }
```
The combined value of every real account on each trading day, from the first
import to today. Each day values the snapshot in force that day at that day's
close and exchange rate; anything without a price keeps its reported value.
Reads only stored closes and rates, so it never waits on the network; a
background job keeps them current. Simulated accounts are excluded.

### `POST /api/holdings/import/preview`
`multipart/form-data` with a `file` part. Max 8 MB. Parses and resolves without
writing anything.

```json
{ "id": "98cf1e9d-…", "broker": "NORDNET", "accountName": "Nordnet",
  "asOf": "2026-08-14", "totalNok": 230000.00,
  "confirmed": 6, "needsReview": 1, "unresolved": 1,
  "rows": [{ "index": 5, "name": "AEye A", "ticker": null, "isin": null, "currency": "USD",
             "quantity": 200, "avgCost": 3.15, "lastPrice": 2.10,
             "valueNok": 3969.00, "status": "NEEDS_REVIEW", "symbol": "AEYE",
             "resolvedName": "AudioEye, Inc.", "livePrice": 12.60,
             "note": "Price differs by 500% — possible split, stale export, or wrong instrument",
             "knownAlias": false, "fund": false, "valueAsOf": null,
             "priceCurrency": "USD" }],
  "fundAccountName": "Nordnet Fond", "dropped": [] }
```

`status` is `CONFIRMED`, `NEEDS_REVIEW` or `UNRESOLVED`. A preview expires after
30 minutes. 422 with an explanation for an unrecognised or unreconcilable file.

### `POST /api/holdings/funds/preview`
Hand-entered mutual funds, which brokers' exports usually leave out. Returns the same
preview as a file import, so funds are confirmed, re-mapped and committed through
`/api/holdings/import/commit` like anything else.

```json
{ "accountName": "DNB Fond", "broker": "DNB",
  "funds": [{ "name": "DNB Global Indeks A", "isin": null,
              "units": 120.5, "valueNok": 45000, "costBasisNok": 38000,
              "valueAsOf": null }] }
```

Send the **whole account** every time, not just a new fund: a commit replaces the
account's snapshot, so a single fund would replace everything else in it.

`isin`, `costBasisNok` and `valueAsOf` are optional; `name`, `units` and
`valueNok` are required. Only an `isin` confirms a fund. Without one the row
comes back as `NEEDS_REVIEW`, suggesting the fund by that name whose NAV is
closest to value ÷ units. The value and cost are always in NOK; a fund priced in
another currency is compared after conversion. `valueAsOf` is the date the value is from, null for
today. Numbers may be sent as strings, with a comma as the decimal separator.

### `POST /api/holdings/import/commit`
```json
{ "previewId": "98cf1e9d-…", "overrides": { "5": "LIDR" }, "skip": [7] }
```
Rows with `fund: true` are written to `fundAccountName` and the rest to
`accountName`; an account with no rows is not touched. `dropped` in the preview
names the funds held there that the file leaves out, which a commit removes.

`overrides` maps a row index to a symbol the user chose by hand; `skip` leaves
rows out entirely. Both may be empty. Returns the result plus a fresh valuation.

An overridden or auto-confirmed row is remembered as an alias, so it never needs
reviewing again. A row left unresolved is still imported — carried at its
broker-reported value — but deliberately *not* remembered, so the price check
runs again next time.

### `GET /api/holdings/lookup?q=&currency=&fund=`
Symbol search for the reconcile screen, filtered to the market the currency
implies, with a live price for each candidate so the right one is obvious. Funds
have no market suffix, so they are filtered by the currency of their price.
`fund=true` searches for a fund holding and returns funds in every currency.

```json
[{ "symbol": "LIDR", "name": "AEye, Inc.", "exchange": "NMS",
   "type": "EQUITY", "price": 2.14, "currency": "USD" }]
```

### `POST /api/holdings/accounts/{accountId}/instruments/{instrumentId}/match`
```json
{ "symbol": "LIDR" }
```
Gives an imported holding that is not priced live the symbol picked for it,
without importing the file again; the same choice as on the reconcile screen.
`instrumentId` is the holding's, from `holdings[].instrumentId`. The holding
moves to that symbol's instrument in every snapshot of the account that has
it, is priced live from then on, and the match is remembered for the
account's next import under the label the row came in under. Returns
`{"result": {...}, "holdings": {...}}`, where `result` is
`{ "symbol", "name", "holdings", "remembered" }`. `remembered` is false for a
holding imported before labels were kept and matched wrongly at the time; the
next import asks about it once more.

422 when the account is synced (eToro, a bank) rather than imported, when the
holding is not in the account's latest snapshot, when the symbol has no price,
or when it trades in another currency than the holding: the live price is
converted from the holding's currency, so another listing would be valued
wrong by the exchange rate.

### `GET /api/holdings/etoro/status`
```json
{ "configured": true, "demo": false }
```
`configured` is false when the keys are absent, which is how the UI decides
whether to offer a sync button at all.

### `POST /api/holdings/etoro/sync`
Pulls the live portfolio and writes it as a snapshot, the same destination a
file import writes to.

```json
{ "result": { "accountId": 3, "accountName": "eToro", "snapshotId": 12,
              "positions": 8, "accountCurrency": "USD",
              "totalNok": 48210.55, "cashNok": 1204.10, "unnamed": 0,
              "notes": ["2 leveraged position(s) — valued by eToro, not re-priced here."] },
  "holdings": { "…": "a fresh valuation of everything" } }
```

`notes` carries anything worth a person's attention — leveraged positions,
shorts, instruments that could not be named, or the fact that a demo account is
being synced. 502 with an explanation when eToro rejects the keys, rate-limits,
or is unreachable.

### `GET /api/holdings/etoro/raw?path=`
Returns an eToro response untouched. Everything in the client was written
against documentation rather than a live account, so this is what shows the real
shape when a field is not where it was expected. Read-only, and restricted to
paths on eToro's own API.

### Bank balances (Enable Banking)

Bank accounts linked with BankID through Enable Banking. Each linked bank is
stored as an account named "<bank> (bank)", one holding per bank account at its
balance. Every endpoint except the status returns 400 when
`ENABLE_BANKING_APP_ID` and `ENABLE_BANKING_KEY_FILE` are not set, and 502 with
an explanation when Enable Banking or the bank refuses.

### `GET /api/holdings/banks`
```json
{ "configured": true,
  "redirectUrl": "http://localhost:9090/api/holdings/banks/callback",
  "links": [{ "bank": "DNB", "validUntil": "2027-04-05T11:00:00Z",
              "expired": false, "accounts": 2 }] }
```
`configured` is false when the keys are absent, which is how the UI decides
whether to offer bank linking at all.

### `GET /api/holdings/banks/available`
The banks that can be linked in `ENABLE_BANKING_COUNTRY`:
```json
[{ "name": "DNB", "country": "NO", "maximumConsentSeconds": 15552000 }]
```

### `POST /api/holdings/banks/connect`
```json
{ "bank": "DNB" }
```
Starts the BankID login and returns the bank's page to open:
`{"url": "https://..."}`. Consent is asked for as long as the bank allows, at
most 180 days. The login must be finished within 30 minutes.

### `GET /api/holdings/banks/callback?code=&state=`
Where the bank sends the browser after BankID, when the registered redirect
URL is this app. Links the bank, syncs it, and answers with a short HTML page
saying what was linked or why not. A `state` this app did not start is refused.

### `POST /api/holdings/banks/complete`
```json
{ "url": "https://enablebanking.com/?state=...&code=..." }
```
The same as the callback, for when the registered redirect is not this app: the
address the browser landed on is pasted in. Returns
`{"result": {...}, "holdings": {...}}`, where `result` is
`{ "bank", "accountName", "accounts", "totalNok", "notes" }`.

### `POST /api/holdings/banks/sync`
Reads every linked bank whose consent is still valid and writes today's
snapshot of its balances. An expired link, or one the bank refuses, comes back
with `accounts: 0` and the reason in its `notes`; the other banks still sync. Returns `{"results": [...], "holdings": {...}}`.

### Also available
`GET /api/holdings/accounts`, `GET /api/holdings/instruments` — the raw rows,
useful for debugging. Nothing in the UI calls them.

---

## Housing calculator

### `POST /api/housing/calculate`
What a home can cost under the Norwegian lending rules, and how to finance it.
Every field is optional. Amounts are NOK; rates are shares (`0.055`), not
percentages. A negative amount, a rate or fall above 1, a term outside 1–50
years or a bad date is a 400.

| Field | Meaning |
|---|---|
| `annualIncome`, `netMonthlyIncome`, `livingCosts` | Gross salary; net pay and living costs for the stress-test budget |
| `studentLoan`, `studentLoanRate`, `studentLoanYears`, `otherDebt` | Debt that counts towards 5 × income |
| `otherDebtMonthly` | What the other debt costs a month; it counts in the stress-test budget and the monthly cost |
| `price`, `ownership` (`SELVEIER`/`BORETTSLAG`), `sharedDebt`, `monthlyCommonCosts` | The home |
| `rate`, `years` | The mortgage |
| `buffer`, `guarantee`, `extraEquity`, `expectedReturn` | Money kept back, a kausjon, equity above the minimum, the return you expect on investments |
| `monthlySavingBeforeJob`, `monthlySavingWithJob`, `jobStart`, `purchaseDate` | Saving until the purchase, split at the job start (ISO dates) |
| `cash`, `investments`, `unrealizedGain` | Override the holdings. Left out, they are `cashNok`, `investmentsNok` and `gainNok` from `GET /api/holdings` |
| `scenarioExtraMonthlySaving`, `scenarioStudentLoanReduction`, `scenarioMarketFall` | The what-ifs; the market fall defaults to `0.30` |

Returns `{ "holdings", "inputs", "rates", "result" }`. `result.maxPrice`
carries `price`, `limitedBy` (`INCOME`, `EQUITY` or `STRESS_TEST`) and the
three limits. `result.purchase` finances `price` three ways — `minimum`,
`chosen` and `maximum` equity — each with loan, loan-to-value, money left,
monthly cost now and under stress, and the interest-only payment when the
loan-to-value allows it. `result.scenarios` gives the maximum price after
`MORE_SAVING`, `LOWER_STUDENT_LOAN` and `MARKET_FALL`. The arithmetic is
`HousingCalculator`; the rules and their sources are `rates`.
