# Intent: Use Moneyball on the phone

Author: repository owner. Date: 2026-12-18. Status: approved.

## Problem
Moneyball opens only in a browser on the Mac it runs on. You cannot check your holdings from
your phone.

## Proposed outcome
You open a private address on your phone, at home or away, and see the same Moneyball as on
the Mac. It sits on the home screen and opens like an app.

## Affected users and systems
You. The web server's request handling, the page shell and styles, the settings, the security
documentation, and Tailscale on the Mac and the phone.

## Constraints
The server keeps listening on 127.0.0.1 only. Nothing becomes public.
Using Moneyball on the Mac does not change, and needs no login.
Your financial data and keys stay on the Mac.

## Out of scope
A hosted version. A native iPhone or Android app. Linking a bank from the phone, because the
bank returns the browser to a localhost address. Use while the Mac is off or asleep.

## How we will know it worked
The phone shows the same total as the Mac over mobile data, and another Tailscale user or a
public address is refused.

## Open questions
- Will the Mac be awake when you want to look? Check after a week of use.
