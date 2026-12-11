# Services and client subledgers

## Setup

1. In Chart of accounts, create the non-cash posting accounts for each receivable, income and expense. Create cash and bank posting accounts beneath Assets → Current assets → Cash and cash equivalents (111000).
2. In Clients → Services, choose Create service. Enter the English and Kiswahili names and eligible client types. Add one named field per posting account (up to 32). Move or remove rows before saving. The service and its primary activity are saved together. Existing services can be configured through Edit. Select the eligible client types. On each non-cash asset used in reports, check **Fee receivable**. Mark one or more confirmed fees as **Main fee**. Income and expense fields remain accounting fields. Switching accounts clears the two selections. Saving with no main fee is allowed.
3. Configure transactions under the service activity and obtain independent approval. A charge debits the receivable field and credits the income field. A receipt debits the 111000 subgroup selection and credits the receivable. A service payment debits an expense field and credits the 111000 selection. Configure approved cash-flow reporting for the non-cash counterpart before using it.

## Posting and review

Select a client type, client, service activity and approved transaction. Enter the amount once. Receipts and payments with a subgroup template require the actual cash or bank posting account per row. Review the preview and submit for independent posting. Drafts and submissions do not change balances.

A posted TZS 1,000,000 fee journal and a subsequent TZS 400,000 receipt leave TZS 600,000 outstanding. Repeated charges and partial receipts share a running balance per client, service and receivable across years. Existing client advances remain separate. A posted reversal contributes the opposite signed movement on its own date.

## Verification and reports

The service details page contains Overview, Service fields and Client subledgers. Search the posted client balances and open a client to review vouchers. Account reconciliation compares the entire GL control balance with all clients across services using that account.
### Service reports

Open Reports → Service reports and select a service in the register. A setup notice identifies missing client types, fee receivables or main fees. Set As of (defaults to today), optionally select type, region, payment status and client, then choose Generate report. Change parameters restores the filters.

The report uses current type membership and fee configuration. It includes every matching client, even without vouchers. For each confirmed receivable in registration order, it shows cumulative posted fees, receipts plus applied credits, and outstanding fees through the selected date. Posted reversals count on their own effective dates. Each control account is scoped to this service and client, including older revisions of the same account.

Paid requires a positive charge and full settlement for **every** main fee. A client with any main payment who fails that test is Partially paid, including when another main fee has never been billed. Otherwise the status is Unpaid. Secondary fees affect their own figures only.

Preview pages contain up to 50 clients. Totals cover the complete filtered result. Authorized users can drill into voucher history. Print, PDF and Excel include up to 5,000 clients, repeating client identity and status for each pair of fee groups on separate printed sections or workbook sheets.

V64 adds two classification flags defaulting to false and validates fee accounts. No existing account is automatically classified. Take a PostgreSQL backup before upgrading. Keep the new columns and historical evidence during a rollback. Restore a backup only in isolation to avoid overwriting later transactions.

V63 reuses the existing service and activity identities, archives prior billing records as immutable evidence and removes the separate agreement and entry workflows. Historical references remain available to the movement view. Take a verified backup before migration. After posting new vouchers, use forward corrections to preserve evidence. Never run a pre-migration binary against the upgraded schema.
