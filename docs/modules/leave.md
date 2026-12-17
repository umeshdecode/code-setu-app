# Leave and comp off (HR phase S3)

Phase S3 of the staff management plan. Every staff member applies for leave
from the app; their reporting manager (scope TEAM) or HR (scope COMPANY)
approves. Working on a holiday or week off earns comp off. Package:
`com.cargosetu.leave`. Changelog: `Changelog/staff-hr-s3.changelog.xml`.
Dates are India time (`AttendanceRules.today()`).

## Tables

| Table | What it holds |
|---|---|
| `tblm_leave_type` | A company's leave types and their policy: `paid`, `unlimited` (no balance kept), `comp_off`, `accrual` (`LEAVE_ACCRUAL`), `quota_per_year`, `days_worked_per_leave`, `carry_forward_max`, `encashable` (stored for exit / payroll later), `half_day_allowed`, `doc_after_days`, `gender`, `employment_types` CSV, `count_off_days`, `validity_days` (comp off), `color`, `is_active`. Unique (company, code) |
| `tblt_leave_request` | An application: type, from / to, `day_part` (`LEAVE_DAY_PART`, halves only for one date), days, paid days, unpaid days, reason, document key, status (`LEAVE_REQUEST_STATUS`), decision and cancel reason |
| `tblt_leave_day` | One row per date the request covers (off days left out unless the type counts them): `fraction` 1 or 0.5 and `paid_fraction` |
| `tblt_leave_ledger` | Balance movements, only ever added: TAKEN (negative), RETURNED, ADJUST (HR), COMP_OFF_EARNED (with `expires_on`). `ref_key` unique per staff + type, so a retried approval never counts twice (`LR-<id>`, `LR-<id>-R`, `CO-<id>`, `ADJ-<uuid>`) |
| `tblt_comp_off_request` | "I worked on an off day": work date, 1 or 0.5 day, status, expiry once approved |

Default types come from the `LEAVE_TYPE_DEFAULT` option list (policy in
`meta_json`): Casual 12 a year added monthly, Sick 7 a year with a document
after 2 days, Earned 1 per 20 days worked with 30 carried forward, Comp off
valid 60 days, Unpaid (LOP) unlimited, Maternity 182 days (women), Paternity
5 days (men). A new company gets them in `StaffJobService.onCompanyCreated`;
`LeaveBackfill` (startup, order 41) adds missing ones to older companies. A
new option row gives every company that type at the next start.

Other option lists (all with Hindi): `LEAVE_ACCRUAL`, `LEAVE_DAY_PART`
(meta `fraction`), `LEAVE_REQUEST_STATUS` (meta `color`), `LEAVE_LEDGER_KIND`,
`ATTENDANCE_STATUS` rows `UNPAID_LEAVE` (paidDay 0) and `HALF_LEAVE`, and
`PERMISSION_GROUP` row `LEAVE`.

## Balances (worked out on read, `LeaveRules` is pure and unit tested)

- YEARLY: whole quota; a joiner gets only the months left (rounded down to
  half days). MONTHLY: quota / 12 for every month from joining up to the month
  asked about (a leave in January next year counts January's credit).
  PER_DAYS_WORKED: 1 for every N days worked this year (present / on duty 1,
  half day 0.5, from attendance).
- Carry forward into a year = closing balance of the year before, never below
  0, capped by `carry_forward_max`. Replayed for at most 5 earlier years and
  never before the type existed or the person joined.
- Balance = carried + credits - taken + returned + HR changes. "Available"
  also holds back the paid days of requests still waiting.
- Comp off has no year: credits and uses are replayed in date order, a use
  takes from the valid credit that expires first, and what is left of a
  credit after its expiry has lapsed (no job needed).
- Unpaid and unlimited types keep no balance; they show days taken.

Nothing is written by a read. There is no nightly or yearly job.

## Applying

- Up to 31 days back, one year ahead, at most 200 days, inside one calendar
  year, not before joining. Overlap with another waiting / approved request is
  refused (a first half and a second half may share a date).
- `POST /leave/preview` shows days, paid / unpaid split, balance before and
  after, skipped off days, whether a document is needed and warnings.
- Short balance: the extra days become unpaid; the apply call needs
  `acceptUnpaid=true`. More days than `doc_after_days` need a document
  (photo or PDF up to 10 MB, kept in S3 under `leave/<staffId>/`).
- Approval works the split out again with the balance at that moment, then
  posts TAKEN for the paid days.
- Cancel: a waiting request, or an approved leave that has not started, is
  cancelled at once (RETURNED gives the days back). An approved leave that has
  started goes to CANCEL_REQUESTED and the manager agrees or says no.
- Nobody decides their own request except the company owner.

## Attendance link

`LeaveDayLookup` implements `attendance.LeaveDaySource`. Approved (and
cancel-requested) leave shows in my month, one day, today and the today board:
ON_LEAVE, COMP_OFF, UNPAID_LEAVE or HALF_LEAVE instead of absent / week off /
holiday. A person who punched on a full leave day shows as worked; a half-day
leave always shows HALF_LEAVE and pays the leave half plus the worked half.
The month's `paidDays` uses each leave day's paid share. The board has a new
`leave` count.

## Permissions

`LEAVE_READ` (others' leave, balances, team calendar), `LEAVE_APPROVE`
(leave + comp off + cancels), `LEAVE_CONFIG` (types, HR balance changes).
Applying needs no permission. Ready-made roles: HR manager all (COMPANY),
operations manager read + approve (COMPANY), supervisor and fleet manager
read + approve (TEAM). The company admin role gets them at startup.

## API (`/api/v2/cargosetu/leave`)

| Call | What |
|---|---|
| `GET /me` | My balances this year, my last 50 requests, what I may do |
| `GET /balances?staffId=&year=` | Balances (self or LEAVE_READ) |
| `GET /balances/{typeId}/history?staffId=&year=` | Ledger lines and the balance |
| `POST /balances/adjust` | `{staffId, leaveTypeId, days (+/-), year, note}` (LEAVE_CONFIG) |
| `POST /preview` | `{leaveTypeId, fromDate, toDate, dayPart}` |
| `POST /requests` | Multipart / form (`leaveTypeId, fromDate, toDate, dayPart, reason, acceptUnpaid, document`) or JSON without a document |
| `GET /requests?mine=true\|false&status=OPEN\|PENDING\|...` | Mine, or the ones I may decide (OPEN = waiting or cancel waiting) |
| `GET /requests/{id}` | With dates, `canDecide` and, for the manager, `balanceNow` |
| `GET /requests/{id}/document` | The attached photo / PDF |
| `POST /requests/{id}/approve\|reject` | `{note}` (note required to reject) |
| `POST /requests/{id}/cancel` | `{reason}` (needed once the leave has started) |
| `POST /requests/{id}/cancel/approve\|reject` | Manager decides a cancel |
| `GET /calendar?month=2026-12` | Team leave in a month (only my own without LEAVE_READ), per-day counts, holidays |
| `GET /types`, `POST /types`, `PUT /types/{id}` | Leave types (change with LEAVE_CONFIG; custom codes CUSTOM_n; switch off with `active=false`, never deleted) |
| `GET /comp-off/me` | Days I can ask comp off for (worked off days in the validity window, not asked yet) and my requests |
| `POST /comp-off` | `{workDate, reason}` |
| `GET /comp-off?status=OPEN` | Requests I may decide |
| `POST /comp-off/{id}/approve\|reject\|cancel` | Approve credits 1 (0.5 for a half day) valid `validity_days` from approval |

## Not yet

Leave encashment at exit and LOP deduction go to payroll (S5); notifications
to the manager and the web screens come later (S6).
