# Reviewed Excel client imports

The active implementation contract is documented in [client workspace update](client-workflow-update.md#excel-import). It supersedes the SACCOS-only CSV import plan. All five client categories use the same owner-scoped review/commit flow and their own field contract. Ordinary CSV report exports remain available and retain spreadsheet-formula text escaping.

The application never treats uploaded amounts as GL receipts or expenses. Preview and commit use exact validated snapshot values. Source request keys, private tokens, required claims, scanner integration, bounded upload/parser work, reference locks, expiry, append-only provenance, transaction rollback and concurrent idempotency remain required. Template/upload use `.xlsx`; CSV upload/template routes are retired.
