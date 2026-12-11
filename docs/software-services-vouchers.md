# Software services and client receivables

The five client registers use the same profile fields and permanent category-prefixed numbers. The number is derived from the existing record ID. Creating a profile can attach an inspected private contract PDF. Staff set the contract status independently of the attachment. Profile create, edit and new Excel imports write profile data. Existing financial columns and their recorded history are retained. The historical client fee pages and their exports are retired. Open spreadsheets staged with retired columns must be uploaded again using the current template.

The category register PDF and Excel export the same seven profile columns in the selected sort order and filter scope. Both include the full filtered result up to the 5,000-row export limit. The PDF uses the financial-statement renderer on landscape A4 paper. Print opens the browser’s built-in preview using the shared landscape print layout. Excel uses typed dates, numbers and text. Private contract files use their separate download route.

## Services and client subledgers

For new services, use [Services and client subledgers](configurable-client-services.md). The service editor links each field to a posting account. Charge the client by journal, then collect against the resulting balance by receipt. Approved cash and bank templates use the 111000 subgroup and the voucher selects the posting account. The following instructions cover standalone fee activities.

## Standalone activity configuration and posting

An accountant configures an Activity as General, Client required, Client fee and receivable, Client cost, Client credit or Bulk SMS stock. A fee activity selects a dedicated active non-cash asset posting account. Use an independently approved Journal template to charge it and a Receipt template to settle it. The charge template credits the configured earned or deferred income account. Configure the appropriate recognition policy before accepting real charges. Accommodate different cash and bank accounts with separate approved receipt or payment templates for the same activity.

After creating a regular client, **Set up service fees** opens a journal with the client selected. Choose the financial year and one or more activities, then enter the agreed amounts. The independent posting operation creates an open balance per client, activity and year. Prospective client documents do not enter this workflow. A receipt uses the same client, activity and financial year and credits the corresponding receivables account. Put excess cash on a separate Client Credit transaction on the same voucher. The credit remains unapplied.

Drafts and submissions do not change balances. Posting checks the full voucher, including receivable ownership, current balances and the posting sequence, and records immutable evidence. Each fee has one posted charge. A correction reverses the original, then posts a replacement. Reverse posted settlements first when correcting a paid charge. Fee postings for the same receivable must follow effective-date order. A voucher may include several activities with compatible cash-flow classifications.

## Cashbooks and reports

The Cloud Backup cashbook keeps its original history and exports. New movements use approved vouchers. Use a non-cash offset for deposit or withdrawal and a journal with INTERNAL cash flow for transfers between two money accounts.

Bulk SMS retains its stock register, filters, historical figures and snapshots. Purchase and sale actions open configured payment and receipt vouchers. Posting updates the same available-unit counter used by historical reversals. Stock-only changes have their own reviewable voucher command with zero GL lines. Review history, signed units, and retained stock snapshots are accessible through the register. Stock on hand is cumulative across dates, and the display of cash and units in and out follows the selected filters.

The standalone Software Services report and PDF routes are retired. Posted charges, settlements, costs and reversals remain in the voucher and general ledger workflows. The dashboard retains posted fee totals.

Voucher PDF and Print share the complete invoice renderer, including 210 × 249 mm paper, the customer and date boxes, four-column cyan item table, totals, closing panels and continuation stationery. Voucher identifiers, activity, ledger sides and amounts fill the invoice fields and item descriptions. The continuation notes carry recorded amounts in words, posting provenance, evidence and reversal links. The invoice-specific bank instructions and signature stamp apply only to sales documents.

## Local demo

Use a dedicated PostgreSQL database named `fcms_demo_*` on loopback and the `service-demo` Spring profile. Provide `FCMS_DEMO_MAKER` and `FCMS_DEMO_REVIEWER` identifying two different active local users. The maker needs accounting read/setup and the reviewer needs accounting read/review. The setup runs through the ordinary account, activity and template services. It configures the nine agreed demo activities, Client Credit, Bulk SMS and Cloud Backup cashbook templates. It does not post money, create balances or grant permissions. The demo profile is incompatible with using a production database. For voucher demonstrations, prepare the demo books and accounting period through their normal workflow.

## Cutover

Back up the target database and verify the forward schema and runtime together on an isolated copy. Deploy with the previous application stopped so its old forms cannot write after cutover. Reconcile opening stock and compare historical financial evidence and contracts before enabling capture. Configure and independently review the live activity templates before staff switch workflows. Treat any future conversion of old client fees to opening receivables as a separately reviewed reconciliation. For rollback, retain the forward schema and service evidence and keep retired entry routes closed.
