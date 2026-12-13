# Document templates (quotation, LR, packing list)

Built-in PDF templates come in styles. Styles are the `TEMPLATE_STYLE` option list (Classic, Modern,
Minimal; Modern is the default), so adding a style is a data change plus CSS in the HTML files.

## Files and rows

| Document | Template type | HTML file |
|---|---|---|
| Quotation | `QUOTATION` | `templates/documents/quotation.html` |
| LR / consignment note | `LR` | `templates/documents/lr.html` |
| Packing list | `PACKING_LIST` | `templates/documents/packing-list.html` |
| Truck hire challan | `CHALLAN` | `templates/documents/challan-standard.html` (one style for now) |

One HTML file holds every style. `DocumentTemplateInstaller` (startup) keeps one global row in `template`
per document and style (`company_id` null, `style_code` = the style), named like "Classic quotation",
and refreshes the HTML when the file changes. The old single rows "Standard quotation (GST)" and
"Standard LR" are turned into the default style's rows, so companies that picked them keep them.

## Choosing a template

1. A `templateId` on the PDF call (per print), or the one saved on the quotation / LR.
2. The company's favourite for the type (`tblm_company_favourite_templates`, set by
   `PUT /api/v2/cargosetu/templates/{id}/default`).
3. The built-in template in the default `TEMPLATE_STYLE`.

`GET /api/v2/cargosetu/templates/by-type?type=QUOTATION` lists only built-in templates and the
company's own uploads, favourite (or the default style) first, each with `styleCode`.

`TemplateService.renderDocument` sets `docStyle` (`s-classic`, `s-modern`, `s-minimal`) from the row's
style code; the HTML puts it on `<body>`. Uploaded (custom, admin-only) templates have no style code and
get the default style's class, which they may ignore.

## Packing list variables

`GET /api/v2/cargosetu/templates/packing-list/{shiftingId}/pdf` renders `packingList` (listNo,
quotationNo, lrNo, vehicleNo, moveDate, customerName, customerMobile, fromAddress/toAddress,
fromFloor/toFloor, itemCount, packageCount, roomCount, declaredValue), `items` (tagNo, room, itemName,
packing, quantity, conditionCode, conditionLabel, remarks, value, unloaded) and `conditions` (the
`PACKING_CONDITION` legend: code = `meta.short`, label). An item's stored condition may be a
`PACKING_CONDITION` code or a label typed by older app versions; both are matched.

## Testing

`BuiltInTemplatesRenderTest` renders every file in every style with sample data. Set the
`TEMPLATES_OUT` environment variable to a folder to write the HTML out for a visual check.


## Phase G1 additions (2026-12-13)

Every built-in document now gets, from `TemplateService.renderDocument(..., DocumentPrint)`:

| Variable | What |
|---|---|
| `docLang` | `EN`, `HI` or `BILINGUAL` (see languages.md) |
| `unregistered` | company not registered under GST: no SAC column, no place of supply |
| `gstDeclaration` | text from option list GST_DECLARATION: `UNREGISTERED`, or `GTA_FORWARD_5` / `GTA_FORWARD_18` on invoices of a GTA on forward charge |
| `stamp` | `{label, color}` from DOC_STATUS_STAMP for the document's status (DRAFT, CANCELLED, PAID, ACCEPTED, REJECTED, EXPIRED, DELIVERED, BOUNCED) |
| `verifyQrBase64` | QR to `/public/verify/{kind}-{uuid}` (public page: number, date, amount, status). Set `PUBLIC_BASE_URL` on servers behind a proxy |

- Quotations of an unregistered company print as "ESTIMATE" (option list DOC_TITLE) and carry a
  UPI QR for the advance (`upiQrBase64`) when the company has a UPI ID.
- Invoices of an unregistered company use the new INVOICE_KIND `BILL` ("BILL", no GST fields).
  Composition companies keep BILL_OF_SUPPLY.
- Templates with an `@page` rule print on real A4 pages with "Page x of y" in the footer
  (`PdfGenerator.generateDocumentPdf`); older uploaded templates keep one tall page.
