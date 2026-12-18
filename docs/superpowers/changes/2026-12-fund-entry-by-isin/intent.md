# Intent: Enter a fund once, by ISIN

Author: repository owner. Date: 2026-12-18. Status: approved.

## Problem
You own funds at DNB and Nordnet, but Moneyball holds none of them, so the total is too low.
The saved exports contain no funds, so they have to be typed in. The typed form forgets the
ISIN, can match the wrong share class, and gives old values today's date. A fund's latest
price move counts as "today" even when the price is two days old.

## Proposed outcome
You enter each fund once, by ISIN. Moneyball picks the right share class and shows how old
its price is. After that you only change the units when you buy or sell.

## Affected users and systems
You. The fund form and holdings table (holdings.js), the import and fund matching
(ImportService, InstrumentResolver, InstrumentRepo), the DNB holdings import, the valuation,
and the stored holdings in the database.

## Constraints
Existing share imports and their confirmed matches do not change.
Yahoo stays the price source.

## Out of scope
Importing Nordnet transactions, until a real file shows that it has fund rows.
Scraping DNB's fund pages. Paid price feeds.

## How we will know it worked
Each fund's value matches DNB or Nordnet for the same NAV date, and editing a fund keeps
its ISIN. Check this after the first entry and again a week later.

## Open questions
- Does DNB ever fill the fund sheets in DNBBeholdning.xlsx? They are empty in the saved file.
- Does Nordnet's transaction export exist on nordnet.no, and does it list funds?
