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
     * unless that user is a company admin. Use this on any endpoint that takes
     * a staffId so one staff member can't fetch another staff member's data.
     */
    public static void verifyStaffAccess(Long requestedStaffId) {
        LoggedInUser currentUser = getAuthenticatedUser();

        boolean isAdmin = currentUser.getRoles() != null
                && currentUser.getRoles().contains(CommonConstants.RolesConstants.COMPANY_ADMIN);
        boolean isSelf = currentUser.getStaffId().equals(requestedStaffId);

        if (!isAdmin && !isSelf) {
            throw new ForbiddenAccessException(CommonStatusCode.MSG_FORBIDDEN);
        }
    }
}
