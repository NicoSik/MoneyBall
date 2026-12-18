# Phone Access Implementation Plan

**Goal:** Open Moneyball from the owner's phone over Tailscale, and from nowhere else.

**Architecture:** Tailscale Serve proxies `https://<mac>.<tailnet>.ts.net` to 127.0.0.1. A new `web/AccessGuard` runs before every request, static files included, and lets in either a direct request to localhost or a proxied one with the configured address and login.

**Tech Stack:** Java 17, Javalin 7, JUnit 5, Tailscale Serve, vanilla ES modules.

**Spec:** bounded change, no spec. Intent: `docs/superpowers/changes/2026-12-phone-access/intent.md`.

## Global Constraints

- The server binds to 127.0.0.1. No migration. No third-party scripts or fonts.
- Phone access is off until both `TAILSCALE_HOST` and `TAILSCALE_LOGIN` are set.
- No test or browser check writes to the real database.

## Risks (worst first)

1. **R1 A proxied request passes as a local one.** Another tailnet user could send `Host: localhost`. Any proxy header therefore makes a request remote. Task 1 gets the most tests.
2. **R2 The guard misses static files or the page itself.** Tested through a running Javalin.
3. **R3 The guard blocks the Mac.** Localhost, 127.0.0.1, the bank callback and requests without an `Origin` are tested.
4. **R4 Another website posts to the app through the owner's browser.** A write with a foreign `Origin` is refused.
5. Ruled out: binding to the Tailscale interface, since any program or user on the tailnet could then forge the identity headers; and a separate password, which adds a secret without adding protection.

### Task 1: Let in only the owner (D1-D3)

**Files:** create `web/AccessGuard.java`, `web/Forbidden.java`, `AccessGuardTest.java`; modify `App`, `Config`, `ErrorHandlers`, READMEs.

- [x] Write the tests; see them fail.
- [x] Implement; see them pass.

### Task 2: Home screen and phone layout (D4)

**Files:** `index.html`, `manifest.json`, `icons/`, `css/app.css`, `js/holdings.js`.

- [x] Add the manifest, icons and safe-area padding.
- [x] Drive both screens at 375 px in dark and light; fix what is awkward by touch.

### Task 3: Documentation (D5)

**Files:** `docs/SECURITY.md`, `docs/ARCHITECTURE.md`, `docs/API.md`, `docs/DESIGN.md`, `README.md`, `CLAUDE.md`.

- [x] Describe the setup, the rules and the limits.

### Task 4: Turn on Serve

Ask the owner first. Then check from the phone.

- [ ] Same total on the phone as on the Mac.
