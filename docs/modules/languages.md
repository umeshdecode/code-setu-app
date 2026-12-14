# Hindi and English (Phase G2)

Each user runs the apps in English or Hindi. Printed PDFs have their own language
(English, Hindi or both), set per company and changeable at print time.

## How the language travels

| What | Where |
|---|---|
| User's choice | `tblm_staff.preferred_language` (APP_LANGUAGE code `EN` / `HI`; null = not chosen, apps use the phone language) |
| Change it | `GET` / `PUT /api/v2/cargosetu/profile/language` body `{"language":"HI"}` (customers update `tblm_customers.preferred_language`) |
| Login | `TokenResponse.preferredLanguage`; `/staff/myprofile` has `preferredLanguage` too |
| Every call | the apps send `Accept-Language: hi` or `en` (`LocaleConfig`, `Lang.current()`) |
| Customer messages | `tblm_customers.preferred_language` (CustomerDTO `preferredLanguage`) |
| PDFs | `tblmcompany.document_language` (DOCUMENT_LANGUAGE: `EN`, `HI`, `BILINGUAL`); every PDF endpoint takes `?lang=` to override |

`GET /api/v2/cargosetu/options/APP_LANGUAGE` is public (login screen). Its meta has
`locale` (`en`, `hi`) and `native` (the language's own name).

## Option lists

`tblm_option_list_i18n (list_code, code, lang, label, description)` holds translations.
`GET /options...` returns `label` / `description` in the caller's language with English
fallback, and always `labelEn`. Apps keep storing codes, never labels.

Admin (SUPERADMIN): `GET /api/admin/options/{id}/i18n`, `PUT /api/admin/options/{id}/i18n/HI`
`{"label": "...", "description": "..."}`. The table is utf8mb4 even on a latin1 database.

The Hindi seeded by `i18n.changelog.xml` is a draft: review it with a native speaker.

## Server messages

Controllers keep writing English. `ApiMessageLocalizer` (a `ResponseBodyAdvice`) translates
`responseMessege` / `responseMessage` of `GenericDataDTO` and `ApiResponseDto` when the caller
asked for Hindi. Phrases live in `src/main/resources/i18n/phrases_hi.tsv`:

```
English<TAB>Hindi
{} not found<TAB>{} नहीं मिला
```

Matching ignores case and extra spaces. `{}` keeps the words in that place (translated as well
when they are a known phrase). A message without a phrase stays English.

## PDFs

`TemplateService.renderDocument(..., DocumentPrint)` renders the template in English, then
`DocumentLocalizer` replaces every text between tags that matches a phrase (the phrase file plus
every translated option label). Text people typed has no phrase and stays as written.
Bilingual prints fixed labels as `English / हिन्दी` and data-holding text once, in Hindi.
Hindi output embeds Noto Sans Devanagari (`src/main/resources/fonts`, SIL OFL) with a
Devanagari-only `unicode-range`, so the server needs no Hindi fonts.

When you add an English label to a built-in template, add its Hindi to `phrases_hi.tsv`:
`LocalizedDocumentsTest.everyBuiltInLabelHasHindi` fails otherwise. Set `PDF_OUT=/some/dir`
and run that test class to write sample PDFs.

## Phase G5: everything else

**Server messages.** Every message the API sends (`setResponseMessege`, `ok("...")`, exceptions
...) has a Hindi line in `phrases_hi.tsv`. `ApiMessagesHaveHindiTest.everyServerMessageHasHindi`
reads the Java sources and fails when a new message has none; text joined with code is matched
as a `{}` pattern (`"LR " + no + " not found"` is `LR {} not found`). Messages no app user sees go
in `src/test/resources/i18n/english-only-messages.txt`. Map error bodies (`responseMessage`) and
the login / permission errors written by `RestAuthErrorHandlers` are translated too.

**Notifications.** `GenericNotificationEvent` has a `language` (EN / HI). Push recipients
(`STAFF:12`, `CUSTOMER:7`) always get their own saved language (`RecipientLanguageResolver`);
email and SMS use the event's language:

| Message | Language |
|---|---|
| Customer welcome / update email + SMS, trip start / end email, quotation and packing list emails | `tblm_customers.preferred_language` |
| Staff welcome | the new staff member's language, else the adder's |
| Company registration, website inquiry acknowledgment, OTP SMS | the app's language (`Accept-Language`) |
| Support-team inquiry alert | English |

Hindi SMS / push texts are the `hi(...)` entries in `StaticNotificationTemplates`; Hindi emails are
`templates/email/events/hi/<event>.html` (the layout footer switches with `${hi}`). The guard test
fails when an English text has no Hindi version. `notification_audit.subject` / `message_body`
are utf8mb4 (`g5-languages.changelog.xml`). The Hindi OTP SMS fits one 70-character Unicode SMS.

### Customer language on documents

`GET` of one quotation, LR, invoice, receipt (payment) or delivery receipt returns `customerLanguage`
(the customer's `preferred_language`, EN / HI, or null). The apps write WhatsApp share texts in that
language, falling back to the staff member's app language when it is null. Set it on the customer form
(`preferredLanguage`, codes from the `APP_LANGUAGE` option list).
