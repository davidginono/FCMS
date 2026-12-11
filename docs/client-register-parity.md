# Client register parity

The [profile and voucher cutover](software-services-vouchers.md) supersedes the historical register and create/edit descriptions below. The five current registers export the seven profile columns in PDF and Excel using the active search, filters and sort. Print opens the browser’s built-in preview from the current register. Print and both downloads require client export permission and accept up to 5,000 matching records per request. The historical fee report workspace and its exports were retired on 24 November 2026.

The Region filter applies to the register and all three output formats. V54 links matching profiles by normalized name and region, joining date, and identical contract and contact details. The matching row with the highest ID represents each group for the selected filters. Original client numbers and annual financial records remain available through their original IDs and year filters. Records with uncertain identity, including client-number-only imports, remain separate.

Authority: the current canonical root files in `reference/fcms-php-reference.zip`, verified against its SHA-256 file. During the 17 November 2026 implementation these matched the local PHP FCMS source for the compared register/create/update helpers. The local MySQL server was unavailable; no PHP entrypoint or operational MySQL mutation was executed. The older schema-only dump does not contain all later category tables: current SQL statements, shared handlers and the lifecycle SQL migrations supply the remaining schema contract.

| Register | PostgreSQL table | Category fields and actions |
| --- | --- | --- |
| SACCOS | `saccos` | Annual/paid amounts, withholding tax, commission, programmer/install/training/Android/Android cost/reinstall/SMS/hosting/cloud backup fees and costs; invoice Yes/No. Fiscal year at create. Date paid and ESS at edit. Separate contract upload. |
| AMCOS | `amcos` | Annual/paid amounts, programmer/install/training/Android/reinstall/SMS/hosting fees. No tax or commission. Fiscal year at create; immutable on edit. Separate contract upload. |
| Union | `unions` | AMCOS fields plus withholding tax and commission. Fiscal year at create; immutable on edit. Separate contract upload. |
| Microfinance | `microfinance_clients` | Annual/paid amounts, install/training/Android/reinstall fees. Programmer cost at edit. Fiscal year editable. No SMS or hosting. Separate contract upload. |
| Other Clients | `other_clients` | Annual/paid amounts, programmer/install/training/Android/reinstall fees. Optional contract at create, dedicated contract replacement afterward. All-dates register, no fiscal-year input; independent Active/Inactive status. |

All five use payment status (Paid/Unpaid/Pending). All five also use independent Active/Inactive operational status. Contracts are private inspected PDFs, downloaded only with client access. Reviewed Excel imports are available for every category; approved PDF stationery remains available; the Other Clients PDF retains its original year column, which is blank for unassigned records, while its CSV and workspace use the all-dates schema. Monetary values use exact PostgreSQL numeric/Java BigDecimal instead of the legacy varchar money fields and invalid zero dates are not reproduced.

The full registers use bounded server paging, an allowlisted sort for each displayed column, shared selection-dependent Actions and existing table preferences. Creation uses the shared resource flow: native validation, field errors, preserved live input, PRG to the canonical register and a persistent destination Flashbar. Edits preserve immutable fiscal years server-side. A contract update is a separate version-checked command and cannot overwrite client fees.

Active/Inactive is edited in the normal version-checked client form. V44 retires Archive/Restore and its visibility flag. Formerly archived records become Inactive in the normal registers, with IDs, money, contracts and audit history retained. Client actions, permanent deletion and legacy delete redirects have been removed. The surviving private contract workflow has its own controller/service. Authorization remains claim based. See [the current workflow and retention map](client-workflow-update.md).

V36 converts SACCOS Dormant to Inactive and adds Active/Inactive constraints to AMCOS, Union and Microfinance. It deliberately retains historically entered AMCOS tax/commission and Other Client year assignments; these are not writable through the corrected forms. No rows or financial values are deleted by the migration. Rollback requires reverting the runtime together with the pre-upgrade database backup because older runtimes do not recognize Inactive.

Deliberate PHP corrections: the Other Clients edit/contract pages contain copied SACCOS/Microfinance bindings; Spring targets the actual Other Client handler/table. SACCOS/AMCOS/Union's `Entry Date` input-name typo is corrected. Unsafe SQL interpolation, unbounded lists, zero dates, GET mutations and unrestricted uploads are not reproduced.


## Verification on 17 November 2026

An isolated source snapshot was compiled and packaged with Maven. The combined relevant runs passed 82 distinct Java/PostgreSQL tests (none skipped) and `npm run test:ui` passed 84 checks. Coverage includes all five native create/edit/register flows, English/Kiswahili rendering, field/date validation, year-preserving success redirects, every declared server sort, private native multipart contract validation/downloads, stale uploads, permission/CSRF denial, competing lifecycle commands, declared-reference deletion guards, archives, CSV import and PDF export regressions. A dedicated V35-to-V36 test retained every row and monetary value while reconciling the intended statuses.

The local preview on port 8093 was backed up and upgraded to V36. Before/after hashes matched across all 50 existing tables after excluding the deliberately changed operational-status columns; both existing users were retained. The installed client payloads, all runtime classes and every library match the verified WAR; unrelated runtime presentation files were preserved. The deployed login and protected client route checks passed. Detailed artifacts are under the ignored `.verification/client-parity-20261117/` directory.

The browser connection timed out, so no visual/responsive browser verification is claimed. The local MySQL server was unavailable; PHP source and migration/schema references, rather than live MySQL rows, provided the legacy contract. No capacity or load-test claim is made.


### Table layout follow-up � 18 November 2026

Empty registers now size columns from readable header minimums, rather than relying on data cells. Headers wrap at word boundaries; amounts and dates remain intact. Horizontal overflow belongs to the row canvas, and the empty message stays visible within that canvas while scrolling. Currency context comes from the localized labels once. These changes were verified in Chromium with empty/populated data at all six required widths and with English/Kiswahili labels, including table preferences and selection-dependent Actions.


### Client workflow update — 19 November 2026

V42 retires the V41 finance capture/configuration/review workflow and restores ordinary editable client amounts without reposting any existing amount. Posted GL evidence and frozen historical snapshots remain; pending complete groups are cancelled with an audit reason. V43 extends reviewed imports to Excel for every category while retaining prior import provenance. SACCOS/Union annual amount remaining still includes WHT separately from cash paid. See [client workspace update](client-workflow-update.md) for the exact removal, preservation, layout, migration and rollback boundaries.
