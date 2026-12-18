# Moneyball

Your own money in one place: real holdings from DNB, Nordnet and eToro, bank
balances through Enable Banking, all valued in NOK, and a housing calculator
that tells you what you can buy under the Norwegian lending rules.

Java 17 · Javalin 7 · PostgreSQL · Yahoo, Norges Bank, eToro and Enable Banking
· a vanilla-JS front end with no build step. Single user: this machine, and
optionally your own phone.

Paper trading (watchlists, US stock charts, a simulated portfolio, alerts on
Alpaca) moved to the separate private **Ticker** repository. If both apps run
on one machine, give them separate databases with `DB_URL`.

## Housing calculator

`/housing` answers: can I buy at this price, what is the most I can pay and
which rule stops me (5 × income, 10 % equity, or the stress test), and should
I put in the minimum equity or more. Bank balances, investments and the gain
on them come from the holdings; everything else is typed in and kept in the
browser. The rules and tax rates live in `HousingCalculator.Rates`, with their
sources.

## Holdings — your real brokers, in one NOK total


![The Holdings view, combining several brokers into one NOK total](docs/screenshots/holdings.png)

*Both screenshots use invented holdings — the figures are not anyone's real
portfolio. Market prices in them are genuine.*


Drop in an export and it becomes one combined total:

| Broker | How | Identified by |
|---|---|---|
| **eToro** | **live API** — no export needed | eToro instrument id |
| **Nordnet** | *Aksjelister* (`.csv`) | name — no ISIN, no ticker |
| **DNB** | holdings report (`.xlsx`) | ticker, or ISIN |
| **Bank accounts** | **Enable Banking** — BankID at your bank | the bank's account id |

DNB emits two different holdings workbooks and both are read: the Norwegian
one, with an `Aksjer` sheet keyed by ticker and a `Total` sheet to reconcile
against, and `DNBBeholdning.xlsx`, which has English headers and one sheet per
asset class. The second carries an ISIN — the one exact identifier any of these
files offers — so its rows are looked up by ISIN first, and by name only if
that finds nothing.

eToro is the only one of the three offering a personal API. Add
`ETORO_API_KEY` and `ETORO_USER_KEY` to `.env` (Settings → Trading → API Key
Management, Read permission) and a **Sync eToro** button appears. While the app
runs, it also syncs eToro once a day after the US close. Its holdings
are valued by eToro rather than re-priced here — an eToro account can mix plain
shares with leveraged CFDs, shorts and copy portfolios, and only the first is
something a share price could value. Leverage and short positions are labelled
in the table rather than shown as though they were ordinary stock.

- **Live pricing where it exists.** Shares, ETFs and Norwegian mutual funds
  are priced from Yahoo in their own currency — Oslo Børs, Stockholm and US
  listings alike. Norges Bank supplies the NOK rates.
- **Funds are entered once, then priced live.** The saved exports list no
  mutual funds, so you type each one in with its ISIN, units and value. The ISIN
  names the exact share class; without it, the closest fund by name is suggested
  and you confirm it. The NAV's date is shown, since it is usually a day or two old.
- **Honest where it isn't.** Anything without a verified symbol carries the
  value your broker last reported, stamped with its date. The total says so:
  *"412 500 kr — 99.9% priced live, 600 kr as of 14 Aug"*.
- **Matches are verified, not guessed.** The exports rarely identify an
  instrument exactly — Nordnet's has only a name — so an instrument is resolved
  from a name or ticker and then checked against the price in your own file. A
  mismatch is refused and handed to you to fix rather than quietly believed —
  which is what caught a Nordnet line called "AEye A" resolving to AudioEye
  (`AEYE`) when the holding was AEye Inc (`LIDR`). A holding that was not
  settled at import has a **Fix match** button in the table: pick its listing
  and it is priced live from then on, without importing the file again.
- **Imports are reversible.** Each one writes a dated snapshot rather than
  editing holdings, so re-importing is safe.
- **A value history for every day.** The chart values your latest import at
  each day's closing price and exchange rate, from your first import to today.
  Trades made between imports appear at the next import or eToro sync, and
  anything without a market price stays at the value your broker reported.
  With eToro keys set, eToro is synced once a day while the app runs.
- **Bank balances count too.** Link a bank and its account balances join the
  total, synced once a day alongside eToro. See [Bank balances](#bank-balances)
  below.

Broker exports live in `imports/`, which is gitignored.

## Requirements

| | |
|---|---|
| Java | **17 or newer** (Javalin 7 is compiled for 17) |
| Maven | not required — the repo ships a wrapper |
| PostgreSQL | 12+ |

## Setup

**1. Configure**

```bash
cp .env.example .env
```

Fill in your PostgreSQL password. eToro and Enable Banking keys are optional;
each feature hides itself until its keys are set.

**2. Create the database**

Only an empty database is needed. The app creates and migrates its own tables
on startup.

```bash
createdb -h localhost -p 5433 -U postgres postgres
```

**3. Run**

```bash
./run.sh          # macOS, Linux
.\run.bat         # Windows
```

The launcher checks your `.env`, finds a JDK 17+, verifies the port is free,
then starts the server. Open <http://localhost:9090>.

Other ways in:

```bash
cd demo && ./mvnw compile exec:java         # macOS, Linux, Git Bash, WSL
cd demo && .\mvnw.cmd compile exec:java     # Windows
./run.sh --package                          # build demo/target/ticker.jar
.\run.ps1 -Package                          # the same, on Windows
```

The first `mvnw` run downloads Apache Maven (~9 MB, SHA-512 verified) into
`~/.m2/wrapper`. After that it is offline and instant.

## On your phone

Optional. [Tailscale](https://tailscale.com) connects your phone to this Mac
privately, at home and away. Nothing is published to the internet.

1. Install Tailscale on the Mac and the phone, signed in to the same account.
2. On the Mac, run `tailscale serve --bg 9090`. It prints the address, such as
   `https://mac.example.ts.net`. Use `serve`, never `funnel`.
3. Add the address, without `https://`, and your Tailscale login to `.env`, then
   restart Moneyball:

   ```bash
   TAILSCALE_HOST=mac.example.ts.net
   TAILSCALE_LOGIN=you@example.com
   ```

4. Open the address on the phone, and choose **Add to Home Screen** in the
   browser's share menu.

The Mac must be on and awake, with Moneyball running. Connect a bank on the Mac:
the bank sends the browser back to a `localhost` address. `tailscale serve
--https=443 off` turns it off again. What is checked, and why, is in
[`docs/SECURITY.md`](docs/SECURITY.md).

## Bank balances

Optional. Bank account balances arrive through
[Enable Banking](https://enablebanking.com), a licensed Open Banking
aggregator. You approve read-only access with BankID at your own bank; Ticker
never sees your BankID or your bank login. Enable Banking is free for private
individuals reading their own accounts ("restricted production").

**1. Register an application.** Sign in to the Enable Banking control panel
and add an API application in **Production**:

- Let the browser generate the key. It downloads a `.pem` file named after
  the application ID. Move it **outside this repository**, for example
  `~/.config/ticker/enablebanking.pem`. (`*.pem` is gitignored as a backstop.)
- Under redirect URLs, register
  `http://localhost:9090/api/holdings/banks/callback`. If the control panel
  refuses a localhost address, register `https://enablebanking.com/` instead
  and set `ENABLE_BANKING_REDIRECT_URL` to the same. Ticker then asks you to
  paste the address the bank sends you to after BankID.

**2. Activate it.** On the new, inactive application, choose **Activate by
linking accounts** and approve each bank with BankID. That is what makes the
application usable for free: the API then returns only the accounts you linked
there.

**3. Configure Ticker.** In `.env`:

```bash
ENABLE_BANKING_APP_ID=the-application-id
ENABLE_BANKING_KEY_FILE=~/.config/ticker/enablebanking.pem
```

Restart, open Holdings and press **Connect a bank**. Pick the bank, finish
BankID in the tab that opens, and the bank appears as an account named
"DNB (bank)", one holding per bank account at its balance.

Things to know:

- **Consent lasts up to 180 days.** That is the PSD2 limit. Holdings shows when
  each link runs out; after that, connect the bank again. You can revoke it
  sooner in your bank.
- **Banks limit unattended reads to about four a day.** The daily sync uses
  one; press **Sync banks** sparingly.
- **Booked balances are preferred over available ones.** "Available" can
  include a credit line, which is not your money.
- A key file that starts `BEGIN RSA PRIVATE KEY` is refused with the
  `openssl` command that converts it.

## How it fits together

```
browser ── /api/* JSON ──▶ Javalin ──▶ services ──┬──▶ PostgreSQL   what you own
   └─ static files (no bundler)                   ├──▶ Yahoo        Oslo, Stockholm, funds
                                                  ├──▶ Norges Bank  NOK exchange rates
                                                  └──▶ eToro        live eToro positions
```

- **Holdings** are stored as a dated snapshot per account. Their live prices
  are cached for a minute and refreshed in the background, so the page never
  waits on Yahoo. Daily closes and exchange rates are stored too, and the value
  history is rebuilt from them.
- **Your data** — holdings, snapshots, bank links — lives only
  in your database.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the full picture,
[docs/API.md](docs/API.md) for the endpoints, and
[docs/DESIGN.md](docs/DESIGN.md) for the interface rules.

## Database

The schema is applied automatically from versioned migrations in
`demo/src/main/resources/db/migration/`. Applied files are recorded in
`schema_migration`; each runs once, in its own transaction.

To change the schema, add the next `V0NN__name.sql` and append its filename to
the `MIGRATIONS` array in `Db.java`. Never edit a migration that has shipped.

## Tests

```bash
cd demo && ./mvnw test        # .\mvnw.cmd test on Windows
```

The tests cover the pure logic: holdings valuation, broker-file parsing,
instrument matching, Norges Bank rate parsing, range parsing and lookback
windows, quote arithmetic, sparkline downsampling, daily-job scheduling,
request validation and timestamp parsing. Anything needing a database or the
network is exercised by running the app, not by a mock.

Two tests guard the docs and the schema against drift: `ApiDocsTest` fails
when `docs/API.md` and the registered routes disagree, and `MigrationsTest`
fails when a migration file is missing from `Db.MIGRATIONS`.

GitHub Actions runs the suite on every push to `main` and every pull request,
on JDK 17 and 21 (`.github/workflows/ci.yml`).

`RealExportTest` also runs the parsers against whatever real exports are in
`imports/`, and skips itself when there are none.

## Configuration

Every value is read from JVM system properties, then environment variables,
then the nearest `.env` walking up from the working directory, then a default.
See `.env.example` for the full list. Useful ones:

| Variable | Default | Notes |
|---|---|---|
| `SERVER_PORT` | `9090` | |

## Troubleshooting

**`Text Blocks are only available with source level 15 and above`**
A stale `target/` built by an older JDK. Run `cd demo && ./mvnw clean compile`.
If VS Code keeps recreating it, its Java extension is using an old runtime —
point `java.jdt.ls.java.home` in your VS Code *user* settings at a JDK 17+ and
reload the window.


**`Connection refused` on startup**
PostgreSQL is not running, or `DB_URL` points at the wrong port. Note the
default here is **5433**, not the usual 5432.

**Port already in use**
The launcher reports which process holds it. Change `SERVER_PORT` in `.env` or stop
that process.

## Security

`.env` is gitignored and is the only place credentials belong. Build output and
broker exports are not tracked. The app listens on 127.0.0.1 only and has no
login of its own, which suits a single-user tool and rules out hosting it as-is.
Your phone reaches it through Tailscale, see [On your phone](#on-your-phone).

See [docs/SECURITY.md](docs/SECURITY.md).

## Licence

For educational and personal use.
