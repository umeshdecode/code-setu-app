package com.cargosetu.hr;

/**
 * How far a permission reaches inside the company. Ordered from narrow to wide, so the wider of
 * two scopes is the one with the higher ordinal.
 */
public enum AccessScope {
    /** Records the person created or that belong to them. */
    OWN,
    /** Their own plus everyone who reports to them, at any depth. */
    TEAM,
    /** Everyone in their branch (everyone, when they have no branch). */
    BRANCH,
    /** Everyone in the company. */
    COMPANY;

    /** Parses a PERMISSION_SCOPE code; unknown or blank is COMPANY (the scope roles had before). */
    public static AccessScope parse(String code) {
        if (code == null || code.isBlank()) return COMPANY;
        try {
            return valueOf(code.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return COMPANY;
        }
    }

    public static AccessScope wider(AccessScope a, AccessScope b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.ordinal() >= b.ordinal() ? a : b;
    }

    public boolean covers(AccessScope other) {
        return other == null || ordinal() >= other.ordinal();
    }
}
