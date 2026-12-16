package com.cargosetu.hr;

import com.cargosetu.i18n.I18nService;
import com.cargosetu.i18n.Lang;
import com.cargosetu.model.OptionItem;
import com.cargosetu.model.Permission;
import com.cargosetu.repo.PermissionRepo;
import com.cargosetu.service.OptionListService;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * The permission checklist for the role editor: permissions grouped as in the PERMISSION_GROUP
 * option list (a permission joins the group with the longest matching code prefix), names in the
 * request's language, and what the current user may hand out.
 */
@Service
public class PermissionCatalogService {

    public static final String PERMISSION_GROUP = "PERMISSION_GROUP";
    public static final String PERMISSION_SCOPE = "PERMISSION_SCOPE";
    static final String OTHER = "OTHER";

    private final PermissionRepo permissionRepo;
    private final OptionListService options;
    private final I18nService i18n;
    private final AccessScopeService access;

    public PermissionCatalogService(PermissionRepo permissionRepo, OptionListService options, I18nService i18n,
                                    AccessScopeService access) {
        this.permissionRepo = permissionRepo;
        this.options = options;
        this.i18n = i18n;
        this.access = access;
    }

    public Map<String, Object> catalog() {
        String lang = Lang.current();
        boolean hindi = Lang.HI.equals(lang);
        AccessScopeService.Me me = access.me();
        List<OptionItem> groups = options.list(PERMISSION_GROUP);
        Map<String, List<String>> prefixes = new LinkedHashMap<>();
        for (OptionItem g : groups) {
            List<String> list = new ArrayList<>();
            for (JsonNode n : OptionListService.parseMeta(g).path("prefixes")) list.add(n.asText());
            prefixes.put(g.getCode(), list);
        }
        Map<String, List<Map<String, Object>>> byGroup = new LinkedHashMap<>();
        for (Permission p : permissionRepo.findAllByIsDeletedIsFalseAndIsActiveIsTrue()) {
            if (p.getCode() == null || p.getCode().contains("_SELF_")) continue;
            if (p.isSuperadminOnlyPermission() && !me.superAdmin()) continue;
            AccessScope mine = access.scopeOf(p.getCode());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.getId());
            m.put("code", p.getCode());
            m.put("label", hindi && p.getLabelHi() != null ? p.getLabelHi() : p.getName());
            m.put("description", p.getDescription());
            m.put("grantable", mine != null);
            m.put("maxScope", mine == null ? null : mine.name());
            byGroup.computeIfAbsent(groupOf(p.getCode(), prefixes), k -> new ArrayList<>()).add(m);
        }
        List<Map<String, Object>> outGroups = new ArrayList<>();
        for (OptionItem g : groups) {
            List<Map<String, Object>> perms = byGroup.remove(g.getCode());
            if (perms == null || perms.isEmpty()) continue;
            perms.sort(Comparator.comparing(x -> String.valueOf(x.get("code"))));
            Map<String, Object> gm = new LinkedHashMap<>();
            gm.put("code", g.getCode());
            gm.put("label", i18n.optionLabel(g, lang));
            gm.put("icon", g.getIcon());
            gm.put("permissions", perms);
            outGroups.add(gm);
        }
        // Groups missing from the option list still show, under their code.
        byGroup.forEach((code, perms) -> {
            Map<String, Object> gm = new LinkedHashMap<>();
            gm.put("code", code);
            gm.put("label", code);
            gm.put("icon", null);
            gm.put("permissions", perms);
            outGroups.add(gm);
        });
        List<Map<String, Object>> scopes = new ArrayList<>();
        for (OptionItem s : options.list(PERMISSION_SCOPE)) {
            Map<String, Object> sm = new LinkedHashMap<>();
            sm.put("code", s.getCode());
            sm.put("label", i18n.optionLabel(s, lang));
            sm.put("description", i18n.optionDescription(s, lang));
            scopes.add(sm);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("groups", outGroups);
        out.put("scopes", scopes);
        return out;
    }

    /** Group whose longest prefix matches the code ("SHIFT_INVENTORY_READ" -> the group listing SHIFT_INVENTORY). */
    static String groupOf(String code, Map<String, List<String>> prefixes) {
        String best = OTHER;
        int bestLen = -1;
        for (Map.Entry<String, List<String>> e : prefixes.entrySet()) {
            for (String prefix : e.getValue()) {
                if ((code.equals(prefix) || code.startsWith(prefix + "_")) && prefix.length() > bestLen) {
                    best = e.getKey();
                    bestLen = prefix.length();
                }
            }
        }
        return best;
    }
}
