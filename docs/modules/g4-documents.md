# G4 documents (batch 1a): links, proforma, delivery receipt, voucher

All endpoints are under `/api/v2/cargosetu`. PDFs take `?lang=EN|HI|BILINGUAL` (and `templateId` where the document has templates).

## Document links
`tbl_document_link (company_id, parent_type, parent_id, child_type, child_id)` records which document was made from which.
Types (`com.cargosetu.links.DocType`): QUOTATION, PROFORMA, INVOICE, RECEIPT, LR, CHALLAN, DELIVERY_RECEIPT, VOUCHER.

- `DocumentLinkService.link(...)` is idempotent (unique key).
- Each document service implements `DocRefResolver` so links can be shown with number/date/status/amount.
- `GET /document-links?type=VOUCHER&uuid=...` returns `{parents:[DocRef], children:[DocRef]}`.

## Proforma invoice
Stored in `tbl_gst_invoice` with `is_proforma = true`.
- Create: `POST /invoice` with `"proforma": true` (same body as a tax invoice, usually from an accepted quotation).
- Issue: numbered from the `PROFORMA` series (e.g. `SM-PI-0001`), status `PROFORMA`. No payments or advances.
- Convert: `POST /invoice/{uuid}/convert` creates a DRAFT tax invoice with the same lines; the proforma becomes `CONVERTED`.
- List: `GET /invoice?proforma=true`. Tax-invoice lists exclude proformas, and proformas never block an LR from being billed.
- PDF title is "PROFORMA INVOICE" with a "not a tax invoice" note.

## Delivery receipt
One active receipt per LR. Recording it also records the LR POD.
- `GET /lr/{lrUuid}/delivery-receipt` lists receipts of an LR.
- `POST /lr/{lrUuid}/delivery-receipt` multipart: `receipt` (JSON: deliveredAt, receivedBy, receiverPhone, condition (POD_CONDITION), remarks, items[{description, damageType, quantity, remark}]), optional `photo`, `signature`.
- `GET /delivery-receipt/{uuid}`, `GET /delivery-receipt/{uuid}/pdf`.
- Item damage from option list `DAMAGE_TYPE` (OTHER needs a remark). Numbers from `DELIVERY_RECEIPT`. Uses LR view/edit permissions.

## Payment voucher
Driver advance, diesel, toll, hamali, broker payment and other cash-outs.
- `GET /voucher?type=&status=&lrUuid=&challanUuid=&tripId=&shiftingId=&q=&from=&to=&page=&size=` (cancelled hidden unless `status=CANCELLED`).
- `POST /voucher` { voucherDate, voucherType, paidTo, paidToPhone, amount, paymentMode, referenceNo, lrUuid, challanUuid, tripId, shiftingId, vehicleNo, narration }.
- `GET /voucher/{uuid}`, `POST /voucher/{uuid}/cancel` {note}, `GET /voucher/{uuid}/pdf`.
- Head from `VOUCHER_TYPE` (OTHER needs narration), mode from `PAYMENT_MODE`. Numbers from `VOUCHER`. Permissions `VOUCHER_VIEW/CREATE/CANCEL`.

## Option lists added (Hindi in tblm_option_list_i18n)
INVOICE_STATUS PROFORMA/CONVERTED, DOCUMENT_TYPE PROFORMA/DELIVERY_RECEIPT/VOUCHER, DAMAGE_TYPE, VOUCHER_TYPE.

Changelog: `Changelog/g4-documents.changelog.xml`. Templates: `templates/documents/delivery-receipt.html`, `voucher.html` (3 styles via DocumentTemplateInstaller).
