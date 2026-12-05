package com.cargosetu.controller;

import com.cargosetu.model.OptionItem;
import com.cargosetu.repo.OptionItemRepository;
import com.cargosetu.service.OptionCatalog;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Dropdown/option lists served from {@code tblm_option_list}.
 * Apps: GET /api/v2/cargosetu/options/{listCode} or ?lists=A,B.
 * Admin: /api/admin/options (SUPERADMIN) to add, edit or deactivate options without a release.
 */
@RestController
@RequiredArgsConstructor
public class OptionListController {

    private static final Pattern CODE = Pattern.compile("^[A-Z0-9_#-]{1,50}$");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final OptionListService optionListService;
    private final OptionCatalog optionCatalog;
    private final OptionItemRepository repository;

    @GetMapping("/api/v2/cargosetu/options/{listCode}")
    public ResponseEntity<GenericDataDTO> getList(@PathVariable String listCode) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (OptionItem o : optionListService.list(listCode.toUpperCase())) {
            rows.add(OptionListService.view(o));
        }
        GenericDataDTO response = ok("Options fetched");
        response.setDataList(rows);
        return ResponseEntity.ok(response);
    }

    /** Several lists in one call: ?lists=BUSINESS_TYPE,GST_REG_TYPE → {"BUSINESS_TYPE":[...], ...}. */
    @GetMapping("/api/v2/cargosetu/options")
    public ResponseEntity<GenericDataDTO> getLists(@RequestParam("lists") List<String> lists) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String code : lists) {
            String listCode = code.trim().toUpperCase();
            List<Map<String, Object>> rows = new ArrayList<>();
            for (OptionItem o : optionListService.list(listCode)) {
                rows.add(OptionListService.view(o));
            }
            result.put(listCode, rows);
        }
        GenericDataDTO response = ok("Options fetched");
        response.setData(result);
        return ResponseEntity.ok(response);
    }

    // ── Admin ───────────────────────────────────────────────────────

    @GetMapping("/api/admin/options/{listCode}")
    public ResponseEntity<GenericDataDTO> adminList(@PathVariable String listCode) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (OptionItem o : repository.findByListCodeOrderBySortOrderAscLabelAsc(listCode.toUpperCase())) {
            Map<String, Object> v = OptionListService.view(o);
            v.put("id", o.getId());
            rows.add(v);
        }
        GenericDataDTO response = ok("Options fetched");
        response.setDataList(rows);
        return ResponseEntity.ok(response);
    }

    @PostMapping("/api/admin/options")
    public ResponseEntity<GenericDataDTO> create(@RequestBody OptionItem body) {
        body.setId(null);
        body.setListCode(body.getListCode() == null ? null : body.getListCode().trim().toUpperCase());
        body.setCode(body.getCode() == null ? null : body.getCode().trim().toUpperCase());
        String error = validate(body);
        if (error == null && repository.existsByListCodeAndCode(body.getListCode(), body.getCode())) {
            error = "Option " + body.getCode() + " already exists in " + body.getListCode();
        }
        if (error != null) return badRequest(error);
        applyDefaults(body);
        GenericDataDTO response = ok("Option created");
        response.setData(OptionListService.view(optionCatalog.save(body)));
        return ResponseEntity.ok(response);
    }

    /** Edits label, description, icon, order, default/active flags and meta. List and code can't change. */
    @PutMapping("/api/admin/options/{id}")
    public ResponseEntity<GenericDataDTO> update(@PathVariable Long id, @RequestBody OptionItem body) {
        OptionItem existing = repository.findById(id).orElse(null);
        if (existing == null) return badRequest("Option not found");
        if (body.getLabel() != null) existing.setLabel(body.getLabel().trim());
        if (body.getDescription() != null) existing.setDescription(body.getDescription());
        if (body.getIcon() != null) existing.setIcon(body.getIcon());
        if (body.getSortOrder() != null) existing.setSortOrder(body.getSortOrder());
        if (body.getIsDefault() != null) existing.setIsDefault(body.getIsDefault());
        if (body.getIsActive() != null) existing.setIsActive(body.getIsActive());
        if (body.getMetaJson() != null) existing.setMetaJson(body.getMetaJson().isBlank() ? null : body.getMetaJson());
        String error = validate(existing);
        if (error != null) return badRequest(error);
        GenericDataDTO response = ok("Option updated");
        response.setData(OptionListService.view(optionCatalog.save(existing)));
        return ResponseEntity.ok(response);
    }

    private static String validate(OptionItem o) {
        if (o.getListCode() == null || !CODE.matcher(o.getListCode()).matches()) {
            return "listCode must be 1-50 capital letters, digits or _";
        }
        if (o.getCode() == null || !CODE.matcher(o.getCode()).matches()) {
            return "code must be 1-50 capital letters, digits, _, - or #";
        }
        if (o.getLabel() == null || o.getLabel().isBlank() || o.getLabel().length() > 150) {
            return "label is required (max 150 characters)";
        }
        if (o.getMetaJson() != null && !o.getMetaJson().isBlank()) {
            try {
                MAPPER.readTree(o.getMetaJson());
            } catch (Exception e) {
                return "metaJson is not valid JSON";
            }
        }
        return null;
    }

    private static void applyDefaults(OptionItem o) {
        if (o.getSortOrder() == null) o.setSortOrder(0);
        if (o.getIsDefault() == null) o.setIsDefault(false);
        if (o.getIsActive() == null) o.setIsActive(true);
        if (o.getMetaJson() != null && o.getMetaJson().isBlank()) o.setMetaJson(null);
    }

    private static GenericDataDTO ok(String message) {
        GenericDataDTO response = new GenericDataDTO();
        response.setResponseCode(CommonStatusCode.SUCCESS);
        response.setResponseMessege(message);
        return response;
    }

    private static ResponseEntity<GenericDataDTO> badRequest(String message) {
        GenericDataDTO response = new GenericDataDTO();
        response.setResponseCode(400);
        response.setResponseMessege(message);
        return ResponseEntity.badRequest().body(response);
    }
}
