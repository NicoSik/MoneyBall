# Front end

ES modules served straight from the classpath — no framework, no bundler, no
build step. Edit a file, reload the page.

| Module | Role |
|---|---|
| `app.js` | Shell: theme, colour palette and routing between the two screens |
| `state.js` | Helpers shared by the shell and the views |
| `holdings.js` | Real holdings: totals, accounts, investments and cash, imports, fixing a match, fund entry, eToro sync, bank linking |
| `housing.js` | Housing calculator: what you can buy, minimum equity against more, the stress test and what-ifs |
| `chart.js` | Canvas renderer, scrub interaction, trend colour |
| `api.js` | Every `fetch`, and the one error shape |
| `format.js` | `Intl` formatters, built once at load |
| `dom.js` | `escapeHtml`, the error panel and small helpers |
| `toast.js` | Notifications, in an `aria-live` region |

## Exports

- **`app.js`** — nothing; it starts the app on load.
- **`holdings.js`** — `renderHoldingsView(main)`, `teardownHoldingsChart()`.
- **`housing.js`** — `renderHousingView(main)`, `teardownHousing()`.
- **`state.js`** — `safeStore(key, value)`.
- **`chart.js`** — `Chart`: `setData({ points, baseline, range })`, `destroy()`; scrubbing reports through `onScrub`.
- **`api.js`** — `api`, one method per endpoint (`holdings`, `holdingsHistory`, `previewImport`, `previewFunds`, `fixMatch`, `syncBanks`, `housing`, …), and `ApiError`.
- **`format.js`** — `usd`, `usdCompact`, `signedUsd`, `price`, `percent`, `signedPercent`, `shares`, `abbreviate`, `dateTime`, `axisLabel`, `tooltipLabel`, `direction`, `arrow`, `nok`, and `EMPTY` for a missing value.
- **`dom.js`** — `escapeHtml`, `qs`, `qsa`, `setHtml`, `setText`, `setDirectionClass`, `errorPanel`.
- **`toast.js`** — `toast(message, tone)`.

## Rules

- **One module per screen.** `app.js` routes; it does not render a view. A new screen is a new module exporting a `render…View(main, …)`.
- **Every request goes through `api.js`.** No `fetch` anywhere else.
- **Everything untrusted is escaped.** Company names, search text and broker
  file contents pass through `escapeHtml` before reaching `innerHTML`.
- **No third-party scripts or fonts.** The page must work offline.
- **Colour means direction only**, and never alone — every change also shows
  an arrow and a sign. The full interface rules are in `docs/DESIGN.md`.
- **Polling is bounded.** `holdings.js` asks again only while a price refresh is
  running, a limited number of times, and stops when the view is left.
