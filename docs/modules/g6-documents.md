# G6 documents (batch 2): run sheet, fleet expiry, claims, insurance, agreement, claim pack

All endpoints are under `/api/v2/cargosetu`. PDFs take `?lang=EN|HI|BILINGUAL` and `templateId`, and come in the classic, modern and minimal styles (`DocumentTemplateInstaller`). New links in `tbl_document_link` use `DocType` RUN_SHEET, DAMAGE_CLAIM, TRANSIT_INSURANCE, SERVICE_AGREEMENT.

## Delivery run sheet (transporters)
Many LRs on one vehicle for local delivery. Tables `tbl_run_sheet`, `tbl_run_sheet_stop`. Numbers from `RUN_SHEET` (`-DRS-`). Uses `LR_VIEW` / `LR_UPDATE`.
- `GET /run-sheet?status=&q=&from=&to=&page=&size=`, `GET /run-sheet/candidate-lrs?q=` (BOOKED / IN_TRANSIT LRs not on an open sheet).
- `POST /run-sheet` { runDate, vehicleId or vehicleNo, driverId or driverName/driverPhone, startKm, area, remarks, lrUuids[] } (max 80 stops). Cash to collect per stop = freight total minus advance for TO_PAY LRs.
- `PUT /run-sheet/{uuid}/stops` [{stopId, result, collected, receivedBy, note}]. Results from `RUN_SHEET_RESULT`; meta `needsNote` makes the note required.
- `POST /run-sheet/{uuid}/close` {endKm, markLrsDelivered (default true)}: every stop must be reported, end km not below start km. Results with meta `delivered` record the LR POD (meta `podCondition`).
- `POST /run-sheet/{uuid}/cancel`, `GET /run-sheet/{uuid}/pdf`.

## Fleet document expiry sheet (transporters)
`tbl_fleet_document` holds RC, insurance, permit, fitness, PUC, etc. per vehicle (type from `FLEET_DOC_TYPE`). Permissions `FLEET_DOC_VIEW` / `FLEET_DOC_MANAGE`.
- `GET /fleet-document?vehicleId=`, `GET/PUT/DELETE /fleet-document/{uuid}`, `GET /fleet-document/{uuid}/file`.
- `POST /fleet-document` multipart `document` (JSON: vehicleId, docType, docNo, issuer, issuedOn, validFrom, validTill, note) + optional `file` (image/PDF up to 8 MB, S3 TRIP_DOCUMENTS).
- `GET /fleet-document/expiry?days=&vehicleId=` and `/expiry/pdf`: latest record per vehicle and type. Falls back to the vehicle's own insurance/PUC dates (meta `vehicleField`), shows required types as MISSING (meta `required`), adds driver licences (type with meta `driver`). State from `FLEET_DOC_STATE`: EXPIRED, DUE_SOON (meta `warnDays`, default 30), VALID, NO_EXPIRY, MISSING; sorted worst first, then by days left.

## Damage claim and settlement letter (both)
`tbl_damage_claim`, `tbl_damage_claim_item`. Numbers from `DAMAGE_CLAIM` (`-CL-`). Status `CLAIM_STATUS`: FILED, SETTLED, REJECTED, CANCELLED. Permissions `CLAIM_VIEW/CREATE/SETTLE`.
- `GET /damage-claim/draft?lrUuid=` (consignee + damaged items from the active delivery receipt) or `?shiftingId=` (customer + active transit insurance).
- `POST /damage-claim`, `PUT /damage-claim/{uuid}` (FILED only), `GET /damage-claim?status=&lrUuid=&shiftingId=&q=`.
- `POST /damage-claim/{uuid}/settle` {approvedAmounts{itemId: amount}, settledAmount, paymentMode, referenceNo, settledOn, note, createVoucher}. With `createVoucher` a CLAIM_SETTLEMENT voucher is made and linked.
- `POST /{uuid}/reject` {note required}, `/{uuid}/cancel`, `GET /{uuid}/pdf` (claim form), `GET /{uuid}/settlement-letter/pdf` (SETTLED or REJECTED only).

## Transit insurance certificate (movers)
`tbl_transit_insurance`, numbers from `TRANSIT_INSURANCE` (`-TI-`). Uses `SHIFT_INVENTORY_*`.
- `GET /shifting/{id}/transit-insurance`, `/draft` (value from the active goods declaration, else quotation declared value, else packing list; insurer and policy from the last certificate).
- Cover from `TRANSIT_COVER_TYPE`; meta `rate` (% of value), `minPremium`, `gst`. Premium = max(value x rate / 100, minPremium) + GST.
- `POST /shifting/{id}/transit-insurance` (insurer, policy no, valid till and declared value required), `GET /transit-insurance/{uuid}`, `/cancel`, `/pdf`.

## Service agreement with e-signature (both)
`tbl_service_agreement`, numbers from `SERVICE_AGREEMENT` (`-SA-`). Uses `CUSTOMER_VIEW` / `CUSTOMER_UPDATE|CREATE`.
- `GET /service-agreement/draft?quotationUuid=` or `?shiftingId=`: scope from quotation lines, total, advance, clauses from `AGREEMENT_CLAUSE` (label = heading, description = text).
- `POST /service-agreement`, `GET /service-agreement?status=&shiftingId=&quotationUuid=&q=`, `GET /{uuid}`.
- `POST /{uuid}/send-link` {days 1-30, default 7} returns `signUrl` = `PUBLIC_BASE_URL/public/agreement/{token}`.
- `POST /{uuid}/sign` multipart `signerName` + `signature` (PNG) for signing in person on the phone.
- Public page `GET /public/agreement/{token}` (`?lang=hi`), `/data`, `POST /sign` {agree, name, signature (PNG data URL)}; rate limited; records IP and browser.
- On signing a SHA-256 fingerprint of the content is stored and printed on the PDF with the signing audit. `GET /{uuid}/signature`, `/cancel`, `/pdf`.

## Bill-for-claim pack (movers)
One PDF for the customer's employer: signed agreement, accepted quotation, packing list, goods declaration, LRs, transit insurance, invoices and received payment receipts, after a cover page with a contents list (start page of each part) and billed / paid / balance.
- `GET /shifting/{id}/claim-pack` lists what is available; `GET /shifting/{id}/claim-pack/pdf?types=&lang=` (types from `CLAIM_PACK_PART`; empty = all). Needs `SHIFT_INVENTORY_READ` and `INVOICE_VIEW`. Parts are merged with PDFBox.

## Option lists (Hindi in tblm_option_list_i18n)
DOCUMENT_TYPE RUN_SHEET / DAMAGE_CLAIM / TRANSIT_INSURANCE / SERVICE_AGREEMENT, RUN_SHEET_RESULT, FLEET_DOC_TYPE, FLEET_DOC_STATE, CLAIM_STATUS, TRANSIT_COVER_TYPE, AGREEMENT_STATUS, AGREEMENT_CLAUSE, CLAIM_PACK_PART, VOUCHER_TYPE CLAIM_SETTLEMENT, DOC_STATUS_STAMP SETTLED.

Changelog: `Changelog/g6-documents.changelog.xml`. Templates: `templates/documents/{run-sheet, fleet-expiry, damage-claim, claim-settlement, transit-insurance, service-agreement, claim-pack-cover}.html`, `templates/public/agreement.html`. Tests: `G6DocumentsTest`.
