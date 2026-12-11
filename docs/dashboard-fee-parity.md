# Historical dashboard and focused fee report verification

Overview has replaced the year-filtered dashboard. It shows actionable work in the current open posting period. Financial figures and historical register filters remain in their owning workspaces. The material below records the retired layout and its historical verification.

The accountant and director dashboards share the nine selected PHP business
measures, using the FCMS Cloudscape-style shell and widget/table components.
Staff dashboards and administrator routing remain separate. No fee data is
imported, posted or changed by viewing this dashboard or its reports.

## Source and population contract

The checksum-verified `reference/fcms-php-reference.zip` is the source authority:
root `admin.php`, `report.php`, `mobile.php`, `systeminstallfee.php`,
`trainingfee.php`, `reinstall.php`, `hostingfee.php`, `paid_cloud_backup.php` and
their print/CSV renderers. PHP layouts and unsafe SQL/authentication handling are
not copied into the Spring UI.

The selected fiscal year defaults to the latest configured label. Dashboard
counts include retained SACCOS and microfinance clients for that year. Paid and
Unpaid use the stored payment status, independently of operational status;
Pending is included in the total without being folded into either subtotal.
Cloud-backup clients means the same retained SACCOS population: cloud fee > 0 is
Paid and cloud fee <= 0 is Unpaid, independently of annual payment status.

Annual dashboard amounts are sums of quoted annual fees and received annual
money. Its Unpaid amount is annual fee minus received amount minus withholding
tax; overpayments remain signed. Training, installation, mobile, reinstallation
and hosting cards sum their corresponding SACCOS fields. The card order is
SACCOS, cloud-backup clients, microfinance, annual amount, training, installation,
mobile, reinstallation and hosting. Every drill retains the fiscal-year ID.

The annual report deliberately retains the PHP `ACTIVE` operational restriction,
while the dashboard includes all retained clients. A labeled Active scope is
shown in the report. This difference was explicitly selected during planning;
those two totals need not match. Single-fee pages include inactive clients
and zero-fee rows. Unlike PHP's inconsistent shared exporter, each new PDF/CSV
uses exactly its report page's selected population.

Revenue and gross-profit columns preserve the PHP financial formulas. Received
annual money plus installation, training, Android, reinstallation, hosting, SMS
and cloud fees forms revenue. Programmer cost, commission, cloud cost and Android
cost reduce gross profit. The annual SACCOS report displays the ESS fee and its
total separately in the preview, PDF and CSV. Quoted annual fees, tax and ESS are
excluded from that revenue formula. This does not change the separate GL or consolidated financial
reporting rules.

## Routes and controls

`GET /clients/saccos/fees` selects a report and redirects to
`/clients/saccos/fees/{type}`. Types are `annual`, `training`, `installation`,
`mobile`, `reinstallation`, `hosting` and `cloud-backup`. Each canonical route
has `/print.pdf` and `/export.csv` variants. CSV is the actual format generated
by the legacy Download Excel action; no XLSX dependency is added.

Pages require `client.read`; exports independently require both `client.read`
and `client.export`. Annual All/Paid/Unpaid filtering uses annual payment status;
the cloud report's similarly named filter uses the independent cloud-fee rule.
Single-fee reports have no payment-status filter. Search is by client name.
Native GET filters, shared selection/Actions, details links, refresh, preferences,
server sorting and pagination remain usable without a new routing framework.

Page sizes are 10/25/50/100, defaulting to 25. Default order is name ascending
with an ID tie-breaker; every displayed financial column has an allowlisted SQL
sort. Totals use the complete selected population rather than the visible page.
Exports ignore page offsets, cap at 1,000 records and reject broader requests
instead of returning a partial financial report. Text CSV cells use the shared
formula-safe quoting; numeric cells retain exact decimals.

Retired `/clients/*/revenues`, cloud-ledger billing, expense/income workflows and
legacy report URLs stay retired. The new sidebar entry is Client fee reports.
Additional dashboard work/GL/ledger widgets and the category selector are removed;
their underlying workspaces, financial services and history remain active.

## Architecture and operations

Controllers delegate to client-owned application services. Report rows are scalar
DTO projections with joined fiscal-year/payment labels; JSPs do not query or
calculate financial rules. Three fixed SQL statements prepare a page or export:
bounded year choices, bounded rows and one whole-selection aggregate. Read-only
repeatable-read transactions keep rows/totals coherent, then finish before PDF
generation. Sort expressions come only from internal report definitions; search,
year and payment predicates use bound parameters.

The fee report PDF is a preview export for SACCOS, AMCOS, Union, Microfinance and
Other Clients. PDF and CSV include the same client details and applicable amounts
in preview order. This is a deliberate column correction to the original PDF
formats. The PDF uses the existing landscape A4 stationery, with sequential
column sections for wide annual reports. Continuations repeat row numbers and
client names, retain the selected year and filters, and number pages across the
whole document. Each money column includes its whole-selection total. The
existing client-register stationery and its shared rendering admission bound
are retained. No new schema, permissions, index, cache,
executor, external service or financial mutation is introduced. Rollback replaces
the application artifact and retains all financial records. A clean WAR build is
required to remove obsolete dashboard classes from a previous build directory.

Capacity remains unproven; no load benchmark is implied by functional checks.

## Verification

On 20 November 2026, the fee export column checks passed for 29 supported
report and client-type combinations in English and Kiswahili. Chromium downloaded
58 PDFs and 58 CSVs through the preview links. CSV headers matched the visible
table in order. All 72 downloaded PDF pages passed the column, paper-size,
text-boundary and page-number checks. Rendered annual, cloud and longer
continuation samples were inspected. The focused Java and PostgreSQL runs
passed 75 tests and the UI suite passed 102 checks.

Verified on 18 November 2026 against synthetic PostgreSQL fixtures in the isolated
`fcms_codex_verify_fee_dashboard_20261118` database. Tests cover the nine widget
values, independent payment states, active/year scope, zero-fee rows,
sorting, paging, whole-selection totals, exact export limits, authorization and
English/Kiswahili native HTTP rendering. Existing staff and cloud-ledger workflow
regressions remain included.

`mvn clean package` with the focused dashboard, client-fee, cloud-backup, staff,
role-routing, architecture and PDF test selections passed: 57 tests, no failures,
errors or skips. `npm run test:ui` passed all 92 tests.
`python scripts/verify-agent-references.py` and `git diff --check` passed.
The final formatting pass was followed by `mvn package -DskipTests` to compile
and package the delivered source again.

Browser checks covered the dashboard and all seven reports in both languages at
320, 375, 768, 1024, 1440 and 2560 pixels: 96 page/viewport combinations with no
page overflow or clipped controls. The dashboard uses one, two or three columns
at those widths. Checks also exercised dashboard drills, report selection with
retained year/search, native sorting, keyboard row actions, bounded preferences,
Cancel, browser Back/Forward and director navigation. Report-type filters use
the existing workspace navigation owner because changing type changes the table
columns and resource identity.

The real PDF renderers were compared with isolated, presentation-only PHP code
using identical synthetic records and timestamps: all 42 focused cases (seven
reports, two languages, empty/two-row/120-row populations), covering 126 pages,
have identical rendered pixels, text, font sizes and character positions. Eight
existing SACCOS revenue/single-fee/payment export fixtures also match exactly.
The comparison verifies every continuation page. It found and corrected repeated
continuation headings, bottom margins, large-number grouping and a .01-point
caption rounding difference. Exact financial decimals, localized labels, the
selected scope and lossless long-cell handling are retained FCMS adaptations.
No legacy PHP entrypoint or operational database was executed.

The temporary preview was stopped. The running user application was not restarted
and no artifact was deployed. No schema or dependency change is required.
WAR inspection confirmed the new report views/services are included and obsolete
dashboard/reconciliation artifacts are absent. Shared static/webapp asset copies
match. See [cloud-backup parity](cloud-backup-parity.md) for deposit/withdrawal
rules and the retained financial-history dependencies of reconciliation removal.
