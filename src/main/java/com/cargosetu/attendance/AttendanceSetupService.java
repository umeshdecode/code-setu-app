package com.cargosetu.attendance;

import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.hr.AccessScopeService;
import com.cargosetu.i18n.I18nService;
import com.cargosetu.i18n.Lang;
import com.cargosetu.model.OptionItem;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.CommonStatusCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;

/**
 * Company attendance setup: the settings row, shifts and work sites. Also seeds a new company with
 * a default shift, settings and the national holidays.
 */
@Service
@Slf4j
public class AttendanceSetupService {

    public static final String PERM_SETTINGS = "ATTENDANCE_SETTINGS";
    public static final String WEEK_DAY = "WEEK_DAY";
    public static final String NATIONAL_HOLIDAY = "NATIONAL_HOLIDAY";

    private final AttendanceSettingRepository settings;
    private final ShiftRepository shifts;
    private final WorkSiteRepository sites;
    private final HolidayRepository holidays;
    private final StaffRepository staffRepository;
    private final AccessScopeService access;
    private final OptionListService options;
    private final I18nService i18n;

    public AttendanceSetupService(AttendanceSettingRepository settings, ShiftRepository shifts, WorkSiteRepository sites,
                                  HolidayRepository holidays, StaffRepository staffRepository, AccessScopeService access,
                                  OptionListService options, I18nService i18n) {
        this.settings = settings;
        this.shifts = shifts;
        this.sites = sites;
        this.holidays = holidays;
        this.staffRepository = staffRepository;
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

    private Integer myCompany() {
        Integer companyId = access.me().companyId();
        if (companyId == null) throw invalid("Set up your company first");
        return companyId;
    }

    private void requireSettings() {
        if (!access.holds(PERM_SETTINGS)) {
            throw new com.cargosetu.handler.ForbiddenAccessException(CommonStatusCode.MSG_FORBIDDEN);
        }
    }

    // ── Seeding ─────────────────────────────────────────────────────

    /** Settings row, a "General shift" and this and next year's national holidays, each only when missing. */
    @Transactional
    public void seedCompany(Integer companyId) {
        if (companyId == null) return;
        if (!settings.existsById(companyId)) {
            AttendanceSetting s = new AttendanceSetting();
            s.setCompanyId(companyId);
            s.setUpdatedAt(LocalDateTime.now());
            settings.save(s);
        }
        if (!shifts.existsByCompanyId(companyId)) {
            Shift shift = new Shift();
            shift.setCompanyId(companyId);
            shift.setName("General shift");
            shift.setStartTime(LocalTime.of(9, 30));
            shift.setEndTime(LocalTime.of(18, 30));
            shift.setWeekOffs(defaultWeekOff());
            shift.setIsDefault(true);
            shift.setCreatedAt(LocalDateTime.now());
            shift.setUpdatedAt(LocalDateTime.now());
            shifts.save(shift);
        }
        int year = AttendanceRules.today().getYear();
        seedNationalHolidays(companyId, year);
        seedNationalHolidays(companyId, year + 1);
    }

    private String defaultWeekOff() {
        String code = options.defaultCode(WEEK_DAY);
        return code == null ? "SUN" : code;
    }

    /** National holidays from the NATIONAL_HOLIDAY option list (meta month/day), when the date is free. */
    @Transactional
    public void seedNationalHolidays(Integer companyId, int year) {
        for (OptionItem o : options.list(NATIONAL_HOLIDAY)) {
            var meta = OptionListService.parseMeta(o);
            int month = meta.path("month").asInt(0);
            int day = meta.path("day").asInt(0);
            if (month < 1 || day < 1) continue;
            LocalDate date;
            try {
                date = LocalDate.of(year, month, day);
            } catch (Exception e) {
                continue;
            }
            if (holidays.existsByCompanyIdAndHolidayDateAndIsDeletedFalse(companyId, date)) continue;
            Holiday h = new Holiday();
            h.setCompanyId(companyId);
            h.setHolidayDate(date);
            h.setName(o.getLabel());
            h.setHolidayType("NATIONAL");
            h.setCreatedAt(LocalDateTime.now());
            h.setUpdatedAt(LocalDateTime.now());
            holidays.save(h);
        }
    }

    // ── Lookups used by the attendance service ──────────────────────

    public AttendanceSetting settingsOf(Integer companyId) {
        return settings.findById(companyId).orElseGet(() -> {
            AttendanceSetting s = new AttendanceSetting();
            s.setCompanyId(companyId);
            return s;
        });
    }

    /** The staff member's own shift when active, else the company default, else the first active one. */
    public Shift shiftOf(Staff staff, List<Shift> companyShifts) {
        if (companyShifts == null) companyShifts = shifts.findByCompanyIdAndIsActiveTrueOrderByShiftIdAsc(staff.getCompanyId());
        if (staff.getShiftId() != null) {
            for (Shift s : companyShifts) if (s.getShiftId().equals(staff.getShiftId())) return s;
        }
        for (Shift s : companyShifts) if (Boolean.TRUE.equals(s.getIsDefault())) return s;
        return companyShifts.isEmpty() ? null : companyShifts.get(0);
    }

    public List<Shift> activeShifts(Integer companyId) {
        return shifts.findByCompanyIdAndIsActiveTrueOrderByShiftIdAsc(companyId);
    }

    public List<WorkSite> activeSites(Integer companyId) {
        return sites.findByCompanyIdAndIsActiveTrueOrderByNameAsc(companyId);
    }

    // ── Views ───────────────────────────────────────────────────────

    public Map<String, Object> shiftView(Shift s) {
        if (s == null) return null;
        String lang = Lang.current();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("shiftId", s.getShiftId());
        m.put("name", s.getName());
        m.put("startTime", s.getStartTime());
        m.put("endTime", s.getEndTime());
        m.put("overnight", !s.getEndTime().isAfter(s.getStartTime()));
        m.put("graceMinutes", s.getGraceMinutes());
        m.put("halfDayMinutes", s.getHalfDayMinutes());
        m.put("fullDayMinutes", s.getFullDayMinutes());
        List<String> offs = new ArrayList<>();
        List<String> offLabels = new ArrayList<>();
        for (DayOfWeek d : AttendanceRules.weekOffs(s.getWeekOffs())) {
            String code = AttendanceRules.codeOf(d);
            offs.add(code);
            offLabels.add(options.find(WEEK_DAY, code).map(o -> i18n.optionLabel(o, lang)).orElse(code));
        }
        m.put("weekOffs", offs);
        m.put("weekOffLabels", offLabels);
        m.put("isDefault", Boolean.TRUE.equals(s.getIsDefault()));
        return m;
    }

    public static Map<String, Object> siteView(WorkSite s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("siteId", s.getSiteId());
        m.put("name", s.getName());
        m.put("address", s.getAddress());
        m.put("branchId", s.getBranchId());
        m.put("latitude", s.getLatitude());
        m.put("longitude", s.getLongitude());
        m.put("radiusM", s.getRadiusM());
        return m;
    }

    private static Map<String, Object> settingView(AttendanceSetting s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("selfieRequired", Boolean.TRUE.equals(s.getSelfieRequired()));
        m.put("geofenceOn", !Boolean.FALSE.equals(s.getGeofenceOn()));
        m.put("autoCloseAfterMinutes", s.getAutoCloseAfterMinutes() == null ? 240 : s.getAutoCloseAfterMinutes());
        return m;
    }

    /** Settings, shifts and sites of the user's company (every staff member may read them). */
    @Transactional(readOnly = true)
    public Map<String, Object> setup() {
        Integer companyId = myCompany();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("settings", settingView(settingsOf(companyId)));
        m.put("shifts", activeShifts(companyId).stream().map(this::shiftView).toList());
        m.put("sites", activeSites(companyId).stream().map(AttendanceSetupService::siteView).toList());
        m.put("canEdit", access.holds(PERM_SETTINGS));
        return m;
    }

    // ── Settings ────────────────────────────────────────────────────

    public record SettingsRequest(Boolean selfieRequired, Boolean geofenceOn, Integer autoCloseAfterMinutes) {}

    @Transactional
    public Map<String, Object> saveSettings(SettingsRequest r) {
        requireSettings();
        Integer companyId = myCompany();
        AttendanceSetting s = settingsOf(companyId);
        if (r.selfieRequired() != null) s.setSelfieRequired(r.selfieRequired());
        if (r.geofenceOn() != null) s.setGeofenceOn(r.geofenceOn());
        if (r.autoCloseAfterMinutes() != null) {
            if (r.autoCloseAfterMinutes() < 0 || r.autoCloseAfterMinutes() > 720) {
                throw invalid("Auto punch-out must be between 0 and 720 minutes after the shift");
            }
            s.setAutoCloseAfterMinutes(r.autoCloseAfterMinutes());
        }
        s.setUpdatedBy(access.me().staffId());
        s.setUpdatedAt(LocalDateTime.now());
        settings.save(s);
        return setup();
    }

    // ── Shifts ──────────────────────────────────────────────────────

    public record ShiftRequest(String name, LocalTime startTime, LocalTime endTime, Integer graceMinutes,
                               Integer halfDayMinutes, Integer fullDayMinutes, List<String> weekOffs, Boolean isDefault) {}

    @Transactional
    public Map<String, Object> saveShift(Long shiftId, ShiftRequest r) {
        requireSettings();
        Integer companyId = myCompany();
        Shift s;
        if (shiftId == null) {
            s = new Shift();
            s.setCompanyId(companyId);
            s.setCreatedAt(LocalDateTime.now());
        } else {
            s = shifts.findById(shiftId).filter(x -> companyId.equals(x.getCompanyId()) && Boolean.TRUE.equals(x.getIsActive()))
                    .orElseThrow(() -> notFound("Shift not found"));
        }
        if (r.name() == null || r.name().isBlank()) throw invalid("Enter the shift name");
        if (r.startTime() == null || r.endTime() == null) throw invalid("Enter the shift start and end time");
        if (r.startTime().equals(r.endTime())) throw invalid("Shift start and end cannot be the same");
        int grace = r.graceMinutes() == null ? 15 : r.graceMinutes();
        int half = r.halfDayMinutes() == null ? 240 : r.halfDayMinutes();
        int full = r.fullDayMinutes() == null ? 480 : r.fullDayMinutes();
        if (grace < 0 || grace > 180) throw invalid("Grace time must be between 0 and 180 minutes");
        if (half < 0 || full <= 0 || half > full || full > 24 * 60) {
            throw invalid("Half day hours must be less than full day hours");
        }
        List<String> codes = new ArrayList<>();
        if (r.weekOffs() != null) {
            for (String c : r.weekOffs()) {
                String code = c == null ? "" : c.trim().toUpperCase();
                if (!options.isValid(WEEK_DAY, code)) throw invalid("Choose week offs from the list");
                if (!codes.contains(code)) codes.add(code);
            }
        }
        if (codes.size() > 3) throw invalid("A shift can have at most 3 week offs");
        s.setName(r.name().trim());
        s.setStartTime(r.startTime().withSecond(0).withNano(0));
        s.setEndTime(r.endTime().withSecond(0).withNano(0));
        s.setGraceMinutes(grace);
        s.setHalfDayMinutes(half);
        s.setFullDayMinutes(full);
        s.setWeekOffs(String.join(",", codes));
        s.setUpdatedAt(LocalDateTime.now());
        List<Shift> all = activeShifts(companyId);
        boolean makeDefault = Boolean.TRUE.equals(r.isDefault()) || all.stream().noneMatch(x -> Boolean.TRUE.equals(x.getIsDefault()));
        if (makeDefault) {
            for (Shift other : all) {
                if (Boolean.TRUE.equals(other.getIsDefault()) && !Objects.equals(other.getShiftId(), s.getShiftId())) {
                    other.setIsDefault(false);
                    shifts.save(other);
                }
            }
            s.setIsDefault(true);
        }
        shifts.save(s);
        return setup();
    }

    /** Stops a shift; its staff fall back to the default shift. The default shift cannot be removed. */
    @Transactional
    public Map<String, Object> deleteShift(Long shiftId) {
        requireSettings();
        Integer companyId = myCompany();
        Shift s = shifts.findById(shiftId).filter(x -> companyId.equals(x.getCompanyId()) && Boolean.TRUE.equals(x.getIsActive()))
                .orElseThrow(() -> notFound("Shift not found"));
        if (Boolean.TRUE.equals(s.getIsDefault())) throw invalid("Make another shift the default before removing this one");
        s.setIsActive(false);
        s.setUpdatedAt(LocalDateTime.now());
        shifts.save(s);
        for (Staff st : staffRepository.findAllByCompanyIdAndIsDeletedFalse(companyId)) {
            if (shiftId.equals(st.getShiftId())) {
                st.setShiftId(null);
                staffRepository.save(st);
            }
        }
        return setup();
    }

    // ── Work sites ──────────────────────────────────────────────────

    public record SiteRequest(String name, String address, Long branchId, Double latitude, Double longitude, Integer radiusM) {}

    @Transactional
    public Map<String, Object> saveSite(Long siteId, SiteRequest r) {
        requireSettings();
        Integer companyId = myCompany();
        WorkSite s;
        if (siteId == null) {
            s = new WorkSite();
            s.setCompanyId(companyId);
            s.setCreatedAt(LocalDateTime.now());
        } else {
            s = sites.findById(siteId).filter(x -> companyId.equals(x.getCompanyId()) && Boolean.TRUE.equals(x.getIsActive()))
                    .orElseThrow(() -> notFound("Work site not found"));
        }
        if (r.name() == null || r.name().isBlank()) throw invalid("Enter the site name");
        if (r.latitude() == null || r.longitude() == null
                || Math.abs(r.latitude()) > 90 || Math.abs(r.longitude()) > 180
                || r.latitude() == 0 && r.longitude() == 0) {
            throw invalid("Pick the site location");
        }
        int radius = r.radiusM() == null ? 200 : r.radiusM();
        if (radius < 25 || radius > 5000) throw invalid("Site radius must be between 25 and 5000 metres");
        s.setName(r.name().trim());
        s.setAddress(r.address() == null || r.address().isBlank() ? null : r.address().trim());
        s.setBranchId(r.branchId() == null || r.branchId() <= 0 ? null : r.branchId());
        s.setLatitude(r.latitude());
        s.setLongitude(r.longitude());
        s.setRadiusM(radius);
        s.setUpdatedAt(LocalDateTime.now());
        sites.save(s);
        return setup();
    }

    @Transactional
    public Map<String, Object> deleteSite(Long siteId) {
        requireSettings();
        Integer companyId = myCompany();
        WorkSite s = sites.findById(siteId).filter(x -> companyId.equals(x.getCompanyId()) && Boolean.TRUE.equals(x.getIsActive()))
                .orElseThrow(() -> notFound("Work site not found"));
        s.setIsActive(false);
        s.setUpdatedAt(LocalDateTime.now());
        sites.save(s);
        return setup();
    }
}
