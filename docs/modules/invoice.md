# GST invoices, payments and receipts (Phase E1)

Package `com.cargosetu.invoice`. A tax invoice (or a bill of supply for a company that is not a regular GST
taxpayer) is a saved record. Its PDF is always rendered from the record with the company's branding.
Money received is recorded as a payment with a money receipt and allocated to one or more invoices; any part
that is not allocated stays with the customer as an advance.

Credit and debit notes, the customer ledger, e-invoice (IRN) and e-way bill come in later slices (E2, E3).
The columns for IRN and cancellation are already on the invoice table.

## Tables

| Table | What it holds |
| --- | --- |
| `tbl_gst_invoice` | Header: kind, number, dates, status, source (quotation / LRs / shifting / blank), bill-to party (copied from the customer, editable), from/to, GST payer, place of supply, tax mode, totals, received/balance, terms, IRN fields, cancel fields |
| `tbl_gst_invoice_line` | Lines: charge code, description, SAC, basis, quantity, rate, discount, taxable value, GST rate and split, reverse charge, `lr_id` |
| `tbl_gst_invoice_lr` | Which LRs an invoice bills. An LR can be on only one invoice that is not cancelled |
| `tbl_payment` | Payment / receipt: number, date, mode, reference, cheque date, bank, amount, TDS, status |
| `tbl_payment_allocation` | Payment split across invoices |

The old `tbl_invoice` / `tbl_invoice_items` tables (unused entities, extra columns added by Hibernate) are
left alone; the new tables have new names so no live data is touched. Company gets `invoice_due_days`,
`invoice_terms` and `aato_band`.

## Invoice status

`DRAFT` → `ISSUED` → `PARTLY_PAID` → `PAID`, or `CANCELLED`.

* A draft has no number. It can be edited or deleted (hard delete).
* **Issue** checks that the invoice can be issued (lines, total above zero, date not in the future, party
  name; for a tax invoice also the company GSTIN, state and address, place of supply, and the SAC length the
  company's `AATO_BAND` needs). It then gives the number from the `INVOICE` document series (yearly, for
  example `ACV/26-27/0001`, at most 16 characters as rule 46 asks), sets the due date (customer credit days,
  else the company's `invoice_due_days`, else `INVOICE_RULE.DEFAULT_DUE_DAYS`) and applies any advance the
  customer has.
* **Warnings** before issue: the customer has overdue invoices, or this invoice takes them over their credit
  limit. The first call returns the draft with `warnings` and the message "Please confirm before issuing";
  call again with `confirm=true` to issue anyway (warn, not block).
* **Cancel** needs a reason (`INVOICE_CANCEL_REASON`, `OTHER` needs a note). It is allowed only on the day
  of issue (`INVOICE_RULE.CANCEL_SAME_DAY`) and only when no money is allocated to the invoice. The number
  is never reused. Later corrections will go through credit notes (E2).
* Paid status is worked out from the allocations every time a payment changes.

## GST

The shared `QuotationTaxService.calculate(GstDocument, TaxContext)` works out quotations and invoices the
same way (both implement `com.cargosetu.tax.GstDocument` and `GstLine`):

* CGST + SGST when the place of supply is in the company's state, IGST otherwise.
* GTA freight lines go under reverse charge when the company's GTA mode is `RCM` and the party has a GSTIN.
  When the LR's GST payer is `TRANSPORTER`, the transporter pays (forward charge).
* Reverse charge tax is shown on the invoice but kept out of the total.
* Non-regular companies issue a bill of supply with no tax.

## Building an invoice

`GET /invoice/prefill` gives an unsaved invoice from one source:

* `quotationUuid`: the accepted quotation's lines and parties.
* `lrUuids` (comma list): one LR gives one line per LR charge; several LRs give one freight line per LR
  ("Freight: LR … dt …, A to B") plus an LR annexure page on the PDF. All LRs must have the same paying party
  and must not be on another invoice.
* `shiftingId`: the shifting's customer and route.
* `customerId` alone: a blank invoice for that customer.

## API (`/api/v2/cargosetu`)

| Method and path | What it does |
| --- | --- |
| `GET /invoice` | List. Filters: `status` (comma list), `paymentStatus` (`OVERDUE` too), `customerId`, `q`, `from`, `to`, `page`, `size` |
| `GET /invoice/summary` | Outstanding, open count, overdue, billed and received this month (dashboard) |
| `GET /invoice/{uuid}` | One invoice with lines, LRs, payments, `advanceAvailable`, `canCancel` |
| `GET /invoice/prefill?...` | See above |
| `POST /invoice/calculate` | Works out the totals of an unsaved invoice |
| `POST /invoice`, `PUT /invoice/{uuid}`, `DELETE /invoice/{uuid}` | Create, edit, delete a draft |
| `POST /invoice/{uuid}/issue?confirm=` | Issue (see warnings above) |
| `POST /invoice/{uuid}/cancel` | Body `{reason, note}` |
| `GET /invoice/{uuid}/pdf?copies=ORIGINAL,DUPLICATE&templateId=` | PDF, one page set per copy |
| `GET /payment` | Receipts. Filters: `customerId`, `invoiceUuid`, `status`, `from`, `to` |
| `GET /payment/{uuid}`, `POST /payment` | Get, record. Body: `customerId`, `amount`, `tdsAmount`, `mode`, `referenceNo`, `chequeDate`, `bankName`, `receiptDate`, `notes`, and either `allocations: [{invoiceUuid, amount}]` or `autoAllocate: true` (oldest open invoices first) |
| `POST /payment/{uuid}/bounce` | Cheque bounced (modes whose meta has `canBounce`); invoices reopen |
| `POST /payment/{uuid}/cancel` | Body `{note}` (required); invoices reopen |
| `GET /payment/{uuid}/pdf` | Money receipt PDF |

Permissions: `INVOICE_VIEW`, `INVOICE_CREATE`, `INVOICE_UPDATE`, `INVOICE_CANCEL`, `PAYMENT_VIEW`,
`PAYMENT_RECORD`, `PAYMENT_CANCEL`. The company owner role gets them all.

## Option lists

`INVOICE_KIND` (meta `title`), `INVOICE_STATUS`, `INVOICE_SOURCE`, `INVOICE_COPY` (meta `color`; defaults
Original for recipient and Duplicate for transporter), `INVOICE_CANCEL_REASON` (meta `irpCode`,
`needsNote`), `PAYMENT_MODE` (meta `needsReference`, `referenceLabel`, `needsChequeDate`, `canBounce`),
`PAYMENT_STATUS`, `RECEIPT_STATUS`, `AATO_BAND` (meta `sacDigits`), `INVOICE_RULE` (`DEFAULT_DUE_DAYS`,
`CANCEL_SAME_DAY`, `DEFAULT_TERMS`).

Numbers come from `DOCUMENT_TYPE` meta: `INVOICE` is yearly with the company initials
(`ACV/26-27/0001`); `RECEIPT` never restarts (`ACV-R-0001`).

## PDFs

`templates/documents/invoice.html` and `receipt.html`, installed by `DocumentTemplateInstaller` in the three
styles (Classic, Modern, Minimal). The invoice shows the tax summary by rate, reverse charge and bill of
supply notes, amount received and balance, amount in words, terms, bank details and a UPI QR for the balance
(zxing), an IRN box when present, and DRAFT / CANCELLED / PAID stamps. Variables: `invoice`, `lines`,
`taxSummary`, `billTo`, `lrs`, `copies`, `upiQrBase64`; receipts get `receipt`, `party`, `allocations`.

Every key the templates read is always in the `invoice` map (null when empty), because Thymeleaf fails on a
missing map key. If a company's favourite INVOICE template is an old uploaded one, it gets these new
variables and may need updating.
