# Cloud backup business parity

The comparison uses the canonical root `fcms/cloud_backup.php`,
`cloud_deposit.php`, `cloud_withdraw.php`, `update_cloud.php`, `delete_cloud.php`
and `print_cloud.php` from the checksum-verified archive described in
[the PHP reference](../reference/README.md). PHP presentation is not a UI
authority: Spring retains the shared Microfinance JSP register, forms, controls,
notifications, paging and selected-record actions.

| Business behavior | PHP | Spring |
| --- | --- | --- |
| Deposit | Date and amount in | Deposit opens the receipt voucher form |
| Withdrawal | Date, description and amount out | Withdraw opens the payment voucher form |
| Negative cloud balance | Permitted | Permitted; the petty-cash overdraft rule does not apply |
| Register scope | All years by default, intersect year/from/to | Same, plus existing search and bounded server paging |
| Balance above register | Sum of selected amount in minus selected amount out | Same, across all selected records, independent of page size/page |
| PDF | Same date/year scope and selected balance | Existing PHP-authority stationery retained, same selected balance |
| Row balance | Accumulates newest-first selected rows from zero | Deliberate correction: chronological account balance by transaction date and ID, computed before filters; backdated entries participate without rewriting posting evidence |
| Capture metadata | Deposit lacks description; neither command requires category/reference/payment mode/client | The voucher form uses the configured activity and account mappings |
| Retry/concurrency | No command identity or account lock | The voucher workflow enforces request identity and atomic posting |
| Corrections | Destructive update/delete | Eligible historical ledger entries use linked reversals. Current vouchers follow the Accounting reversal workflow |
| Successful capture | Success in the submitted form | The voucher register displays a dismissible English or Kiswahili notice |

The business arithmetic reconciles; the workflows deliberately retain Spring's
financial controls and richer metadata. Comparing source does not establish that
the two databases contain the same records. No PHP data is imported or modified.

## Ledger reconciliation retirement

The shared reconciliation button, JSP, controller operation, service query/result
type and exclusive message keys are removed from cloud, petty-cash and SMS
ledgers. The existing retired-workspace handler returns no-store HTTP 410 for
their direct reconciliation paths and descendants. Normal finance authorization
and CSRF still apply; no permission rules are broadened.

Retained components have active uses: `ledger_accounts` counters and
`ledger_entries` serve financial posting, reversal, register/reporting and GL
source history; released migrations preserve that evidence; financial-statement
reconciliation belongs to the active GL report workflow. No destructive migration
or compatibility implementation of the removed workspace is required. Tests
compare immutable movements with counters directly instead of calling the removed
production service.

## Verification

`CloudBackupWorkflowPostgresTests` exercises signed historical movements, negative
selected balances, backdating, year/date intersections, paging, authorization,
English and Kiswahili voucher links, retired URLs and selected PDF totals against
PostgreSQL. Ledger export facsimile,
snapshot, posting and concurrent withdrawal regressions remain applicable.

Verified on 18 November 2026 using the isolated
`fcms_codex_verify_cloud_20261118` PostgreSQL database with synthetic fixtures:

- Maven test/package checks: 12 focused architecture/workflow/authorization/
  idempotency/reversal/concurrency tests passed; the earlier 15 ledger unit,
  export-facsimile and report-snapshot checks passed.
- `npm run test:ui`: 91 shared JavaScript tests passed.
- `python scripts/verify-agent-references.py`: passed.
- `git diff --check`: passed.
- `mvn clean package -DskipTests`: passed after the tests above. ZIP inspection
  confirms the delivered WAR excludes the deleted reconciliation JSP, result
  class and message keys. A clean build is necessary to remove stale files from
  a previously assembled WAR directory.

Native HTTP checks render both languages and verify signed commands, retained
invalid forms, CSRF, register redirects, one-time destination notices, forged
outcome-query rejection, selected PDF totals and reconciliation retirement.
Browser automation repeatedly timed out while navigating the local preview;
responsive widths, enhanced-control interaction, keyboard/focus and visual
notification dismissal remain unverified in a browser. The synthetic preview
was stopped; no running user application or operational data was changed.

V55 removes the direct-entry permission and its assignments. Historical finance
reads and reversals retain their existing guards. New voucher entries use
`accounting.write`, and independent posting uses `accounting.review`.
Register results
remain limited by server pagination; totals and date-ordered balances use SQL
aggregates without loading histories into the JVM. The chronological query's
ledger kind comes only from the internal `LedgerKind` enum; request filters
remain bound parameters. No new index, background work or external call is added.
