package com.cargosetu.hr;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Equivalent spellings of one permission. Older seeds used X_UPDATE_DELETE for both update and
 * delete, and some modules say READ where others say VIEW; X_ALL grants every action of X.
 */
public final class PermissionCodes {

    private PermissionCodes() {}

    /** Codes that each satisfy {@code code} (itself first). */
    public static Set<String> satisfying(String code) {
        Set<String> out = new LinkedHashSet<>();
        if (code == null || code.isBlank()) return out;
        String c = code.trim().toUpperCase();
        if (c.startsWith("PERM_")) c = c.substring(5);
        out.add(c);
        int cut = c.lastIndexOf('_');
        if (cut <= 0) return out;
        String module = c.substring(0, cut);
        String action = c.substring(cut + 1);
        if (c.endsWith("_UPDATE_DELETE")) return out;
        if ("UPDATE".equals(action) || "DELETE".equals(action)) out.add(module + "_UPDATE_DELETE");
        if ("READ".equals(action)) out.add(module + "_VIEW");
        if ("VIEW".equals(action)) out.add(module + "_READ");
        out.add(module + "_ALL");
        return out;
    }

    /** True when a code ends a pattern: exact, or a prefix match for patterns ending in '*'. */
    public static boolean matches(String pattern, String code) {
        if (pattern == null || code == null) return false;
        String p = pattern.trim().toUpperCase();
        String c = code.trim().toUpperCase();
        if (p.endsWith("*")) {
            // Wildcards never pull in driver self-service codes; those belong to the DRIVER role.
            return c.startsWith(p.substring(0, p.length() - 1)) && !c.contains("_SELF_");
        }
        return p.equals(c);
    }
}
