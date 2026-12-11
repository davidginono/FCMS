# Resource creation and feedback

FCMS adapts the [Cloudscape create flow](https://cloudscape.design/patterns/resource-management/create/) through its shared JSP shell and Microfinance UI skills. This contract applies to native forms and progressive workspace navigation.

## Destinations

| Resource or command | Successful destination | Notice |
| --- | --- | --- |
| User | `/admin/users` | User created. The link opens Edit. The Access matrix uses Microfinance’s live search, sorting and paging. All selections submit with the user form. |
| Edit user | `/admin/users`, or sign-in after saving a security change to the current account | Saved. The sign-in page confirms the save and prompts for fresh authentication when required. |
| SACCOS, AMCOS, union, microfinance or other client | The category register | Client created, with a fee journal link for eligible authorized users |
| Task | Tasks | Task created. Invalid input stays on the task form |
| Leave request | My leave requests for staff, Staff leave for directors | Draft created. Invalid dates stay on the leave form |
| Staff daily activity | My reports for staff, Staff reports for directors | Draft created. Invalid dates, groups or clients return to the activity form |
| Cloud Backup movement or Bulk SMS purchase/sale | Receipt, payment or journal voucher register | Draft created or submitted for independent review |
| SMS stock-only adjustment | SMS stock adjustment voucher register | Submitted for independent review |
| Petty cash Record expense (shared payment voucher) | Payments register | Draft created or submitted for independent review; same live voucher form on validation failure. Posting makes it visible in the GL-backed cashbook. |
| Proforma or invoice | Its sales register | Document created; this does not post money |
| Account | COA register with selected parent; Cancel returns to the same parent | Account created |
| Activity or transaction definition | Its configuration register, preserving activity filter | Definition created; create dialog closes |
| Financial period draft | `/accounting/config/periods` | Draft created with a link to its details. Invalid names or dates stay beside the submitted field. Repeated submissions reuse the original draft. |
| Receipt, payment, journal or source preparation | Voucher register, with voucher kind where applicable | Draft created; independent review still required |
| Account reporting proposal, including income tax classification | Owning account with its reporting history and a link to the new proposal | Proposal submitted for review. Invalid reporting sections stay on the proposal form beside the section field. |
| CSV upload | Batch preview | Preview ready; nothing imported yet |
| CSV commit | SACCOS register | Clients imported; batch remains available |
| System backup request | Backup register | Queued, not completed; immediate queue failure is an error |

The old accounting-book, accounting-period and equity-configuration URLs return HTTP 410. Financial period configuration uses `/accounting/config/periods`.

Cloud Backup and Bulk SMS direct entry URLs return HTTP 410. New cash movements use the existing voucher form and its inline recovery, retained draft inputs and destination notice. SMS stock-only movements return to the adjustment voucher register. See [Software services and client receivables](software-services-vouchers.md).

Profile/settings edits and other existing save actions use the same destination notice component. Authentication/password recovery keeps its dedicated security flow.

## Server contract

Controllers call `ResourceFeedback` only after the application service returns successfully. The service transaction, authorization, ownership, period locks, maker/checker rules and idempotency keys remain authoritative. Browser forms use Post/Redirect/Get. A Spring flash attribute owns the severity, localized message key and authorized resource link; an opaque `_notice` query value matches the flash to the intended GET and prevents another concurrent refresh from consuming it. `saved` or `created` parameters alone cannot claim success.

The shared header renders a persistent dismissible notice above breadcrumbs, titles and table controls. A draft, pending proposal, import preview or queued backup must use wording that reflects that state. No success-only modal or intermediate user details page is introduced.

## Validation and recovery

Bean validation renders next to its bound field. `FieldValidationException` carries specific domain field paths, including indexed rows and collections. `FormErrors` maps only known uniqueness constraints to controls; database messages and submitted sensitive values never become user-facing text. Hidden integrity-field and unbound failures appear immediately above form actions. A forbidden operation remains forbidden.

`form-ux.js` remains the single submission owner. Opted-in final create commands call `resource-creation.js`: verify the current actor and refresh CSRF, perform one POST, then pass the already-followed destination HTML to `WorkspaceNavigation.present`. There is no second GET to lose the flash and no POST retry. Row-add/remove commands retain their existing draft flow.

Recoverable failures match only the resource form, ignoring navigation, search and logout forms, and copy only error text and CSRF into the live form. Native input nodes, passwords, selected files, chosen permissions and request keys remain intact. Errors update `aria-invalid` and `aria-describedby`, reveal optional sections and focus the first affected control. Pristine fields stay quiet; browser constraints validate on blur and while correcting. Incomplete input does not disable Create. Only request-owned disabled controls are restored.

Session verification failure allows an explicit retry; changed actors cannot submit another actor's draft. A transport timeout or ambiguous result after POST starts retains the form, blocks resubmission and offers the collection for reconciliation. Private drafts never enter browser storage. Without JavaScript, server validation and PRG remain available; browsers clear password/file inputs on a full response, as expected for native navigation.

## Verification

Verify actual successful command → redirect → register → notice; notice ordering, dismissal and one-time server delivery; unrelated GET and forged query parameters; duplicate and invalid input; native CSRF/authorization; financial draft/approval and import-preview boundaries; retained password/upload nodes, indexed and optional errors; double clicks, expired/changed sessions and uncertain responses; English/Kiswahili and the responsive widths in `AGENTS.md`. Approved financial preview, print and export renderers are outside this change.

The new period workspace keeps edits in Draft and returns to details after a successful edit, open or close. An opening overlap or closing blocker appears above the action buttons and preserves the entered reason. See [accounting workspace retirement](accounting-workspace-retirement.md) for the original routes.

Client creation follows the [category contracts](client-register-parity.md). SACCOS, AMCOS, Union and Microfinance return to the register with the created record's fiscal-year filter and destination Flashbar. Other Clients returns to its all-dates register. Contract replacement is an independent version-checked command; Active/Inactive belongs to the normal client edit form. There is no permanent client deletion command.

## Repeatable sales and voucher rows

Prospect and invoice create/edit forms add and remove up to 50 indexed items in the live form. The original action buttons remain a native fallback. Each voucher transaction can select its own approved activity, with the voucher default available for shared choices. Add/Remove keeps other amounts, activity choices and entries live. The destination and failure contracts below apply to these forms.

## Microfinance voucher replacement

Receipts, payments and journals use `/accounting/vouchers/{receipts|payments|journals}/new`. Preview stays in the live form; successful draft/submission returns to that register with the shared Flashbar. The actor/request-bound number is reserved through a CSRF-protected POST and consumed only with the complete voucher. See [the full workflow and retention map](microfinance-voucher-workflows.md).

Each transaction now exposes live debit/credit totals, signed debit-minus-credit difference and localized balance status. These derived readouts update for manual splits and configured pairs without posting or changing financial bindings. Incomplete amounts remain incomplete; unbalanced submissions retain the existing indexed entry error and live values. Successful destinations, number reservations and server/database balance enforcement are unchanged.

The 18 November Microfinance update generates ACT/TXN codes server-side and removes event/component inputs from ordinary transaction creation. The canonical voucher forms accept pair/split rows under the same destination and field-error contract; each transaction balances independently and the total counts it once. Retired posting-mapping redirects and journal editor APIs no longer exist; only the identified history/read/review/source/reversal paths remain. See `microfinance-voucher-workflows.md`.
## Reviewed Excel client imports

| Active endpoint | Destination after success | Recoverable failure |
| --- | --- | --- |
| `POST /clients/{saccos,amcos,unions,microfinance,others}/import` | Owned import preview with nonce-bound informational Flashbar | Same live upload form with request key/file retained; file/row/header errors at the upload, unbound failures above actions |
| `POST /clients/{category}/import/{token}/commit` | Canonical category register, first reviewed row's year where applicable, with persistent destination Flashbar and retained batch link | Same owned preview with exact reviewed values and a local error; atomic rollback, no automatic retry |

Client finances capture, its payment review queue and Admin posting policy remain retired. V45 restores configuration-only account allocation proposals and independent Director review.

| Active endpoint | Destination after success | Recoverable failure |
| --- | --- | --- |
| `POST /accounting/config/transactions/client-finance` | Category-scoped allocation register with nonce-bound Flashbar and proposal link | Same form; reason/template/pending-field errors at controls, values and request key retained; service conflicts above actions |
| `POST /accounting/config/transactions/client-finance/{id}/actions/{approve,reject}` | Owning category allocation register with nonce-bound decision Flashbar | Same proposal with reason retained; missing reason at control, stale/replaced template errors above actions; no client or ledger mutation |

See [Client account allocations](client-account-configuration.md) and [the retention and rollout map](client-workflow-update.md).

### Equity configuration and voucher creation

| Command | Successful destination | Recoverable failure |
| --- | --- | --- |
| POST `/accounting/statements/layout/{groups|movements}/{index}` | `/accounting/statements/layout`, persistent destination-bound proposal Flashbar and revision link; unchanged edits get informational feedback | Same focused item form with revision/request key, names, account selections, position and reason; field errors for duplicates, account membership, retained-profit and limits; stale revisions/pending conflicts use an Alert |
| POST `/accounting/statements/movements/{id}` | `/accounting/statements/movements`, proposal Flashbar and revision link | Same classification form with selected movement, reason and keys; incompatible or stale selection error stays at Movement type |
| POST `/accounting/vouchers/{receipts|payments|journals}` with Equity | Existing canonical voucher register, draft/submitted wording and one-time destination Flashbar | Same voucher form, including Equity, movement/reason, exact entries, CSRF and request key; no automatic replay; unknown/stale choices remain visibly unavailable |

All three use the existing ResourceFeedback nonce contract and shared live-form recovery. Proposed layout/movement configuration does not become effective until independent review. Equity adds no modal and preserves the existing native/enhanced selector ownership.

### Client types, service fields and client subledgers

| Command | Successful destination | Recoverable failure |
| --- | --- | --- |
| POST `/catalog/{client-types,services}` | Corresponding catalog register, destination-bound Flashbar and link to the new definition | Definition form retains both names, the client-type prefix or the selected registered client types, and all ordered service account fields, fee confirmations and main fee selections. Services may be saved as Setup required before their reports are enabled. A duplicate name or prefix identifies the field. |
| POST `/catalog/client-types/{id}/fields` | Owning definition with its field collections | Field form retains scope, type, names, choices, requirement and revision. A stale definition must be refreshed. |
| POST `/clients/type-{n}` | Type's register with the created year when available, persistent Flashbar and profile link | Shared client profile form retains common fields, configured attributes and private contract control. |
| POST `/accounting/vouchers/{receipts,payments,journals}` with configured entries | Existing voucher register, draft or submitted outcome | The original voucher form retains the number, selected client, request key and indexed allocations. Independent posting determines when movements appear in reports. |

See [Configurable clients and service collections](configurable-client-services.md) for the configuration and reporting workflow.
