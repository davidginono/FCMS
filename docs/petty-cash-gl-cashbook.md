# GL-backed petty cash

`/finance/petty-cash` is a read-only projection of one accounting-owned GL account. It requires both `finance.read` and `accounting.read`; recording expenses additionally uses the existing Accounting Office access and `accounting.write`. The page never adds operational ledger balances to GL balances, creates a second financial entry, or posts historical movements automatically.

## Account identity and rollout

Set `FCMS_PETTY_CASH_ACCOUNT_CODE` to the immutable six-digit code of the existing petty cash GL posting account. The owner selected **Petty cash**: when no explicit code is supplied, only a unique depth-four, debit-normal, cash-marked account with that exact name (case insensitive) is eligible. A group, multiple matching leaves or a non-cash account is unavailable; the application never aggregates the parent or guesses from other money accounts. Pin the code before renaming the account. An inactive designated account remains readable but cannot capture new expenses.

No schema migration, balance rewrite, role grant or automatic account creation is required. Approved books/opening evidence remain prerequisites. Before rollout, reconcile retained `LEDGER_PETTY` sources with their existing posted journal links and approved opening coverage. Unposted historical sources produce a visible count; complete their established source preparation/review rather than recapturing them as new payments. Missing configuration/opening evidence is shown as unavailable, never a fabricated zero. No operational records, released migrations or audit history are deleted.

## Balances and views

Opening includes posted movements before the selected start date and the approved opening journal effective on that date. Closing is the posted balance through the selected end date. Current is through the application's current date. Defaults are the current calendar year (or later books opening) through today. All three values ignore text search, table paging and Expenses/All movements selection.

All movements includes every posted non-opening GL line for the designated account, including funding, payments, journals and independently posted reversals. Running balances include earlier and filtered-out movements and the opening journal, ordered by effective date, journal identity and line number before filtering, sorting or paging. Opening journal lines are represented in the opening balance rather than counted a second time as period movements.

Expenses includes cash credits whose corresponding debit accounts are expenses, and the exact linked reversal debits as negative spending. Voucher transaction ordinals bind counterparts to the correct transaction; a bank-funded transaction in the same voucher is not attributed to petty cash. For split funding, only the actual petty cash GL credit is shown. Historical compound rows mixing expense and non-expense debits remain in All movements: the cashbook does not invent an allocation. For journals without transaction evidence, classification conservatively checks the complete opposing side. Account names/narration are escaped. Queries return bounded server pages, whitelist sorting and use a repeatable-read snapshot; they do not load complete financial history into Java.

## Capture, posting and correction

Record expense opens `/accounting/vouchers/payments/new?pettyCashExpense=true`. It uses the same voucher form, request key, preview, server-generated voucher number, immutable capture, submit/draft command and independent review as Payments. Manual expense debits and the designated petty cash credit are prefiltered and checked server-side. Added transaction rows preselect the same credit account. The contextual form excludes staff advances and other non-expense debits. Ordinary payment entry also rejects non-expense debits in a transaction credited to the designated petty cash account; transfers remain GL journal movements.

Creating or submitting a payment does not change the cashbook until independent posting. Successful creation returns to the canonical Payments register with the existing destination-bound, persistent dismissible Flashbar. Invalid controls retain submitted values and errors beside the affected fields; uncertain submissions are not automatically replayed. Exact retries return the original voucher; changing contextual mode changes the payload fingerprint without changing historical generic fingerprints.

Every GL posting through `JournalService` that touches the designated account locks that account row and checks the resulting posted balance before committing. A separate statement after obtaining the lock sees earlier committed concurrent payments. Insufficient funds leave the journal unposted; there is no in-memory balance cache or asynchronous financial handoff. Corrections use the established independent, exact linked GL reversal.

## Historical compatibility and reports

The old deposit/withdrawal create URL and root POST return HTTP 410. Historical operational entry details, individual evidence PDFs and independent operational source reversals remain because historical source preparation/reversal must still reference immutable financial evidence. Shared `LedgerKind.PETTY`, ledger queries and original stationery remain for those historical evidence readers and source adapters, not for new screen capture. Cloud/SMS flows retain their own shared ledger implementation.

The page's Account ledger PDF uses the existing approved GL ledger renderer and selected dates, including all movements rather than the Expenses/search subset. The previous register `/finance/petty-cash/print.pdf` URL redirects to that GL export, retaining supplied dates. Individual historical `/{id}/print.pdf` URLs remain original evidence. Export authorization and bounds are unchanged; no replacement financial stationery is introduced.

Rollback requires a compatible reader of existing GL vouchers. Reopening the old operational capture UI would create competing financial sources and is not a valid data rollback. Capacity and production throughput are not established by functional checks.

## Verification — 19 November 2026

`mvn -DargLine=-Xmx384m -Dtest=PettyCashPostgresTests,RegisterAndLedgerTests,LedgerFacsimileTests package` passed: 14 tests, no failures/errors/skips, and a packaged WAR. PostgreSQL checks ran in a separate randomly named `petty_cash_*` schema in the local verification database. They cover the Petty cash name/code selection and ambiguity rejection; opening/closing/current agreement with the GL ledger; split funding and unrelated voucher rows; posted reversals; drafts/submissions excluded from balances; historical coverage warnings; retired operational capture; field validation and retained values; native CSRF/authorization; exact retries; one-time destination notices and forged-outcome-query rejection; and two concurrent payments with insufficient funds for both.

Real headless Chromium passed enhanced view switching, server sorting, unchanged visible balances after search, new transaction credit preselection, shared payment preview/submission and destination notification dismissal. The native form also retained the preselected account with JavaScript disabled. Thirty-six layout cases covered both views and the shared expense form in English/Kiswahili at 320, 375, 768, 1024, 1440 and 2560 pixels, without page overflow or browser errors. Desktop/mobile captures were inspected. The browser harness waits for the shared workspace initialization/loading lifecycle before asserting rendered balances.

The reference-package verifier, JavaScript syntax check and Git whitespace check passed. WAR bytes match the new JSPs, shared form/rows, both accounting-entry script roots and English labels. No financial stationery layout was changed or separately claimed as a new pixel/font facsimile.

A broader BusinessWorkspace regression attempt was stopped after its resource resolver walked the large ignored local artifact tree; it is not reported as a passing full suite. The focused suites above completed. Evidence is retained under ignored `.verification/petty-cash-20261119/`, `.verification/petty-package-final.log` and earlier focused/cloud regression logs. The browser preview used only synthetic data on port 8098. The existing application preview, real accounts, role grants and financial balances were not changed or deployed by this task.
