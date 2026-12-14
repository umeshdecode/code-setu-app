package com.cargosetu.utils;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.handler.ForbiddenAccessException;

public final class SecurityUtils {

    private SecurityUtils() {}

    /**
     * Returns the currently authenticated user, or throws if there is none.
     */
    public static LoggedInUser getAuthenticatedUser() {
        LoggedInUser user = ApplicationUtils.getCurrentUser();
        if (user == null || user.getStaffId() == null) {
            throw new ForbiddenAccessException(CommonStatusCode.MSG_UNAUTHORIZED);
        }
        return user;
    }

    /**
     * Ensures the given staffId belongs to the currently authenticated user,
     * or that user is a company admin of the SAME company that owns the record
     * (recordCompanyId). Use this on any endpoint that takes a staffId so one
     * staff member can't fetch another staff member's data, and so a company
     * admin can't reach into another company's records by id.
     */
    public static void verifyStaffAccess(Long requestedStaffId, Integer recordCompanyId) {
        LoggedInUser currentUser = getAuthenticatedUser();

        if (currentUser.getStaffId().equals(requestedStaffId)) {
            return;
        }

        boolean isAdmin = currentUser.getRoles() != null
                && currentUser.getRoles().contains(CommonConstants.RolesConstants.COMPANY_ADMIN);
        boolean sameCompany = recordCompanyId != null
                && recordCompanyId.equals(currentUser.getCompanyId());

        if (!(isAdmin && sameCompany)) {
            throw new ForbiddenAccessException(CommonStatusCode.MSG_FORBIDDEN);
        }
    }

    /**
     * Ensures the currently authenticated user belongs to the given company.
     * Use this for records shared/collaborated on by every staff member of a
     * company (e.g. shiftings, documents), where staffId is an audit field
     * rather than an access gate. Staff ID 1 is this codebase's existing
     * superadmin convention (see ShiftingService) and bypasses the check.
     */
    public static void verifyCompanyAccess(Integer recordCompanyId) {
        LoggedInUser currentUser = getAuthenticatedUser();

        if (currentUser.getStaffId().equals(1L)) {
            return;
        }

        boolean sameCompany = recordCompanyId != null
                && recordCompanyId.equals(currentUser.getCompanyId());

        if (!sameCompany) {
            throw new ForbiddenAccessException(CommonStatusCode.MSG_FORBIDDEN);
        }
    }

    /**
     * Overload of {@link #verifyCompanyAccess(Integer)} for entities whose
     * companyId column is typed as Long rather than Integer.
     */
    public static void verifyCompanyAccess(Long recordCompanyId) {
        verifyCompanyAccess(recordCompanyId == null ? null : recordCompanyId.intValue());
    }
}
