# LR, truck hire challan and POD (Phase D)

Package `com.cargosetu.lr`. An LR (lorry receipt, bilty, consignment note) is a saved record; its PDF is
always rendered from the record with the company's branding.

## LR status

`DRAFT` → `BOOKED` (number from the `LR` document series) → `IN_TRANSIT` (challan dispatch, or
`/lr/{uuid}/dispatch` for an LR without a challan) → `DELIVERED` (POD). A booked LR can be `CANCELLED`
with a reason; its number is never reused. Drafts are deleted, not cancelled. Draft and booked LRs can be
edited until their challan is dispatched.

## Challan status

`DRAFT` → `DISPATCHED` (number from the `CHALLAN` series; LRs go in transit and take the challan's
vehicle and driver) → `ARRIVED` (by hand, or automatically once every LR on it is delivered or cancelled).
Only booked LRs that are on no other challan can be added. Vehicle source `OWN` uses a fleet vehicle;
`HIRED` records owner, PAN, hire amount, advance and balance.

## API (`/api/v2/cargosetu`)

| Method and path | What it does |
| --- | --- |
| `GET /lr` | List. Filters: `status` (comma list), `customerId`, `shiftingId`, `quotationId`, `forChallan=true` (booked, not on a challan), `forInvoice=true` (booked, in transit or delivered, on no live invoice), `q`, `from`, `to`, `page`, `size` |
| `GET /lr/prefill?quotationUuid=` or `?shiftingId=` | Unsaved LR filled from an accepted quotation or a shifting |
| `POST /lr`, `PUT /lr/{uuid}`, `DELETE /lr/{uuid}` | Create, edit, delete a draft |
| `POST /lr/{uuid}/book`, `/dispatch`, `/cancel` | Status changes; cancel body `{reason, note}` |
| `POST /lr/{uuid}/pod` | Multipart: `pod` (JSON `{receivedBy, receiverPhone, condition, remarks, deliveredAt}`), optional `photo`, `signature` |
| `GET /lr/{uuid}/pod/{photo or signature}/content` | POD image bytes |
| `GET /lr/{uuid}/pdf?copies=CONSIGNOR,DRIVER` | PDF, one page per copy (default: the LR_COPY defaults) |
| `GET/POST /challan`, `GET/PUT/DELETE /challan/{uuid}` | Challans; body has `lrUuids` |
| `POST /challan/{uuid}/dispatch`, `/arrive`, `GET /challan/{uuid}/pdf` | Status and PDF |

Permissions: `LR_VIEW`, `LR_CREATE`, `LR_UPDATE`, `LR_CANCEL` (challans use the same ones).

## Option lists

`LR_STATUS`, `PACKING_TYPE`, `GST_PAYER`, `RISK_TYPE`, `LR_COPY` (meta `color`, optional `hideFreight`),
`POD_CONDITION` (meta `needsRemarks`), `LR_CANCEL_REASON`, `LR_BILLING_PARTY`, `LR_CHARGE` (meta `basis`),
`CHALLAN_STATUS`, `VEHICLE_SOURCE` (meta `hire`), `LR_RULE.DEFAULT_TERMS`.

## Notes

- No GST is charged on the LR. GST is worked out on the Phase E tax invoice.
- The e-way bill number (12 digits) and validity are typed in; GSP generation is Phase E.
- POD images are stored with S3 config `TRIP_DOCUMENTS` under `lr-pod/{companyId}/{lrUuid}/`.
- LR templates come in styles (Classic, Modern, Minimal): see `docs/modules/document-templates.md`.
  The `Standard truck hire challan` template is installed or refreshed at startup by `LrTemplateInstaller`
  from `templates/documents/challan-standard.html`. Each LR copy (LR_COPY option) has a paper tint in
  `meta.paper` that the Classic style prints the copy on.
