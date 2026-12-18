# web

HTTP routes, who may reach them, and the error contract. `Api` serves the health check and the JSON 404 under
`/api/*`; `AggregatorApi` serves holdings under `/api/holdings/*`. Every
endpoint is documented in `docs/API.md`.

## What's inside

- **`AccessGuard`** — `register(routes)`: runs before every request, files included. Lets in this machine, and the owner's phone through Tailscale Serve; `remoteAccess(host, login)` says whether the phone part is on.
- **`Api`** — `register(routes)`: the health check, ending with the JSON 404 catch-all.
- **`AggregatorApi`** — `register(routes)`: holdings, history, file imports, fund entry, eToro sync, bank linking and sync, symbol lookup, and fixing a holding's match.
- **`HousingApi`** — `register(routes)`: the housing calculator, `POST /api/housing/calculate`; `parse(body, holdings, today)` reads its body, with the holdings as the default funds.
- **`ErrorHandlers`** — `register(routes)`: every exception to a status code and `{"error": …}`.
- **`Json`** — `parseObject(body)`, `requireString`, `optString`, `requirePositiveDecimal`, `optNonNegativeDecimal`, `requireOneOf`; `write(value)` for responses.
- **`GsonMapper`** — makes Javalin's `ctx.json()` use Gson.
- **`BadRequest`**, **`Forbidden`**, **`NotFound`** — throw these for 400, 403 and 404.

## Not here

- Logic. A handler validates input, calls a service, and returns its result.

## Rules

- **A proxied request is never local.** Any `X-Forwarded-*` or `Tailscale-*`
  header means the configured address and login are required, whatever the
  `Host` header says.
- **One error shape.** Throw `BadRequest`, `NotFound` or a domain exception;
  `ErrorHandlers` is the only place that maps them to status codes, always as
  `{"error": "..."}`. Messages are written for a person to read.
- **Unexpected errors are logged, not returned.** A 500 carries a generic
  message; the stack trace goes to the log.
- **Read request bodies through `Json`**, so a bad field produces a precise
  400 instead of a generic binding failure.
- The `/api/*` catch-all is registered last, so an unknown path gets a JSON 404
  instead of the single-page app's `index.html`.
- A new or changed endpoint is updated in `docs/API.md` in the same change.
  `ApiDocsTest` fails the build when a registered route is missing from the
  doc, or the doc names a route that no longer exists.
