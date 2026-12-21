# Architecture

This document explains how the pieces fit and *why* they are built this way.
What each folder contains, and the rules for working in it, live in a
`README.md` in that folder — start at
[`demo/src/main/java/stockapp/README.md`](../demo/src/main/java/stockapp/README.md).

## Shape

```
  browser    resources/public/   index.html, css/, js/ (holdings, housing, chart, api…)
                 │ fetch /api/*
  web        AggregatorApi /api/holdings/*  ·  HousingApi /api/housing/*  ·  Api (health, 404)
                 │
  services   ImportService · ValuationService + Valuation · HoldingsHistorySync
             EtoroSyncService · BankSyncService · FxService · HousingCalculator · Scheduler
                 │                                   │
  repo       accounts, snapshots, instruments,   clients: yahoo/, norgesbank/, etoro/,
             closes, rates, bank links             enablebanking/
                 │
             PostgreSQL (HikariCP)
```

Paper trading (watchlists, US stock charts, a simulated portfolio and alerts
on Alpaca market data) used to live here too. It moved to the separate
**Ticker** app in December 2026; this repository is now only your own money.

## Conventions

- **One HTTP client.** `App` builds a single `OkHttpClient`; each upstream
  client (`alpaca/`, `etoro/`, `enablebanking/`, `yahoo/`, `norgesbank/`) derives its own
  timeouts from it with `newBuilder()`, so they share one connection pool and
  one dispatcher, and shutdown releases them once.
- **One error contract.** Handlers throw `BadRequest`, `NotFound` or a domain
  exception; `web/ErrorHandlers` is the only place that maps them to status
  codes. See [API.md](API.md).
- **Logging** goes through SLF4J to the console and `logs/ticker.log`, rotated
  daily. Unexpected request errors are logged with their stack trace and never
  returned to the browser.
- **Loopback only.** The server binds to `127.0.0.1`; Jetty's default is every
  interface. The owner's phone comes in through Tailscale Serve, which proxies
  to that port, and `web/AccessGuard` checks every request. See `SECURITY.md`.

## What is stored and what is not

This is the decision most of the design hangs off.

| Data | Where | Why |
|---|---|---|
| Asset universe (~14.7k) | PostgreSQL | Changes rarely; search must be instant |
| Daily bars | PostgreSQL | Powers portfolio history; offline fallback |
| Intraday bars (5Min/30Min/1Hour) | Memory, 30 s–5 min TTL | Large, stale in seconds, needed only to draw |
| Quotes | Memory, 15 s TTL | Same |
| Sparklines | Memory, 30 s TTL | Derived from a single batched bars call |
| Watchlists, trades, positions, alerts | PostgreSQL | Yours; must survive a restart |
| Daily closes and rates for holdings | PostgreSQL | The value history is rebuilt from them without waiting on the network |

Persisting intraday bars was considered and rejected. It would add millions of
rows a month for data that nothing reads after the chart is painted, and the
API serves it in one round trip anyway.

## Failure behaviour

The app degrades rather than erroring:

| Failure | Behaviour |
|---|---|
| A scheduled job throws | Caught and logged; the schedule survives |

The last two are the ones that bite quietly. A `ScheduledExecutorService` task
that throws is cancelled for the lifetime of the process with no message at
all, which is why every job body is wrapped.

## The aggregator

A second, separate world: real holdings imported from brokers, valued in NOK.
It shares nothing with the simulated portfolio — separate tables, separate
endpoints, separate screen — which is what made it additive rather than a
rewrite.

```
importer/     broker files -> rows
market/       rows -> verified symbols
yahoo/        prices: Oslo, Stockholm, US, funds
norgesbank/   NOK exchange rates
etoro/        live eToro positions
enablebanking/  bank balances, consented with BankID
service/      import, eToro and bank sync, valuation
repo/         accounts, snapshots, instruments, rates, bank links
web/          /api/holdings/*
```

### Identity, usually without an ISIN

An ISIN names an instrument exactly, and the resolver tries it first when a row
has one: `DNBBeholdning.xlsx` carries one on every row, and a hand-entered fund
may. But Nordnet's export has only a name and DNB's main report only a ticker,
so for most rows identity is inferred — and inference needs a check. Three
things make it safe:

1. **Currency pins the exchange.** A NOK holding is on Oslo Børs, SEK is
   Stockholm. That eliminates most wrong candidates before a price is fetched.
2. **Derivatives are filtered out.** Yahoo's search returns options contracts,
   and an option often trades near its underlying — so it can pass a price
   check. Filtering on instrument type and OCC symbol shape is what makes the
   price check trustworthy rather than merely usually right.
3. **The export's own price is the proof.** If the resolved symbol's live price
   disagrees with the broker's, the match is refused and handed to a human.

**Funds are the hard case**, so they resolve apart from shares, in
`InstrumentResolver.resolveFund`. Nordnet's export has no funds and DNB's fund
sheets may be empty, so they are entered by hand into their own accounts ("DNB
Fond" and "Nordnet Fond"). Fund rows in a DNB file go there too, because an
import replaces its account's whole snapshot and a shares-only file would remove
them.

Only an ISIN confirms a fund. Share classes share a name and can be 2% apart,
and Yahoo's search returns at most seven of them, not the same ones every time.
So the class that fits the typed NAV may be a neighbour of one Yahoo left out. A
match by name is therefore the closest NAV, suggested for a person to accept.
A fund's value and cost are entered in NOK, but the fund may be priced in euro or
dollars. The holding's currency stays NOK, so an exchange rate never changes what
was paid, and the instrument keeps the currency of the price.
`StoredHolding.priceCurrency()` picks between them, and only funds differ: a
share priced in another currency than its holding is the wrong listing.

The ISIN is kept on the instrument, for funds only: a share's ISIN covers
listings in several currencies, so it does not name one price.

Yahoo's NAVs match Nordnet's for the same date but arrive about a trading day
later (checked December 2026). A fund's move counts as today's only when its NAV
is dated today, and the table shows the NAV's date.

Only a settled mapping is remembered as an alias. It is stored under the
row's strongest label — ISIN, else ticker, else name — and looked up under all
three, so a match remembered by name before a file carried an ISIN is still
found once it does. Caching an unverified guess
would skip the price check on every future import — which is how a wrong match
becomes permanent and invisible.

A row that was not settled at import can be settled later, from the holdings
table, without the file: `ImportService.fixMatch` takes the symbol the user
picks, refuses one that trades in another currency than the holding (the live
price is converted from the holding's currency), and moves the account's
holdings to that symbol's instrument in every snapshot, so the history is
repriced too. It moves the holdings rather than editing their instrument,
because an unconfirmed instrument can be shared by holdings in other accounts
that are something else. Each holding keeps the label its row came in under
(`holding.label`), and the fix is remembered under it for the next import.

### eToro: linked, not imported

eToro is the only one of the three brokers with a personal API, so its holdings
arrive live. Two static keys (`x-api-key`, `x-user-key`, plus a fresh
`x-request-id` per request), no OAuth exchange, no refresh.

The design decision that matters is that **eToro holdings are never re-priced.**
`liquidationValueAccountCurrency` — what eToro says a position is currently
worth — is taken as authoritative, and the only work left is USD→NOK.

That is not laziness, it is the only correct option. An eToro account can hold
plain shares, leveraged CFDs, short positions and copy portfolios side by side.
Only the first is "N shares of X" that a share price could value; a 5× short or
a copy portfolio is not. eToro already knows what each is worth. Resolving them
to tickers and multiplying by a price would produce numbers that look right and
are not.

**Copy trades come from `/pnl`.** `aggregate-portfolio` lists only the
positions opened by hand. It reports each copy trade as one summary under
`mirrors`, with no positions inside it. When `mirrors` is not empty, the client
takes the positions from `/pnl`, which lists the copied ones too, and keeps the
totals from `aggregate-portfolio`, because `/pnl` has no cash figure. The cash
held inside each copy trade (`mirrorAvailableCash`) is added to the cash line.
Read alone, `aggregate-portfolio` showed about 4 % of a copying account.

Leverage and direction are stored per holding and surfaced in the UI, because a
table that renders a leveraged short identically to a shareholding is quietly
lying about the risk.

Three things about eToro's API that cost time and are not in its documentation:

- **It hangs under HTTP/2.** The same request answers in 0.2s over HTTP/1.1 and
  never responds over HTTP/2. OkHttp prefers HTTP/2 via ALPN, so the client
  pins `Protocol.HTTP_1_1` — without it every call stalls for the full read
  timeout and looks like a credentials problem.
- **Instrument metadata lives at `/market-data/instruments?instrumentIds=`**,
  and spells the key `instrumentID` where the portfolio endpoint spells the same
  thing `instrumentId`. `instrumentTypeID` is a number, not a description.
- **`x-request-id` must be a real GUID.** A malformed one is rejected with
  `RequestIdNotValidGuid` rather than ignored.

### Bank balances: a consent, then a daily read

Bank accounts come through Enable Banking, a licensed aggregator that is free
for a private individual reading their own accounts. Unlike eToro there is no
static key that grants access: the application signs each request with its
private key (an RS256 JWT, `kid` = application ID), and each bank must be
consented with BankID first.

Linking is a round trip through the browser. `BankSyncService.connect` asks
for the bank's login page and remembers a random `state` for 30 minutes; the
bank sends the browser back with a `code` and that `state`; `complete` turns
the code into a session and stores it in `bank_link`. The callback can land on
Ticker itself or, when the control panel will not register a localhost
address, on a page outside it whose address the user pastes in. Both go
through the same check of `state`.

From then on a linked bank is just another account, "DNB (bank)", with one
holding per bank account valued at its balance and `price_source` NONE, so the
total, the account cards and the value history need no special case. Booked
balances are preferred over available ones, which can include a credit line.
The daily holdings job syncs every link whose consent is still valid; a link
that is expired or refused is reported in the results and the other banks
still sync. Consent lasts at most 180 days (PSD2), after which the user
connects the bank again; the stored balances stay as they were.

### Simulated accounts are shown, never counted

An eToro demo account reports a portfolio exactly like a real one, practice cash
included. Synced without a flag it lands in the combined total — the first demo
sync here turned 410k NOK into 1.4M.

`account.simulated` excludes such an account from every aggregate: the total,
the live/as-of split, the cost basis and the account count. It stays visible,
labelled, with its value reported separately as `simulatedNok`. This is the same
rule the paper portfolio follows, and the flag lives on the account rather than
being derived from configuration, because `ETORO_DEMO` can be flipped later
while a snapshot taken under it stays in the database forever.

### Snapshots, not mutations

An import writes a whole dated snapshot. Re-importing replaces that date
cleanly, and an undo is a delete. Neither broker exports transactions this app
could rebuild history from: DNB's "Mine ordre" is twelve months of orders and
cannot describe current positions, so it is detected and rejected.

### A value history from closes, not from imports

The history chart is rebuilt, not stored, the same way the paper portfolio's
curve is rebuilt from its trade log. For each trading day since the first
import, every real account's snapshot in force that day is valued at that day's
close and Norges Bank rate, through the same `Valuation.value` the live total
uses — so today's point equals the headline figure. A missing close or rate
carries the last one forward; anything without a price keeps its reported
value.

The closes (`instrument_close`) and rates (`fx_rate`) are stored, so the chart
reads only the database. `HoldingsHistorySync` fetches what is missing in the
background: at startup, after every import or eToro sync, and once a day. Each
run also refetches the last few stored days, because a close taken while a
session was open was a live price.

What it cannot see is a trade made between imports: until the next import or
sync, the curve values the holdings the last import described. For eToro and
linked banks the scheduler syncs once a day while the app runs, which keeps
that window to a day; file imports stay as fresh as the last file.

### Two valuation paths, reported separately

An instrument with a verified symbol is priced live and converted at the Norges
Bank rate. Everything else keeps the value its broker reported, with the date
attached. The split is surfaced in the total rather than blurred, because
presenting an old broker figure as current is a small lie that compounds.

Bank balances are kept apart from both paths. A balance is cash, not an
investment: it counts towards the total, which is a net worth, but `Valuation`
measures everything about the investments without it - their own total, the
live share, each holding's weight - and returns the balances in a separate
list. Otherwise a large balance would shrink every weight and read as unpriced
money, when it is exact as of its last sync. The holdings page shows them in
their own Cash table, and names a bank in its warning only once its balances
are more than a day old.

The sums live in `Valuation`, which does no I/O and is unit-tested.
`ValuationService` feeds it whatever prices are cached, however old, and
refreshes anything past a minute in the background — so the holdings page
never waits on Yahoo.

Norges Bank quotes SEK and DKK **per hundred**, flagged by a `UNIT_MULT`
column. Rates are normalised to "1 unit = n NOK" on the way in; taking
`OBS_VALUE` at face value values a Swedish holding at a hundred times its worth.

## Front end

No framework and no build step. The whole client is ES modules served straight
from the classpath.

The modules and the rules for working in them are in
[`public/js/README.md`](../demo/src/main/resources/public/js/README.md).

Routing uses the History API against real paths (`/AAPL`, `/portfolio`), with
Javalin's `spaRoot` serving `index.html` for unmatched paths. A catch-all
`GET /api/*` is registered last so an unknown API path returns a JSON 404
rather than HTML the client would try to parse.

`chart.js` publishes the trend colour to `--trend` on the document root, and
the range pills read it. One writer means the control and the line cannot
disagree.

Two subtleties in the chart worth preserving:

- The x axis is spaced by **index**, not timestamp. Real timestamps render the
  overnight gap as a long flat stretch and squash the session that matters.
- The reveal animation has a `setTimeout` backstop. `requestAnimationFrame`
  does not fire while a document is not being composited — a background tab, a
  hidden panel — and since all drawing lives in the rAF callback, without the
  backstop the canvas stays permanently blank in those states.

## The housing calculator

`POST /api/housing/calculate` answers "what can I buy, and should I put in
minimum equity or more?" under the Norwegian lending rules. It belongs to the
holdings half and only reads it: cash, investments and unrealised gain come
from `ValuationService.valueEverything()` unless the request overrides them.
Nothing is stored; the screen keeps its inputs in `localStorage`.

The arithmetic is `HousingCalculator`, pure and tested like `Valuation`. The
rules and tax rates are one `Rates` record, `NORWAY_2027`, with their sources
and the date they were checked, so a change in the law is a change of numbers.
The stress test runs as a bank's budget does: net pay less living costs,
common costs and every loan at the stress rate.
