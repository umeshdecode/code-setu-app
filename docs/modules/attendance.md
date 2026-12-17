# Attendance and holidays (HR phase S2)

Phase S2 of the staff management plan. Every staff member punches in and out
from the app with their location (and a selfie when the company turns that on).
Supervisors can mark crew whose phone is off. Staff ask for corrections; their
manager approves. Package: `com.cargosetu.attendance`. Changelog:
`Changelog/staff-hr-s2.changelog.xml`. All times are India time (`Asia/Kolkata`,
`AttendanceRules.ZONE`).

## Tables

| Table | What it holds |
|---|---|
| `tblm_attendance_setting` | One row per company: `selfie_required`, `geofence_on` (flag punches outside every site), `auto_close_after_minutes` (default 240) |
| `tblm_shift` | Shifts: start / end (end before start = night shift), grace, half-day and full-day minutes, `week_offs` (CSV of `WEEK_DAY` codes), `is_default`, `is_active` |
| `tblm_work_site` | Work sites with latitude, longitude, radius (25 to 5000 m) |
| `tblt_attendance_punch` | Every punch, never edited. `punch_type` IN / OUT, or MARK (supervisor marking, audit only). `source` from `PUNCH_SOURCE` (APP, SUPERVISOR, CORRECTION, SYSTEM). `superseded` when a correction replaced it. `client_id` unique per staff so a retried upload is saved once |
| `tblt_attendance_day` | Worked-out day per staff and date (unique): status, first in, last out, open in, worked / late / early minutes, flags (missed out, outside site, worked on off day, manual, locked) |
| `tblt_attendance_request` | Corrections: date, in / out time, reason, status from `ATTENDANCE_REQUEST_STATUS` |
| `tblm_holiday` | Company holidays: date, name, `holiday_type` (`HOLIDAY_TYPE`), `branch_ids` CSV (empty = all branches) |

`tblm_staff.shift_id` picks a staff member's shift (null = company default).
Staff create / update take `shiftId` (0 clears it).

Option lists (all with Hindi): `ATTENDANCE_STATUS` (meta `color`, `short`,
`markable`, `paidDay`), `PUNCH_SOURCE`, `ATTENDANCE_REQUEST_STATUS`,
`HOLIDAY_TYPE` (meta `counts`: OPTIONAL does not give everyone the day off),
`WEEK_DAY` (default = default week off), `NATIONAL_HOLIDAY` (meta month / day),
and a new `PERMISSION_GROUP` row `ATTENDANCE`.

## Rules (`AttendanceRules`, pure and unit tested)

- Punches are paired in time order: IN opens, the next OUT closes. A second IN
  while open and an OUT with nothing open are ignored. Breaks are not counted.
- Status: still punched in = PRESENT; worked >= full-day minutes = PRESENT;
  >= half-day minutes = HALF_DAY; less = ABSENT. Working on a week off or
  holiday sets `worked_on_off_day` (comp off: see leave.md); a short visit on an
  off day keeps the off-day status.
- Late = minutes after shift start, counted only once the grace is crossed.
  Early = minutes before shift end at the last punch-out.
- Days without a row are worked out when read and never written: holiday (a
  counting holiday for the staff member's branch), week off, ABSENT for past
  days, NOT_MARKED for today, nothing before joining or after exit.

## Permissions

New codes (module "Attendance Module"): `ATTENDANCE_READ`, `ATTENDANCE_MARK`,
`ATTENDANCE_APPROVE`, `ATTENDANCE_SETTINGS`, `HOLIDAY_MANAGE`. Role templates:
HR manager all (company), operations manager read / mark / approve (company),
supervisor read / mark / approve (team), fleet manager read / approve (team).
Company roles already made from those templates got them by the changeset.

Everyone may punch, see their own days, ask for corrections, and read the
settings and holiday calendar without any permission. Other people's records
use `AccessScopeService` scopes (OWN / TEAM / BRANCH / COMPANY).

## API (`/api/v2/cargosetu`)

| Method and path | Who | Notes |
|---|---|---|
| `POST /attendance/punch` | self | multipart: `type` IN/OUT, `latitude`, `longitude` (required), `accuracy`, `address`, `mocked`, `offline` + `deviceTime` (ISO, at most 7 days old, not future), `clientId`, `note`, `selfie` (image, 5 MB). Returns the same body as `/me/today` |
| `GET /attendance/me/today` | self | status, punches, `canPunchIn/Out`, `openSince`, shift, sites, `selfieRequired`, next holiday, pending corrections |
| `GET /attendance/month?month=YYYY-MM&staffId=` | self or READ | every day with status (code, label, color, short), times, flags; summary counts, paid days, worked minutes, late days |
| `GET /attendance/day?date=&staffId=` | self or READ | punches (with source, site, selfie flag) and corrections |
| `GET /attendance/punches/{id}/selfie` | self or READ | photo bytes |
| `GET /attendance/today-board?date=` | READ (scope) | staff list with status, in / late / outside flags, last punch location; counts |
| `POST /attendance/mark` | MARK (scope) | `{date, status (markable), staffIds, note, latitude, longitude, address}`; skips self, staff outside scope, and staff who punched from the app that day; returns `marked` + `skipped` with reasons |
| `POST /attendance/requests` | self | `{workDate, inTime, outTime, reason}`, last 31 days, one pending per date |
| `GET /attendance/requests?mine=true|false&status=` | self / APPROVE | team list excludes your own (the owner sees theirs) |
| `POST /attendance/requests/{id}/approve|reject` | APPROVE (scope) | not your own request, except the company owner. Approve supersedes that day's punches and adds CORRECTION punches |
| `POST /attendance/requests/{id}/cancel` | self | pending only |
| `GET /attendance/settings` | anyone | settings, shifts, sites, `canEdit` |
| `PUT /attendance/settings`, `POST/PUT/DELETE /attendance/shifts[/{id}]`, `POST/PUT/DELETE /attendance/sites[/{id}]` | SETTINGS | deleting a shift moves its staff to the default; the default shift cannot be deleted |
| `GET /holidays?year=` | anyone | `canEdit` |
| `POST/PUT/DELETE /holidays[/{id}]`, `POST /holidays/copy {fromYear,toYear}` | HOLIDAY_MANAGE | copy keeps day and month (festival dates must be checked) |

## Background work

- New company (`StaffJobService.onCompanyCreated`) and every start-up
  (`AttendanceBackfill`): settings row, "General shift" 09:30 to 18:30 (Sunday
  off, grace 15, half day 4 h, full day 8 h) and this and next year's national
  holidays, each only when missing.
- `AttendanceScheduler` (every 30 minutes; cron in `attendance.close-cron`): a day still punched in after shift
  end + `auto_close_after_minutes` gets a SYSTEM punch-out at the shift end
  and is flagged `missed_out`. The person can ask for a correction.

## Not in S2

Leave, comp off and holiday-work credit (S3), payroll use of `paidDay` and
`locked` days (S5), web screens (S6).
