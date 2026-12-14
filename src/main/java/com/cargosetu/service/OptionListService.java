package com.cargosetu.service;

import com.cargosetu.model.OptionItem;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Reads configurable option lists ({@code tblm_option_list}) and the rules stored
 * in their meta JSON. All dropdown values (business types, GST registration types,
 * GTA tax modes, document types, brand colours, states) come from here.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class OptionListService {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final OptionCatalog catalog;

    public List<OptionItem> list(String listCode) {
        return catalog.activeList(listCode);
    }

    public Optional<OptionItem> find(String listCode, String code) {
        if (code == null) return Optional.empty();
        return list(listCode).stream().filter(o -> o.getCode().equals(code)).findFirst();
    }

    /** The option's label, or the code itself when the option is unknown; null for a null code. */
    public String labelOf(String listCode, String code) {
        if (code == null) return null;
        return find(listCode, code).map(OptionItem::getLabel).orElse(code);
    }

    public boolean isValid(String listCode, String code) {
        return find(listCode, code).isPresent();
    }

    /** Code of the option flagged as default, else the first active one, else null. */
    public String defaultCode(String listCode) {
        List<OptionItem> items = list(listCode);
        return items.stream().filter(o -> Boolean.TRUE.equals(o.getIsDefault())).findFirst()
                .or(() -> items.stream().findFirst())
                .map(OptionItem::getCode)
                .orElse(null);
    }

    public JsonNode meta(String listCode, String code) {
        return find(listCode, code).map(OptionListService::parseMeta).orElse(NullNode.getInstance());
    }

    public static JsonNode parseMeta(OptionItem item) {
        if (item.getMetaJson() == null || item.getMetaJson().isBlank()) return NullNode.getInstance();
        try {
            return MAPPER.readTree(item.getMetaJson());
        } catch (Exception e) {
            log.warn("Bad meta_json on option {}/{}: {}", item.getListCode(), item.getCode(), e.getMessage());
            return NullNode.getInstance();
        }
    }

    /** Option as a plain map for API responses, with meta parsed into an object. */
    public static Map<String, Object> view(OptionItem o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", o.getCode());
        m.put("label", o.getLabel());
        m.put("description", o.getDescription());
        m.put("icon", o.getIcon());
        m.put("sortOrder", o.getSortOrder());
        m.put("isDefault", Boolean.TRUE.equals(o.getIsDefault()));
        m.put("isActive", Boolean.TRUE.equals(o.getIsActive()));
        JsonNode meta = parseMeta(o);
        m.put("meta", meta.isNull() ? null : MAPPER.convertValue(meta, Map.class));
        return m;
    }

    // ── Business type rules ─────────────────────────────────────────

    /** Modules a business type enables, from its meta {"modules":[...]}. */
    public List<String> modulesFor(String businessType) {
        List<String> modules = new ArrayList<>();
        JsonNode node = meta(OptionLists.BUSINESS_TYPE, businessType).path("modules");
        node.forEach(n -> modules.add(n.asText()));
        return modules;
    }

    /** True when the business carries freight as a GTA (meta {"gta":true}), so a GTA tax mode applies. */
    public boolean isGtaBusiness(String businessType) {
        return meta(OptionLists.BUSINESS_TYPE, businessType).path("gta").asBoolean(false);
    }

    /** False for registration types with meta {"requiresGstin":false}. */
    public boolean requiresGstin(String gstRegType) {
        return meta(OptionLists.GST_REG_TYPE, gstRegType).path("requiresGstin").asBoolean(true);
    }

    /** Document types to number for a business type: those whose meta "module" the business has. */
    public List<OptionItem> documentTypesFor(String businessType) {
        List<String> modules = modulesFor(businessType);
        List<OptionItem> result = new ArrayList<>();
        for (OptionItem d : list(OptionLists.DOCUMENT_TYPE)) {
            String module = parseMeta(d).path("module").asText(null);
            if (module == null || modules.contains(module)) {
                result.add(d);
            }
        }
        return result;
    }

    /** The DOCUMENT_TYPE option used for customer codes (meta {"customerCode":true}). */
    public String customerCodeDocType() {
        return list(OptionLists.DOCUMENT_TYPE).stream()
                .filter(o -> parseMeta(o).path("customerCode").asBoolean(false))
                .map(OptionItem::getCode)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("No DOCUMENT_TYPE option marked customerCode"));
    }

    public String documentPrefix(String docType) {
        return meta(OptionLists.DOCUMENT_TYPE, docType).path("prefix").asText(docType);
    }

    // ── Indian states (GST state codes) ─────────────────────────────

    /** State code from the first two characters of a GSTIN, or null if not a known state. */
    public String stateCodeFromGstin(String gstin) {
        if (gstin == null || gstin.length() < 2) return null;
        String code = gstin.substring(0, 2);
        return isValid(OptionLists.INDIAN_STATE, code) ? code : null;
    }

    /** State code from a state name or one of its aliases (meta {"aliases":[...]}). */
    public String stateCodeFromName(String state) {
        if (state == null || state.isBlank()) return null;
        String wanted = normalize(state);
        for (OptionItem s : list(OptionLists.INDIAN_STATE)) {
            if (normalize(s.getLabel()).equals(wanted)) return s.getCode();
            for (JsonNode alias : parseMeta(s).path("aliases")) {
                if (normalize(alias.asText()).equals(wanted)) return s.getCode();
            }
        }
        return null;
    }

    public String stateName(String code) {
        return find(OptionLists.INDIAN_STATE, code).map(OptionItem::getLabel).orElse(code);
    }

    private static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace("&", "and").replaceAll("[^a-z]", "");
    }
}
