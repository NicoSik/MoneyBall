# stockapp

The backend. `App` builds the whole object graph by hand in `main` — no
dependency injection — in the order things must happen: configuration, then the
database, then the network. `Config` resolves every setting once at startup
(system property, environment, `.env`, default). `Db` owns the connection pool
and applies the migrations in `resources/db/migration/`.

Everything else lives in a package. The app has two parts:

- **Holdings** — real accounts from DNB, Nordnet and eToro, plus linked bank
  balances, valued in NOK.
- **Housing calculator** — `service/HousingCalculator` and `web/HousingApi`. It
  reads the holdings' cash, investments and gain, and writes nothing.

| Package | What it is |
|---|---|
| `etoro/`, `enablebanking/`, `yahoo/`, `norgesbank/` | One client per external API |
| `importer/` | Reading broker export files |
| `market/` | Deciding which instrument an export row refers to |
| `model/` | Plain data shared across layers |
| `repo/` | PostgreSQL access |
| `service/` | The logic, for both parts |
| `web/` | HTTP routes, who may reach them, and the error contract |

## What's inside

**`App`**
- `main(args)` — validates config, migrates the database, builds every object, starts the server on 127.0.0.1.

**`Config`**
- `validate()` — warns on an empty DB password, and on half-configured phone access; nothing else is required.
- `summary()` — the startup configuration, without any secret.
- `get(key, default)`, `getInt`, `getBool` — one setting: system property, then environment, then `.env`, then the default.

**`Db`**
- `migrate()` — applies every migration not yet recorded, each in its own transaction.
- `MIGRATIONS` — the explicit list of migration files; `MigrationsTest` checks it against the folder.
- `connection()`, `dataSource()` — a pooled connection, or the pool itself.
- `close()` — shuts the pool down.

## Rules

- New objects are wired in `App`, in dependency order. Nothing constructs its
  own collaborators.
- New settings go in `Config` with a default, and in `.env.example`.
- `App` warns at startup when an Enable Banking application ID is set but its
  key file cannot be read, rather than letting bank linking vanish silently.
- The server binds to `127.0.0.1`. `web/AccessGuard` trusts Tailscale's identity
  headers only because nothing on the network can reach the port directly.
