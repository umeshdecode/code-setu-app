package com.cargosetu.leave;

import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.handler.ForbiddenAccessException;
import com.cargosetu.hr.AccessScopeService;
import com.cargosetu.i18n.I18nService;
import com.cargosetu.i18n.Lang;
import com.cargosetu.model.OptionItem;
import com.cargosetu.model.Staff;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.CommonStatusCode;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

/**
 * Company leave types: seeded from the LEAVE_TYPE_DEFAULT option list when a company is made
 * (and for older companies at start), then changed by whoever holds LEAVE_CONFIG.
 */
@Service
public class LeaveSetupService {

    public static final String PERM_READ = "LEAVE_READ";
    public static final String PERM_APPROVE = "LEAVE_APPROVE";
    public static final String PERM_CONFIG = "LEAVE_CONFIG";
    public static final String TYPE_DEFAULTS = "LEAVE_TYPE_DEFAULT";
    public static final String ACCRUAL = "LEAVE_ACCRUAL";
    public static final String DAY_PART = "LEAVE_DAY_PART";
    public static final String GENDER = "GENDER";
    public static final String EMPLOYMENT_TYPE = "EMPLOYMENT_TYPE";

    private final LeaveTypeRepository types;
    private final AccessScopeService access;
    private final OptionListService options;
    private final I18nService i18n;

    public LeaveSetupService(LeaveTypeRepository types, AccessScopeService access, OptionListService options, I18nService i18n) {
        this.types = types;
        this.access = access;
        this.options = options;
        this.i18n = i18n;
    }

    static CustomValidationException invalid(String message) {
        return new CustomValidationException(CommonStatusCode.VALIDATION_ERROR, message);
    }

    static CustomValidationException notFound(String message) {
        return new CustomValidationException(CommonStatusCode.NOT_FOUND, message);
    }

    static ForbiddenAccessException forbidden() {
        return new ForbiddenAccessException(CommonStatusCode.MSG_FORBIDDEN);
    }

    Integer myCompany() {
        Integer companyId = access.me().companyId();
        if (companyId == null) throw invalid("Set up your company first");
        return companyId;
    }

    // ── Seeding ─────────────────────────────────────────────────────

    /** Adds every default leave type the company does not have yet (a type is never deleted, only switched off). */
    @Transactional
    public void seedCompany(Integer companyId) {
        if (companyId == null) return;
        LocalDateTime now = LocalDateTime.now();
        for (OptionItem o : options.list(TYPE_DEFAULTS)) {
            if (types.existsByCompanyIdAndCode(companyId, o.getCode())) continue;
            JsonNode m = OptionListService.parseMeta(o);
            LeaveType t = new LeaveType();
            t.setCompanyId(companyId);
            t.setCode(o.getCode());
            t.setName(o.getLabel());
            t.setShortName(text(m, "short"));
            t.setPaid(m.path("paid").asBoolean(true));
            t.setUnlimited(m.path("unlimited").asBoolean(false));
            t.setCompOff(m.path("compOff").asBoolean(false));
            t.setAccrual(m.path("accrual").asText(LeaveRules.NONE));
            t.setQuotaPerYear(m.path("quota").asDouble(0));
            t.setDaysWorkedPerLeave(m.has("daysWorkedPerLeave") ? m.path("daysWorkedPerLeave").asInt() : null);
            t.setCarryForwardMax(m.path("carryForwardMax").asDouble(0));
            t.setEncashable(m.path("encashable").asBoolean(false));
            t.setHalfDayAllowed(m.path("halfDay").asBoolean(true));
            t.setDocAfterDays(m.has("docAfterDays") ? m.path("docAfterDays").asInt() : null);
            t.setGender(text(m, "gender"));
            t.setEmploymentTypes(text(m, "employmentTypes"));
            t.setCountOffDays(m.path("countOffDays").asBoolean(false));
            t.setValidityDays(m.has("validityDays") ? m.path("validityDays").asInt() : null);
            t.setColor(text(m, "color"));
            t.setSortOrder(o.getSortOrder() == null ? 0 : o.getSortOrder());
            t.setIsActive(true);
            t.setCreatedAt(now);
            t.setUpdatedAt(now);
            types.save(t);
        }
    }

    private static String text(JsonNode m, String key) {
        String v = m.path(key).asText(null);
        return v == null || v.isBlank() ? null : v;
    }

    // ── Reading ─────────────────────────────────────────────────────

    public List<LeaveType> companyTypes(Integer companyId) {
        return types.findByCompanyIdOrderBySortOrderAscLeaveTypeIdAsc(companyId);
    }

    public LeaveType type(Long id, Integer companyId) {
        LeaveType t = types.findById(id).orElseThrow(() -> notFound("Leave type not found"));
        if (!Objects.equals(t.getCompanyId(), companyId)) throw notFound("Leave type not found");
        return t;
    }

    /** The company's active comp off type, if comp off is on. */
    public Optional<LeaveType> compOffType(Integer companyId) {
        return companyTypes(companyId).stream()
                .filter(t -> Boolean.TRUE.equals(t.getCompOff()) && Boolean.TRUE.equals(t.getIsActive())).findFirst();
    }

    /** Name in the reader's language: seeded types keep the option list's Hindi name until renamed. */
    public String nameOf(LeaveType t, String lang) {
        Optional<OptionItem> o = options.find(TYPE_DEFAULTS, t.getCode());
        if (o.isPresent() && o.get().getLabel().equalsIgnoreCase(t.getName())) return i18n.optionLabel(o.get(), lang);
        return t.getName();
    }

    public String shortOf(LeaveType t) {
        if (t.getShortName() != null && !t.getShortName().isBlank()) return t.getShortName();
        String n = t.getName() == null ? "L" : t.getName().trim();
        return n.isEmpty() ? "L" : n.substring(0, 1).toUpperCase();
    }

    /** Whether this person may take the type (gender and employment type rules). */
    public static boolean eligible(LeaveType t, Staff s) {
        if (!Boolean.TRUE.equals(t.getIsActive())) return false;
        if (t.getGender() != null && !t.getGender().isBlank() && !t.getGender().equalsIgnoreCase(String.valueOf(s.getGender()))) {
            return false;
        }
        if (t.getEmploymentTypes() != null && !t.getEmploymentTypes().isBlank()) {
            Set<String> allowed = new HashSet<>();
            for (String p : t.getEmploymentTypes().split(",")) if (!p.isBlank()) allowed.add(p.trim().toUpperCase());
            if (!allowed.isEmpty() && (s.getEmploymentType() == null || !allowed.contains(s.getEmploymentType().toUpperCase()))) {
                return false;
            }
        }
        return true;
    }

    public Map<String, Object> typeView(LeaveType t, String lang) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("leaveTypeId", t.getLeaveTypeId());
        m.put("code", t.getCode());
        m.put("name", nameOf(t, lang));
        m.put("rawName", t.getName());
        m.put("short", shortOf(t));
        m.put("color", t.getColor());
        m.put("paid", Boolean.TRUE.equals(t.getPaid()));
        m.put("unlimited", Boolean.TRUE.equals(t.getUnlimited()));
        m.put("compOff", Boolean.TRUE.equals(t.getCompOff()));
        m.put("accrual", t.getAccrual());
        m.put("accrualLabel", options.find(ACCRUAL, t.getAccrual()).map(o -> i18n.optionLabel(o, lang)).orElse(t.getAccrual()));
        m.put("quotaPerYear", t.getQuotaPerYear());
        m.put("daysWorkedPerLeave", t.getDaysWorkedPerLeave());
        m.put("carryForwardMax", t.getCarryForwardMax());
        m.put("encashable", Boolean.TRUE.equals(t.getEncashable()));
        m.put("halfDayAllowed", !Boolean.FALSE.equals(t.getHalfDayAllowed()));
        m.put("docAfterDays", t.getDocAfterDays());
        m.put("gender", t.getGender());
        m.put("employmentTypes", t.getEmploymentTypes() == null || t.getEmploymentTypes().isBlank() ? List.of()
                : Arrays.stream(t.getEmploymentTypes().split(",")).map(String::trim).filter(x -> !x.isEmpty()).toList());
        m.put("countOffDays", Boolean.TRUE.equals(t.getCountOffDays()));
        m.put("validityDays", t.getValidityDays());
        m.put("active", Boolean.TRUE.equals(t.getIsActive()));
        return m;
    }

    /** All the company's types for the settings screen (everyone may read; only LEAVE_CONFIG may change). */
    @Transactional(readOnly = true)
    public Map<String, Object> list() {
        Integer companyId = myCompany();
        String lang = Lang.current();
        boolean canEdit = access.holds(PERM_CONFIG);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("types", companyTypes(companyId).stream()
                .filter(t -> canEdit || Boolean.TRUE.equals(t.getIsActive()))
                .map(t -> typeView(t, lang)).toList());
        m.put("canEdit", canEdit);
        return m;
    }

    // ── Changing ────────────────────────────────────────────────────

    public record TypeRequest(String name, String shortName, Boolean paid, Boolean unlimited, String accrual,
                              Double quotaPerYear, Integer daysWorkedPerLeave, Double carryForwardMax, Boolean encashable,
                              Boolean halfDayAllowed, Integer docAfterDays, String gender, List<String> employmentTypes,
                              Boolean countOffDays, Integer validityDays, String color, Boolean active) {}

    @Transactional
    public Map<String, Object> save(Long leaveTypeId, TypeRequest r) {
        if (!access.holds(PERM_CONFIG)) throw forbidden();
        Integer companyId = myCompany();
        LeaveType t;
        if (leaveTypeId == null) {
            t = new LeaveType();
            t.setCompanyId(companyId);
            t.setCode(nextCustomCode(companyId));
            t.setCreatedAt(LocalDateTime.now());
            t.setSortOrder(100 + companyTypes(companyId).size());
            t.setAccrual(LeaveRules.YEARLY);
            t.setCompOff(false);
        } else {
            t = type(leaveTypeId, companyId);
        }
        if (r.name() != null) {
            String n = r.name().trim();
            if (n.isEmpty()) throw invalid("Enter the leave type name");
            if (n.length() > 100) throw invalid("Name is too long");
            t.setName(n);
        }
        if (t.getName() == null) throw invalid("Enter the leave type name");
        if (r.shortName() != null) {
            String sn = r.shortName().trim();
            if (sn.length() > 10) throw invalid("Short name can have at most 10 letters");
            t.setShortName(sn.isEmpty() ? null : sn.toUpperCase());
        }
        if (r.paid() != null) t.setPaid(r.paid());
        if (r.unlimited() != null) t.setUnlimited(r.unlimited());
        if (r.accrual() != null) {
            String a = r.accrual().trim().toUpperCase();
            if (!options.isValid(ACCRUAL, a)) throw invalid("Choose how leave is added");
            t.setAccrual(a);
        }
        if (Boolean.TRUE.equals(t.getCompOff())) t.setAccrual(LeaveRules.NONE);
        if (r.quotaPerYear() != null) {
            if (r.quotaPerYear() < 0 || r.quotaPerYear() > 366) throw invalid("Days in a year must be between 0 and 366");
            t.setQuotaPerYear(LeaveRules.halfDown(r.quotaPerYear()));
        }
        if (r.daysWorkedPerLeave() != null) {
            if (r.daysWorkedPerLeave() < 1 || r.daysWorkedPerLeave() > 365) throw invalid("Days worked for 1 leave must be between 1 and 365");
            t.setDaysWorkedPerLeave(r.daysWorkedPerLeave());
        }
        if (LeaveRules.PER_DAYS_WORKED.equals(t.getAccrual()) && t.getDaysWorkedPerLeave() == null) t.setDaysWorkedPerLeave(20);
        if (r.carryForwardMax() != null) {
            if (r.carryForwardMax() < 0 || r.carryForwardMax() > 366) throw invalid("Carry forward must be between 0 and 366 days");
            t.setCarryForwardMax(LeaveRules.halfDown(r.carryForwardMax()));
        }
        if (r.encashable() != null) t.setEncashable(r.encashable());
        if (r.halfDayAllowed() != null) t.setHalfDayAllowed(r.halfDayAllowed());
        if (r.docAfterDays() != null) {
            if (r.docAfterDays() < 0) throw invalid("Document rule must be 0 or more days");
            t.setDocAfterDays(r.docAfterDays() == 0 ? null : r.docAfterDays());
        }
        if (r.gender() != null) {
            String g = r.gender().trim().toUpperCase();
            if (!g.isEmpty() && !options.isValid(GENDER, g)) throw invalid("Choose a valid gender");
            t.setGender(g.isEmpty() ? null : g);
        }
        if (r.employmentTypes() != null) {
            List<String> list = new ArrayList<>();
            for (String e : r.employmentTypes()) {
                if (e == null || e.isBlank()) continue;
                String c = e.trim().toUpperCase();
                if (!options.isValid(EMPLOYMENT_TYPE, c)) throw invalid("Choose a valid employment type");
                if (!list.contains(c)) list.add(c);
            }
            t.setEmploymentTypes(list.isEmpty() ? null : String.join(",", list));
        }
        if (r.countOffDays() != null) t.setCountOffDays(r.countOffDays());
        if (r.validityDays() != null) {
            if (r.validityDays() < 1 || r.validityDays() > 730) throw invalid("Valid for must be between 1 and 730 days");
            t.setValidityDays(r.validityDays());
        }
        if (Boolean.TRUE.equals(t.getCompOff()) && t.getValidityDays() == null) t.setValidityDays(60);
        if (r.color() != null) {
            String c = r.color().trim();
            if (!c.isEmpty() && !c.matches("#[0-9A-Fa-f]{6}")) throw invalid("Choose a valid colour");
            t.setColor(c.isEmpty() ? null : c.toUpperCase());
        }
        if (r.active() != null) t.setIsActive(r.active());
        if (!Boolean.TRUE.equals(t.getPaid())) t.setUnlimited(true);
        t.setUpdatedAt(LocalDateTime.now());
        return typeView(types.save(t), Lang.current());
    }

    private String nextCustomCode(Integer companyId) {
        int n = 1;
        while (types.existsByCompanyIdAndCode(companyId, "CUSTOM_" + n)) n++;
        return "CUSTOM_" + n;
    }
}
