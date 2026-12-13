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

# G4b: freight bill, broker hire slip, trip sheet

## Freight bill
An LR invoice printed LR by LR (consignor / consignee, route, vehicle, packages, weight, amount billed per LR, other charges, GST totals). No new record: it is the same tax invoice / bill.
- `GET /invoice/{uuid}/freight-bill/pdf?lang=` (INVOICE_VIEW). 400 when the invoice has no LRs.
- Template type `FREIGHT_BILL`, file `templates/documents/freight-bill.html`.

## Broker / lorry hire slip (hired-truck challans only)
- `tbl_challan` gets `broker_name`, `broker_phone` (sent with the challan form), `settled_at`, `settlement_note`.
- Deductions in `tbl_challan_deduction` (option list `HIRE_DEDUCTION`: TDS, COMMISSION, SHORTAGE, DAMAGE, LATE_DELIVERY, CASH_ADVANCE, OTHER needs a note).
- `GET /challan/{uuid}/hire-slip` → hire, advance, deductions, payments, `balancePayable` = hire − advance − deductions − payments.
- `PUT /challan/{uuid}/hire-slip/deductions` [{type, amount, note}] replaces them (not after settling; can't go below zero).
- `POST /challan/{uuid}/hire-slip/settle` {amount?, paymentMode, referenceNo, date, note}: makes a `BROKER_PAYMENT` voucher on the challan. Amount defaults to the whole balance; when nothing is left the hire is settled.
- `GET /challan/{uuid}/hire-slip/pdf` (PAID stamp once settled). Template type `HIRE_SLIP`.

## Trip sheet (any challan)
- `tbl_challan` gets `start_km`, `end_km`, `diesel_litres`.
- `GET /challan/{uuid}/trip-sheet` → LRs with freight (income), km, mileage, expenses by voucher head (vouchers on the challan or its LRs), hire cost for hired trucks (broker payments not counted twice), profit.
- `PUT /challan/{uuid}/trip-sheet` {startKm, endKm, dieselLitres}.
- `GET /challan/{uuid}/trip-sheet/pdf`. Template type `TRIP_SHEET`.

Hire slip and trip sheet use the LR permissions (view / edit).
