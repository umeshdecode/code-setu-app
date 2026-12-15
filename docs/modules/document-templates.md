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

## G3 template details

- Company `tagline`, `watermark_mode` (option list WATERMARK_MODE: NONE, LOGO, COPY) and
  badges (`tblm_company_badge`, option list COMPANY_BADGE; meta `short`, `color`, optional `image`
  data URI). Company create/update takes `tagline`, `watermarkMode` and `badges[i].badgeCode`,
  `badges[i].certificateNo`, `badges[i].validTill` (yyyy-MM-dd); send `clearBadges=true` with no badges to remove them all. Max 6 badges; expired ones are not printed.
- Templates get `badges` (list) and `watermark` (map with `logo` and `text`, or null).
  Use bracket access (`watermark['logo']`, `l['treatment']`) for map keys that can be missing.
- Quotation lines have `chargeTreatment` (option list CHARGE_TREATMENT, meta `counted`).
  Lines that are not counted (optional, extra at actuals, not included) keep their amount
  but are left out of subtotal, discount, tax and total. FREIGHT quotes print a rate card.
- LR: `driverLicenseNo` (filled from the driver), `demurrageFreeDays`, `demurragePerDay`,
  a Code128 barcode of the LR number. Household LRs (from a shifting) default to owner's risk
  and LR_RULE `DEFAULT_TERMS_HOUSEHOLD`; default free days from LR_RULE `DEMURRAGE_FREE_DAYS`.
- Packing list groups items by room, shows item photos and CFT per item and in total.
- Box labels: `GET /api/v2/cargosetu/templates/packing-list/{shiftingId}/labels/pdf?lang=` prints
  one sticker per package (LR no., box no., room, FRAGILE), 10 per A4 page, at most 500.

## Styles for one document (letterhead quotation, landscape LR)

A `TEMPLATE_STYLE` option whose `meta_json` has `docs` (document type to file name in
`templates/documents`) is installed only for those documents, from its own HTML file.
Styles without `docs` (Classic, Modern, Minimal) still cover every document from the shared file.

| Style | Document | File | Look |
|---|---|---|---|
| `LETTERHEAD` | QUOTATION | `quotation-letter.html` | Letter-style quotation: big centred name, customer care number, office and branch offices, "Dear Sir / Madam", numbered charges (0 prints "Nil"), numbered terms, token money box, party signature, branch phones at the foot |
| `BRIGHT` | QUOTATION | `quotation-letter.html` | The same on yellow paper (full-bleed page, own `@page bright` with no margin) |
| `LANDSCAPE` | LR | `lr-landscape.html` | A4 landscape bilty, fully boxed, one page per copy on the copy's paper tint |
| `LANDSCAPE_MODERN` | LR | `lr-landscape.html` | A4 landscape with a brand-colour band, white paper |

To add another one-document design: add the HTML file, then a `TEMPLATE_STYLE` row with
`{"docs":{"<TYPE>":"<file>"}}`. The CSS class is `s-` + the code in lower case.

Every document now also gets `branches` (active branches, head office first: `name`, `city`,
`phone`, `address`, `headOffice`), and the company map carries `tollFreeNumber` and `landlineNo`
(the letterhead prints the toll-free number as "Customer care no.", else the first mobile).
Terms typed as "1. ..." lines print as a numbered list without the typed numbers.

## Document designs page and per-document design

- Option list `TEMPLATE_DOC` lists the documents shown on the apps' "Document designs" page
  (code = `tblm_template.type`, `meta.for` = BUSINESS_TYPE codes that see it; no `for` = all).
  Add a row (with its Hindi in `tblm_option_list_i18n`) to show a new document there; no code change.
- `GET /templates/defaults?types=QUOTATION,LR,...` returns, per type, the design PDFs use when none
  is asked for (company favourite, else the built-in in the default style). Light rows: id, name,
  type, styleCode, no HTML. `PUT /templates/{id}/default` still sets the company default.
- `PUT /quotation/{uuid}/template` and `PUT /lr/{uuid}/template` with `{"templateId": 12}` save the
  design of one quotation / LR in any status (look only, not content); `null` goes back to the
  company default. PDF downloads, emails and WhatsApp shares then use it. The template must be of
  the same type and built-in or the company's own (`TemplateService.requireUsable`).
