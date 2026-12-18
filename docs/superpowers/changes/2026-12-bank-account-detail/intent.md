# Intent: Bank accounts you can tell apart

Author: repository owner. Date: 2026-12-18. Status: approved.

## Problem
The holdings page shows the linked DNB accounts as one card, "DNB (bank)", with its total.
Clicking that card does nothing. The Cash table lists the three accounts, but every row
is called by the holder's name, so you cannot tell which account holds which money.

## Proposed outcome
Clicking "DNB (bank)" shows its accounts: what each account is (for example Brukskonto,
Sparekonto), the end of its account number, its balance and the date of that balance.
The same names appear in the Cash table. Clicking the card again goes back to everything.

## Affected users and systems
You. The holdings page (holdings.js), the bank sync (BankSyncService, EnableBankingClient),
and the stored account names in the database.

## Constraints
No new data from the bank beyond what the account list already returns.
The totals used by the housing calculator do not change.
No transactions.

## Out of scope
Transactions, monthly in and out, other banks' special cases, editing account names by hand.

## How we will know it worked
After the next bank sync, the three DNB accounts have different, recognisable names,
and clicking the DNB card shows them with balances that add up to the card total.

## Open questions
- Does DNB fill the `product` field? If it does not, the fallback is
  "Account ···1234" (the last four digits). Only a real sync can tell.
- Should already-stored accounts be renamed on the next sync? Assumed yes.
