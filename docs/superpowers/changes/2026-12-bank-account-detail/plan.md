# Bank Account Detail Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan wave by wave. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give each linked bank account a name you can recognise, and make the bank card on the holdings page show that bank's accounts.

**Architecture:** The link step keeps the `product` field Enable Banking already returns for each account, in a new `bank_link_account.product` column. `BankSyncService.accountName` builds the label from product, else name, plus the last four digits of the account number; each sync already rewrites the stored name. On the holdings page a bank card stays selected when clicked, and the Cash table then shows only that bank's rows.

**Tech Stack:** Java 17, Javalin 7, PostgreSQL, JUnit 5, OkHttp MockWebServer-style stubs in `EnableBankingClientTest`, vanilla ES modules.

**Spec:** bounded change, no spec. Intent: `docs/superpowers/changes/2026-12-bank-account-detail/intent.md`.

## Global Constraints

- No new call to Enable Banking. Only fields of the `POST /sessions` account list are read.
- `cashNok`, `investmentsNok` and every total the housing calculator reads do not change.
- Shipped migrations are never edited. The new one is `V014__bank_account_product.sql` and is listed in `Db.MIGRATIONS`.
- Every folder README names each class it holds; `docs/API.md` lists every route (no route changes here).
- The middle dot in labels is `···` (three U+00B7), as the existing code uses.

## Risks (worst first)

1. **R1 Stored links break on read.** Adding a field to the `LinkedAccount` record changes its constructor; a missed call site fails to compile, and a `SELECT` missing the new column fails at runtime. Task 1 changes every call site and tests the repo read path through the sync test.
2. **R2 Holdings totals shift.** If the Cash filter is applied to the data and not only to the rendered rows, the summary could show the filtered sum. Task 2 filters only the rendered rows.
3. **R3 The label is worse than today for banks that put a real name in `name`.** Accepted: the digits are added, the name is kept.
4. Ruled out: calling `GET /accounts/{uid}/details` during sync to fetch the product for the existing link. It is a new bank call per account per sync and counts against PSD2 daily limits; relinking once is cheaper.

---

### Task 1: Keep the account product and build recognisable account labels

**Files:**
- Create: `demo/src/main/resources/db/migration/V014__bank_account_product.sql`
- Modify: `demo/src/main/java/stockapp/Db.java` (MIGRATIONS list)
- Modify: `demo/src/main/java/stockapp/enablebanking/EnableBankingClient.java` (`LinkedAccount` record, `createSession`)
- Modify: `demo/src/main/java/stockapp/repo/BankLinkRepo.java` (insert and `all()`)
- Modify: `demo/src/main/java/stockapp/service/BankSyncService.java` (`accountName(LinkedAccount)`)
- Modify: `demo/src/main/resources/db/migration/README.md`
- Test: `demo/src/test/java/stockapp/enablebanking/EnableBankingClientTest.java`, `demo/src/test/java/stockapp/service/BankSyncServiceTest.java`

**Depends on:** none

**Model:** session

**Interfaces:**
- Produces: `record LinkedAccount(String uid, String name, String identifier, String currency, String product)`; `static String BankSyncService.accountName(LinkedAccount)`.

**Brief:** The migration adds `product TEXT` (nullable) to `bank_link_account`. `createSession` reads `product` from each account object. `BankLinkRepo` writes and reads the column. `accountName` returns `base + " ···" + last4` where `base` is the trimmed product if set, else the trimmed name if set, else `"Account"`; when the identifier is missing or shorter than 4 characters it returns `base` alone, and when everything is missing it returns `"Bank account"` (existing behaviour kept).

Tests:
- Client: the `/sessions` stub gains `"product": "Brukskonto"` on the first account and none on the second; assert `product()` is `"Brukskonto"` and `null`.
- `accountName`: product + IBAN → `"Brukskonto ···7947"`; name only + IBAN → `"Ola Nordmann ···7947"`; product and name both set → product wins; no names + IBAN → `"Account ···7947"`; name, no identifier → the name alone; nothing → `"Bank account"`.

**Steps:**
- [ ] Update the two tests as above.
- [ ] Run `./mvnw -q test -Dtest='EnableBankingClientTest,BankSyncServiceTest'` and see them fail (compile error on `product()`).
- [ ] Add the migration and list it in `Db.MIGRATIONS`.
- [ ] Add `product` to `LinkedAccount`; fix every constructor call (`grep -rn 'new EnableBankingClient.LinkedAccount\|new LinkedAccount'`).
- [ ] Read `product` in `createSession`; write and read it in `BankLinkRepo`.
- [ ] Rewrite `accountName`.
- [ ] Run `./mvnw test`; all pass, `MigrationsTest` included.
- [ ] Add V014 to the migration README. Commit `feat(banks): name bank accounts by product and account number`.

### Task 2: Show a bank's accounts when its card is clicked

**Files:**
- Modify: `demo/src/main/resources/public/js/holdings.js`

**Depends on:** none

**Model:** session

**Brief:** Today `renderHoldingsView` clears `activeAccount` when the account has no investments (`holdings.js:71`), so a bank card cannot be selected. Keep the selection when the account owns cash rows too. When the active account is a bank account: render only its cash rows in `#h-cash-rows`, and hide the investments table section. Totals and summary cards still use the unfiltered data. Clicking the card again, or the clear button, restores both tables. The check is `node --check` plus a manual run against the live app: click "DNB (bank)", see 3 rows summing to the card value, click again, see everything.

**Steps:**
- [ ] Keep `activeAccount` when the account has holdings or cash rows.
- [ ] Filter rendered cash rows by `accountName === activeAccount` when a filter is active.
- [ ] Hide the investments section when the active account has no holdings.
- [ ] Run `node --check` on the file; run the app and check by hand.
- [ ] Commit `feat(holdings): show a bank's accounts when its card is clicked`.

## Waves

| Wave | Tasks | Why |
|---|---|---|
| 1 | 1, 2 | Task 1 owns Java, SQL and the migration README; Task 2 owns only `holdings.js`. |

After the last wave: the final review, the fix wave and the scoped re-review. No spec to reconcile.
