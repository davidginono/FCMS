# Legacy FCMS import

The seeder reads literal INSERT rows from the authorized phpMyAdmin export. Flyway creates and validates the Spring PostgreSQL schema. It discards dump DDL and directives, strips account credentials, and avoids writing source rows or secrets to the repository.

## Rehearsal

1. Back up the existing PostgreSQL database with the matching major-version tools and capture the original schema owner, grants, and database identity. Back up the original private contract directory separately. Restore the database backup to an isolated database and verify its tables, counts, and Flyway version.
2. Apply all current Flyway migrations to a clean staging database named `fcms_seed_stage_YYYYMMDD` or `fcms_seed_stage_YYYYMMDD_suffix`. Supply PostgreSQL credentials through the usual local client configuration. Generate a fresh BCrypt password hash for the commissioned administrator and pass it through `FCMS_SEED_ADMIN_PASSWORD_HASH`. Do not put the password or hash on a command line.
3. Run `python scripts/seed-legacy-fcms.py <source.sql>` to preview. Review counts, reconciliation totals, and rejected keys before running the same command with `--apply --database <stage> --psql <postgresql-bin/psql>`. The default operator is `admin@fcms.local`, with an override through `--admin-email`. `--apply` accepts only the named staging database on loopback. An identical import is recognized by the SHA-256 of the source.
4. Compare the preview against target counts and financial totals, and confirm no live ledger, voucher or stock postings were created. Verify administrator sign-in, the client editor and exports, and authorized access to the operational Bulk SMS register before staging a cutover image.

## Data treatment

- Client IDs remain stable. Nameless SACCOS records display their client number. Missing or invalid joining dates remain unknown until verified. Other client categories and new profiles still require a joining date. An imported SACCOS date, once set, cannot be cleared through profile editing.
- Legacy fee values and file references are retained in the corresponding import evidence. Files cannot be recovered from the SQL export. Only a validated private PDF upload grants an attachment link. Original report dates remain in evidence when a reversed legacy range is ordered to meet the current staff-report constraint.
- Imported users start inactive. Legacy roles, status IDs, passwords, recovery tokens and OTPs cannot grant access. The operator configures roles and activates users through the current account workflow after establishing fresh credentials. Source actors and references are retained where known.
- The seeder excludes expenses, income, petty cash and cloud backup. It records only the source keys and excluded disposition, with no financial payload. Re-enter transactions through reviewed vouchers.
- Imported Bulk SMS amounts and stock snapshots remain archived as evidence. They do not change live balances. Accountant office → Transactions → Bulk SMS opens the operational register for accounting users with `finance.read`. This permission also makes Petty Cash visible to users with `accounting.read`.

## Cutover

The seed command never targets `fcms` directly. During the authorized maintenance window, pause application writers and verify the expected database name, port and cluster. Restore the rehearsed PostgreSQL-produced staging schema and its data in one transaction. Start the application against the cutover database and reopen access after smoke checks. If verification fails before writes resume, restore the rehearsed backup. Keep database backups, private files and connection credentials outside Git.
