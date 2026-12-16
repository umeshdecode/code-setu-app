# Staff and roles (HR phase S1)

Phase S1 of the staff management plan. Everyone who works for a company is one
`tblm_staff` row, and every staff member can log in. Roles decide what each
person sees. Package: `com.cargosetu.hr`. Changelog: `Changelog/staff-hr-s1.changelog.xml`.

This page replaces the older notes in `staff-rbac.md` where the two differ
(company admins no longer pass every check automatically, see below).

## Staff record

New `tblm_staff` columns (all nullable, each added by its own guarded changeset):

| Group | Columns |
|---|---|
| Job | `employee_code`, `designation_code`, `employment_type`, `pay_type`, `joining_date`, `confirmation_date`, `employment_status`, `reporting_manager_id`, `branch_id` |
| Exit | `exit_date`, `exit_reason`, `exit_note` |
| Personal | `date_of_birth`, `gender`, `blood_group`, `emergency_contact_name`, `emergency_contact_phone`, `permanent_address` |
| Bank / IDs | `bank_account_holder`, `bank_account_number`, `bank_ifsc`, `bank_name`, `upi_id`, `pan_number`, `aadhaar_last4`, `uan_number`, `esic_number` |

Dropdowns come from option lists (never hardcode): `DESIGNATION` (meta: `for`
business types, `template` suggested role, `driver`), `EMPLOYMENT_TYPE`,
`PAY_TYPE`, `EMPLOYMENT_STATUS` (ACTIVE / ON_NOTICE / EXITED), `EXIT_REASON`,
`GENDER`, `BLOOD_GROUP`, `STAFF_DOCUMENT_TYPE`, `PERMISSION_SCOPE`,
`PERMISSION_GROUP` (meta `prefixes`). All have Hindi rows.

- Employee code: `DocumentNumberService.nextNumber(companyId, "EMPLOYEE")`,
  e.g. `ACV-E0001` (DOCUMENT_TYPE `EMPLOYEE`, separator `-E`, pad 4). Given on
  create; `StaffBackfill` fills old staff at start-up.
- `StaffDTO.isActive` is now `null` by default: null means "leave as is" on update.
- Email is optional for staff added by an admin (they log in with mobile OTP or
  the password). Self sign-up still needs email.
- `StaffJobService.apply` validates every job field. Bank, PAN, Aadhaar, salary
  and date of birth are masked in responses unless the reader has
  `STAFF_PII_VIEW` / `SALARY_VIEW` (`privateHidden`, `salaryHidden` flags).

## Owner and company admins

- `tblmcompany.owner_staff_id` (backfilled from `created_by_id`). Set when a
  company is created. `CompanyOwnerService` finds the owner.
- Many company admins are allowed. The owner always stays a company admin and
  cannot be removed or deactivated. Only the owner can remove another admin or
  hand over ownership (`POST /staff/{id}/make-owner`; the new owner must be an
  active company admin).
- `PermissionCheckerService.hasAccess` no longer lets `ROLE_COMPANY_ADMIN` pass
  everything; admins pass because `DefaultRolePermissionService` gives the
  COMPANY_ADMIN role every permission except `superadmin_only`. SUPERADMIN still passes.

## Permissions and scope

- New permissions: `STAFF_UPDATE`, `STAFF_DELETE`, `STAFF_EXIT`, `STAFF_PII_VIEW`,
  `SALARY_VIEW`, `ROLE_READ/CREATE/UPDATE/DELETE`, `VEHICLE_READ/CREATE/UPDATE/DELETE`.
  Old `STAFF_UPDATE_DELETE` / `ROLE_UPDATE_DELETE` still satisfy the new
  UPDATE and DELETE checks (`PermissionCodes.satisfying`); HR_S1_30 also gives
  roles holding them the split codes. Company roles holding `TRIP*` got
  `VEHICLE_*` and `DRIVER_*` so nobody lost access when the vehicle and driver
  APIs became gated.
- `tblm_permissions.label_hi` holds the Hindi name for the role editor.
- Scope per role permission in `tblm_role_permission_scope (role_id, permission_id, scope)`:
  `OWN` (records they created / their own), `TEAM` (their reporting tree),
  `BRANCH` (their branch), `COMPANY`. No row = COMPANY. When a person holds a
  permission through several roles, the widest scope wins.
- `AccessScopeService` evaluates scope per request (`me()`, `holds`, `require`,
  `canAccess`, `visibleOwnerIds`). Used today by staff, vehicles and drivers.
  Other modules follow in later phases.
- `RoleGuardService` stops privilege escalation: you can only give permissions
  (and scopes) you hold yourself; only admins make admins; nobody changes their
  own roles or removes themselves; `superadmin_only` permissions and the
  SUPERADMIN role are for the platform admin only.

## Roles and templates

- Role codes are unique per company (`uk_roles_company_code`), not globally;
  `RoleCodeIndexFix` drops the old global unique index. `RolesRepo.findByCode`
  prefers the global (company_id null) row.
- `tblm_role_template` + `tblm_role_template_permission` (patterns ending `*`;
  a wildcard never matches `_SELF_` codes or `superadmin_only`). Ten templates:
  HR_MANAGER, ACCOUNTANT, OPERATIONS_MANAGER, SALES_EXECUTIVE (OWN),
  SUPERVISOR (TEAM), FLEET_MANAGER and BOOKING_CLERK (transport / both), LEGAL,
  FIELD_WORKER (OWN), EMPLOYEE (no permissions). `RoleTemplateService` creates
  the matching company roles for every company at start-up (only missing ones).
- A role you can't delete while staff hold it: "Move the {} staff with this role
  to another role first".

## Drivers

`driver.login_staff_id` is the driver's own staff login (`driver.staff_id`
is the person who created / manages the driver record). Creating a driver now
creates (or links, by same mobile in the same company) a staff login with
designation DRIVER (`DriverProvisioningService`). Vehicles and drivers now get
`company_id` on create; HR_S1_33 backfilled old rows from the creator's company.
Marking a driver staff member as left sets the driver INACTIVE and ends their
vehicle assignments.

## Endpoints (base `/api/v2/cargosetu`)

| Method | Path | Gate |
|---|---|---|
| GET | `/staff?search&status&designation&roleId&branchId&managerId&page&size` | STAFF READ (scoped) |
| GET/POST/PUT/DELETE | `/staff`, `/staff/{id}` | STAFF READ / CREATE / UPDATE / DELETE |
| GET | `/staff/myprofile` | any logged-in user |
| GET | `/staff/me/access` | any logged-in user: owner, admin flags and `scopes` per permission code (apps build menus from this) |
| POST | `/staff/{id}/exit` `{exitDate, exitReason, exitNote}` | STAFF EXIT; blocks login |
| POST | `/staff/{id}/rejoin` | STAFF EXIT |
| POST | `/staff/{id}/make-owner` | owner only |
| GET/POST | `/staff/{id}/documents`, `/staff/myprofile/documents` (multipart `file`, `docType`, `docNumber`, `expiryDate`, `note`) | STAFF UPDATE scope or self |
| GET | `/staff/documents/{id}/content` | same |
| DELETE | `/staff/documents/{id}` | same |
| GET | `/role/permission-catalog` | ROLE READ: groups, permissions (`grantable`, `maxScope`), scopes |
| GET | `/role/templates` | ROLE READ |
| POST | `/role/templates/{code}/apply` | ROLE CREATE: creates a role from the template |
| POST/PUT | `/role` (PUT body carries `rolesId`) with `permissionIds` and `permissionScopes {permissionId: scope}` | ROLE CREATE / UPDATE |

Staff documents are stored in S3 under `staff-docs/{staffId}/` (jpg, png, webp, pdf, max 10 MB).
