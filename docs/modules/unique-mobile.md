# Unique mobile numbers

One mobile number belongs to one user and one company.

| Rule | Where |
| --- | --- |
| A user's mobile is required and unique across all users (deleted users excluded) | `MobileOwnershipService.applyStaffMobile` (signup, add staff, edit staff, my profile) |
| A company's primary mobile (`contact_no_1`) is unique across companies | `MobileOwnershipService.companyConflict` / `applyCompanyContact` (create, update company) |
| A user's mobile may equal their own company's mobile, never another company's | both checks |
| The user creating a company may give it their own mobile | `companyConflict(key, null, ownerStaffId)` |
| WhatsApp number, contact_no_2, customer and driver phones | not covered |

## Storage

- Numbers are compared as `+<dial code><national number>` (`PhoneNumberService.split`), so
  `98765 43210`, `+91 9876543210` and `919876543210` are the same number.
- `tblm_staff.mobile_e164`, `tblmcompany.contact_e164`: unique indexes `uk_staff_mobile_e164`,
  `uk_company_contact_e164`. NULL for deleted rows and flagged duplicates (entity `@PreUpdate`),
  which is how the hosted old MySQL (no generated columns) still gets a real unique index.
- A new or changed number must pass strict validation (`PhoneNumberService.normalize`) and is stored
  normalized (`mobile_code` = dial code, `mobile_number` = national digits). An unchanged old number
  is kept as it is so old records still save.

## Existing duplicates

`MobileKeyBackfill` runs on every start (idempotent):

1. Fills the key for every active, unflagged row.
2. When several rows have one number, the row already holding it keeps it, else the most recently
   updated (then highest id). The others get `mobile_needs_update = 1` / `contact_needs_update = 1`;
   their stored mobile text is not changed.
3. Logs each duplicate and every user whose mobile is another company's mobile (last 4 digits only).

A flagged user sees `mobileNeedsUpdate: true` in their profile and must save a new, free number.

Liquibase: `Changelog/unique-mobile.changelog.xml`. The index changesets use `onFail="CONTINUE"` with a
duplicate check, so they retry on the next start if duplicates are ever present.

## API

`GET /auth/mobile/available?code=%2B91&number=9876543210` (public, 60 per IP per hour) →
`{"available": true}` or `{"available": false, "message": "..."}`.
