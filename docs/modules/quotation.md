# Quotations (Phase C)

A quotation is a saved record (`tbl_quotation` + `tbl_quotation_line`). The PDF is always rendered from the record.

## Lifecycle
- `DRAFT` → edit freely. The number is given on create from the company's QUOTATION series: company initials, a hyphen and a running number that never restarts, e.g. `ACV-001` (format from the DOCUMENT_TYPE option meta `{"yearly":false,"prefixFromCompany":true,"separator":"-","pad":3}`; the prefix can be changed in document series settings). Drafts saved before this get a number on their next save or send. Revisions add `-R1`, `-R2`.
- `SENT` → locked. `revise` copies it to a new draft `…-R1`; sending a revision marks earlier sent revisions `SUPERSEDED`.
- `accept` (from SENT or EXPIRED): move quotations set `tblm_shifting.accepted_quotation_id`, `shift_status = CONFIRMED`, token money = advance. Other open quotations of the chain/shifting become `SUPERSEDED`.
- `reject` needs a `QUOTE_REJECT_REASON` code. A nightly job (00:15 IST) turns overdue `SENT` into `EXPIRED`.

## GST (QuotationTaxService)
- Only GST_REG_TYPE with meta `chargesTax` adds GST (Regular). Old companies with no type charge GST when they have a GSTIN.
- Place of supply: registered customer's state, else the origin state. Same as company state → CGST+SGST, else IGST.
- Lines of a CHARGE_HEAD with meta `gta` are reverse charge when the company's GTA_TAX_MODE meta has `reverseCharge` and the customer has a GSTIN (tax shown as `rcmTax`, not in the total).
- RATE_BASIS with meta `percentOfDeclared` = percentage of the declared value. Whole-quote discount is spread over lines. Grand total rounds to the rupee.

## Settings, all in tables
- Option lists: QUOTE_TYPE, CHARGE_HEAD (meta sac, gst, basis, types, gta, optional), RATE_BASIS, QUOTATION_STATUS, QUOTE_REJECT_REASON, GST_RATE, QUOTATION_RULE (VALIDITY_DAYS, PACKING_MARGIN_PERCENT), ITEM_VOLUME (cft, kg), TRUCK_SIZE (cft, payloadKg).
- Per company: `tblm_company_charge_head` (GST rate, SAC, default rate, active), seeded from CHARGE_HEAD; `tblmcompany.quotation_validity_days`.
- Survey: `shift_inventory_item` has `item_type`, `quantity`, `declared_value`, `cft`; the truck suggestion adds the packing margin and picks the smallest TRUCK_SIZE that fits.

## API (`/api/v2/cargosetu/quotation`)
`GET /` (status, type, customerId, shiftingId, q, from, to, page, size) · `GET /{uuid}` · `GET /prefill?shiftingId|customerId&type` · `GET /survey?shiftingId` · `POST /calculate` · `POST /` · `PUT /{uuid}` · `DELETE /{uuid}` · `POST /{uuid}/send?channel=EMAIL` · `POST /{uuid}/revise|accept` · `POST /{uuid}/reject {reason, note}` · `GET /{uuid}/pdf?templateId` · `GET|PUT /charge-heads`.

The old `GET /templates/quotation/{shiftingId}/pdf` prints the shifting's accepted or latest saved quotation when one exists, otherwise the old charges.

## Templates
Variables: `quotation` (all fields, `displayNo`, `placeOfSupplyName`, `rcmNote`), `lines` (`description`, `sacCode`, `quantityText`, `rate`, `amount`, `gstRate`, `reverseCharge`), `customer`, `shifting`, `company`, and a legacy `charges` map built from lines. Built-in templates come in styles (Classic, Modern, Minimal): see `docs/modules/document-templates.md`.
