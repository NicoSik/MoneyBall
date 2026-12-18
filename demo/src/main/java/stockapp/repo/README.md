# repo

All PostgreSQL access. One class per table group, each borrowing a connection
from the pool per query.

## What's inside


Holdings:
- **`AccountRepo`** — `ensureAccount`, `listAccounts`, `findAccount`, `writeSnapshot(…)` (replaces that date's snapshot in one transaction, with each imported row's label), `snapshots(accountId)` (oldest first), `latestSnapshot`, `holdings(snapshotId)` (with a fund's ISIN, and its value's date when older than the snapshot), `label(snapshotId, instrumentId)`, and `remapInstrument(accountId, from, to)`, which moves one account's holdings to another instrument in every snapshot.
- **`InstrumentRepo`** — `upsert`, `upsertFund` (keyed by ISIN, else symbol; stores the currency the fund is priced in), `findByIsin`, `upsertExternal` (keyed by a broker's own id, e.g. eToro), `findById`, `findBySymbol`, `findByAlias`, `linkAlias`, `listAll`.
- **`FxRepo`** — `save(date, rates)`, and `latest()` for when Norges Bank is down. `saveHistory` and `history(from)` store and read dated rates for the value history.
- **`BankLinkRepo`** — bank consents through Enable Banking and their accounts: `save(bank, country, session)` (replaces that bank's earlier link), `all()`.
- **`ClosingPriceRepo`** — daily closes for priced holdings, keyed by symbol: `save(symbol, closes)`, `storedRange(symbol)`, `closes(symbols, from)`.

## Not here

- Business rules that are not about storage.

## Rules

- **Every query is a `PreparedStatement`** with bound parameters. No SQL is
  built from strings, including search.
- **Holdings are snapshots.** An import writes a whole dated snapshot of an
  account; it never edits holdings in place. Re-importing a date replaces it.
  The one exception is `remapInstrument`: fixing a holding's match changes
  which instrument it is, not what the broker reported.
- Schema changes are new migrations in `resources/db/migration/`, never edits
  here alone.
