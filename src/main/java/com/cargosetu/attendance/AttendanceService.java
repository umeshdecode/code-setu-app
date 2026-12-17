package com.cargosetu.attendance;

import com.cargosetu.dto.S3UploadResult;
import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.handler.ForbiddenAccessException;
import com.cargosetu.hr.AccessScopeService;
import com.cargosetu.hr.StaffJobService;
import com.cargosetu.i18n.I18nService;
import com.cargosetu.i18n.Lang;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.service.OptionListService;
import com.cargosetu.service.S3StorageService;
import com.cargosetu.service.StaffService;
import com.cargosetu.utils.CommonStatusCode;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.stream.Collectors;

import static com.cargosetu.attendance.AttendanceRules.*;
import static com.cargosetu.attendance.AttendanceSetupService.invalid;
import static com.cargosetu.attendance.AttendanceSetupService.notFound;

/**
 * Punch in / out with location (and a selfie when the company wants one), the day's result,
 * my month, the manager's today board and supervisor marking for crew whose phone is off.
 * Reads never write: days without a row are worked out on the fly.
 */
@Service
@Slf4j
public class AttendanceService {

    public static final String PERM_READ = "ATTENDANCE_READ";
    public static final String PERM_MARK = "ATTENDANCE_MARK";
    public static final String STATUS_LIST = "ATTENDANCE_STATUS";
    public static final String SOURCE_LIST = "PUNCH_SOURCE";

    static final String SRC_APP = "APP";
    static final String SRC_SUPERVISOR = "SUPERVISOR";
    static final String SRC_CORRECTION = "CORRECTION";
    static final String SRC_SYSTEM = "SYSTEM";

    private static final long MAX_SELFIE_BYTES = 5L * 1024 * 1024;
    /** Offline punches older than this are refused. */
    private static final int OFFLINE_MAX_DAYS = 7;
    /** How far back a supervisor may mark. */
    private static final int MARK_MAX_DAYS = 31;

    private final AttendancePunchRepository punches;
    private final AttendanceDayRepository days;
    private final AttendanceRequestRepository requests;
    private final StaffRepository staffRepository;
    private final AttendanceSetupService setup;
    private final HolidayService holidays;
    private final AccessScopeService access;
    private final OptionListService options;
    private final I18nService i18n;
    private final S3StorageService s3;
    private final ObjectProvider<LeaveDaySource> leaveSource;

    public AttendanceService(AttendancePunchRepository punches, AttendanceDayRepository days,
                             AttendanceRequestRepository requests, StaffRepository staffRepository,
                             AttendanceSetupService setup, HolidayService holidays, AccessScopeService access,
                             OptionListService options, I18nService i18n, S3StorageService s3,
                             ObjectProvider<LeaveDaySource> leaveSource) {
        this.leaveSource = leaveSource;
        this.punches = punches;
        this.days = days;
        this.requests = requests;
        this.staffRepository = staffRepository;
        this.setup = setup;
        this.holidays = holidays;
        this.access = access;
        this.options = options;
        this.i18n = i18n;
        this.s3 = s3;
    }

    // ── Helpers ─────────────────────────────────────────────────────

    Staff staff(Long staffId) {
        return staffRepository.findByStaffIdAndIsDeleted(staffId, false)
                .orElseThrow(() -> notFound("Staff not found"));
    }

    Staff meStaff() {
        Staff s = staff(access.me().staffId());
        if (s.getCompanyId() == null) throw invalid("Set up your company first");
        return s;
    }

    /** The person themself, or someone holding {@code perm} over them. */
    void requireSelfOr(String perm, Staff target) {
        if (Objects.equals(access.me().staffId(), target.getStaffId())) return;
        access.require(perm, target.getStaffId(), target.getCompanyId());
    }

    static String nameOf(Staff s) {
        String n = ((s.getFirstName() == null ? "" : s.getFirstName()) + " " + (s.getLastName() == null ? "" : s.getLastName())).trim();
        return n.isEmpty() ? (s.getEmployeeCode() == null ? "-" : s.getEmployeeCode()) : n;
    }

    Map<String, Object> statusView(String code, String lang) {
        if (code == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("label", options.find(STATUS_LIST, code).map(o -> i18n.optionLabel(o, lang)).orElse(code));
        JsonNode meta = options.meta(STATUS_LIST, code);
        m.put("color", meta.path("color").asText(null));
        m.put("short", meta.path("short").asText(code.substring(0, 1)));
        return m;
    }

    double paidDay(String code) {
        return options.meta(STATUS_LIST, code).path("paidDay").asDouble(0);
    }

    /** Paid part of a day: a leave day pays its paid share (plus the worked half of a half-day leave). */
    double paidFor(String status, LeaveDaySource.LeaveMark leave, AttendanceDay row) {
        if (status == null) return 0;
        if (leave != null && status.equals(leave.status())) {
            if (leave.fraction() < 1) return leave.paid() + (row != null && worked(row.getStatus()) ? 0.5 : 0);
            return leave.paid();
        }
        return paidDay(status);
    }

    Map<LocalDate, LeaveDaySource.LeaveMark> leaveOf(Long staffId, LocalDate from, LocalDate to, String lang) {
        LeaveDaySource src = leaveSource.getIfAvailable();
        return src == null ? Map.of() : src.forStaff(staffId, from, to, lang);
    }

    Map<Long, LeaveDaySource.LeaveMark> leaveOn(Integer companyId, LocalDate date, String lang) {
        LeaveDaySource src = leaveSource.getIfAvailable();
        return src == null ? Map.of() : src.forCompany(companyId, date, lang);
    }

    static Map<String, Object> leaveView(LeaveDaySource.LeaveMark l) {
        if (l == null) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requestId", l.requestId());
        m.put("typeName", l.typeName());
        m.put("short", l.shortName());
        m.put("color", l.color());
        m.put("fraction", l.fraction());
        m.put("paid", l.paid());
        return m;
    }

    // ── For the leave module ────────────────────────────────────────

    /** Holidays (that give the day off) and week offs of this person between two dates. */
    @Transactional(readOnly = true)
    public Set<LocalDate> offDays(Staff s, LocalDate from, LocalDate to) {
        Set<LocalDate> out = new HashSet<>(offHolidays(s, from, to).keySet());
        ShiftRule rule = ShiftRule.of(setup.shiftOf(s, null));
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            if (rule.weekOffs().contains(d.getDayOfWeek())) out.add(d);
        }
        return out;
    }

    /** Stored day rows (punched or marked days) between two dates. */
    @Transactional(readOnly = true)
    public List<AttendanceDay> dayRows(Long staffId, LocalDate from, LocalDate to) {
        return days.findByStaffIdAndWorkDateBetweenOrderByWorkDateAsc(staffId, from, to);
    }

    /** Days worked between two dates: present / on duty count 1, half day 0.5. */
    @Transactional(readOnly = true)
    public double workedDays(Long staffId, LocalDate from, LocalDate to) {
        double n = 0;
        for (AttendanceDay d : dayRows(staffId, from, to)) {
            if (HALF_DAY.equals(d.getStatus())) n += 0.5;
            else if (worked(d.getStatus())) n += 1;
        }
        return n;
    }

    private static boolean valid(AttendancePunch p) {
        return !Boolean.TRUE.equals(p.getSuperseded()) && (IN.equals(p.getPunchType()) || OUT.equals(p.getPunchType()));
    }

    /** Holidays that give this staff member the day off, by date. */
    Map<LocalDate, Holiday> offHolidays(Staff s, LocalDate from, LocalDate to) {
        Map<LocalDate, Holiday> out = new HashMap<>();
        for (Holiday h : holidays.between(s.getCompanyId(), from, to)) {
            if (holidays.counts(h) && coversBranch(h.getBranchIds(), s.getBranchId())) out.putIfAbsent(h.getHolidayDate(), h);
        }
        return out;
    }

    /** Status of a day that has no stored row (or the stored one), or null when it shows nothing. */
    static String derivedStatus(Staff s, LocalDate date, AttendanceDay row, boolean holiday, ShiftRule rule, LocalDate today) {
        return derivedStatus(s, date, row, holiday, rule, today, null);
    }

    /**
     * Same, with approved leave: leave shows instead of absent / holiday / week off. A person who
     * worked on a full leave day shows as worked; a half-day leave always shows "Half day leave".
     */
    static String derivedStatus(Staff s, LocalDate date, AttendanceDay row, boolean holiday, ShiftRule rule, LocalDate today,
                                LeaveDaySource.LeaveMark leave) {
        if (row != null) {
            if (leave == null) return row.getStatus();
            if (leave.fraction() < 1) return leave.status();
            return worked(row.getStatus()) ? row.getStatus() : leave.status();
        }
        if (s.getJoiningDate() != null && date.isBefore(s.getJoiningDate())) return null;
        if (s.getExitDate() != null && date.isAfter(s.getExitDate())) return null;
        if (leave != null) return leave.status();
        if (holiday) return HOLIDAY;
        if (rule.weekOffs().contains(date.getDayOfWeek())) return WEEK_OFF;
        if (date.isBefore(today)) return ABSENT;
        if (date.equals(today)) return NOT_MARKED;
        return null;
    }

    Map<String, Object> punchView(AttendancePunch p, Map<Long, String> siteNames, String lang) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("punchId", p.getPunchId());
        m.put("type", p.getPunchType());
        m.put("time", p.getPunchTime());
        m.put("source", p.getSource());
        m.put("sourceLabel", options.find(SOURCE_LIST, p.getSource()).map(o -> i18n.optionLabel(o, lang)).orElse(p.getSource()));
        m.put("latitude", p.getLatitude());
        m.put("longitude", p.getLongitude());
        m.put("accuracyM", p.getAccuracyM());
        m.put("address", p.getAddress());
        m.put("siteName", p.getSiteId() == null || siteNames == null ? null : siteNames.get(p.getSiteId()));
        m.put("outsideSite", Boolean.TRUE.equals(p.getOutsideSite()));
        m.put("offline", Boolean.TRUE.equals(p.getOffline()));
        m.put("mocked", Boolean.TRUE.equals(p.getMocked()));
        m.put("hasSelfie", p.getSelfieKey() != null);
        m.put("superseded", Boolean.TRUE.equals(p.getSuperseded()));
        m.put("note", p.getNote());
        return m;
    }

    private Map<Long, String> siteNames(Integer companyId) {
        return setup.activeSites(companyId).stream().collect(Collectors.toMap(WorkSite::getSiteId, WorkSite::getName, (a, b) -> a));
    }

    // ── Punch ───────────────────────────────────────────────────────

    public record PunchRequest(String type, Double latitude, Double longitude, Double accuracy, String address,
                               String deviceTime, Boolean offline, Boolean mocked, String clientId, String note) {}

    @Transactional
    public Map<String, Object> punch(PunchRequest r, MultipartFile selfie) {
        Staff me = meStaff();
        String type = r.type() == null ? "" : r.type().trim().toUpperCase();
        if (!IN.equals(type) && !OUT.equals(type)) throw invalid("Choose punch in or punch out");
        String clientId = r.clientId() == null || r.clientId().isBlank() ? null : r.clientId().trim();
        if (clientId != null && clientId.length() > 64) throw invalid("Punch id is too long");
        if (clientId != null && punches.findFirstByStaffIdAndClientId(me.getStaffId(), clientId).isPresent()) {
            // The app retried a punch that was already saved.
            return today();
        }
        if (r.latitude() == null || r.longitude() == null
                || Math.abs(r.latitude()) > 90 || Math.abs(r.longitude()) > 180) {
            throw invalid("Turn on location to punch");
        }
        LocalDateTime now = AttendanceRules.now().withNano(0);
        boolean offline = Boolean.TRUE.equals(r.offline());
        LocalDateTime when = now;
        if (offline && r.deviceTime() != null && !r.deviceTime().isBlank()) {
            when = parseDeviceTime(r.deviceTime());
            if (when.isAfter(now.plusMinutes(5)) || when.isBefore(now.minusDays(OFFLINE_MAX_DAYS))) {
                throw invalid("The saved punch time is not valid");
            }
        }
        AttendanceSetting settings = setup.settingsOf(me.getCompanyId());
        boolean hasSelfie = selfie != null && !selfie.isEmpty();
        if (Boolean.TRUE.equals(settings.getSelfieRequired()) && !hasSelfie) throw invalid("Take a selfie to punch");

        LocalDate workDate;
        if (IN.equals(type)) {
            if (!openDays(me.getStaffId(), when.toLocalDate()).isEmpty()) throw invalid("You are already punched in");
            workDate = when.toLocalDate();
        } else {
            List<AttendanceDay> open = openDays(me.getStaffId(), when.toLocalDate());
            if (open.isEmpty()) throw invalid("You have not punched in");
            workDate = open.get(0).getWorkDate();
            LocalDateTime lastIn = lastIn(me.getStaffId(), workDate);
            if (lastIn != null && when.isBefore(lastIn)) throw invalid("Punch out time is before punch in");
        }

        AttendancePunch p = new AttendancePunch();
        p.setCompanyId(me.getCompanyId());
        p.setStaffId(me.getStaffId());
        p.setWorkDate(workDate);
        p.setPunchType(type);
        p.setPunchTime(when);
        p.setServerTime(now);
        p.setLatitude(r.latitude());
        p.setLongitude(r.longitude());
        p.setAccuracyM(r.accuracy());
        p.setAddress(trim(r.address(), 500));
        p.setSource(SRC_APP);
        p.setOffline(offline);
        p.setMocked(Boolean.TRUE.equals(r.mocked()));
        p.setClientId(clientId);
        p.setNote(trim(r.note(), 500));
        p.setCreatedBy(me.getStaffId());
        placeAtSite(p, settings);
        if (hasSelfie) p.setSelfieKey(uploadSelfie(me, selfie));
        punches.save(p);
        recompute(me, workDate);
        return today();
    }

    private static String trim(String v, int max) {
        if (v == null || v.isBlank()) return null;
        String t = v.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static LocalDateTime parseDeviceTime(String v) {
        String t = v.trim();
        try {
            return OffsetDateTime.parse(t).atZoneSameInstant(ZONE).toLocalDateTime().withNano(0);
        } catch (DateTimeParseException ignored) {
            // no offset: India time
        }
        try {
            return LocalDateTime.parse(t).withNano(0);
        } catch (DateTimeParseException e) {
            throw invalid("The saved punch time is not valid");
        }
    }

    /** Open days on {@code date} or the day before (night shifts). */
    private List<AttendanceDay> openDays(Long staffId, LocalDate date) {
        return days.findByStaffIdAndOpenInTrueAndWorkDateGreaterThanEqualOrderByWorkDateDesc(staffId, date.minusDays(1))
                .stream().filter(d -> !d.getWorkDate().isAfter(date)).toList();
    }

    private LocalDateTime lastIn(Long staffId, LocalDate workDate) {
        LocalDateTime last = null;
        for (AttendancePunch p : punches.findByStaffIdAndWorkDateOrderByPunchTimeAscPunchIdAsc(staffId, workDate)) {
            if (valid(p) && IN.equals(p.getPunchType())) last = p.getPunchTime();
        }
        return last;
    }

    /** Nearest active work site; flags the punch when it is outside every site (never blocks). */
    void placeAtSite(AttendancePunch p, AttendanceSetting settings) {
        if (p.getLatitude() == null || p.getLongitude() == null) return;
        List<WorkSite> sites = setup.activeSites(p.getCompanyId());
        if (sites.isEmpty()) return;
        WorkSite nearest = null;
        double best = Double.MAX_VALUE;
        for (WorkSite s : sites) {
            double d = distanceMetres(p.getLatitude(), p.getLongitude(), s.getLatitude(), s.getLongitude());
            if (d < best) {
                best = d;
                nearest = s;
            }
        }
        p.setSiteId(nearest.getSiteId());
        int radius = nearest.getRadiusM() == null ? 200 : nearest.getRadiusM();
        p.setOutsideSite(!Boolean.FALSE.equals(settings.getGeofenceOn()) && best > radius);
    }

    private String uploadSelfie(Staff me, MultipartFile selfie) {
        if (selfie.getSize() > MAX_SELFIE_BYTES) throw invalid("Selfie must be 5 MB or smaller");
        String ct = selfie.getContentType() == null ? "" : selfie.getContentType();
        if (!ct.isEmpty() && !ct.startsWith("image/") && !ct.equals("application/octet-stream")) {
            throw invalid("Selfie must be a photo");
        }
        try {
            S3UploadResult up = s3.uploadFile(selfie, StaffService.PROFILE_IMAGE_CONFIG_KEY, "attendance/" + me.getStaffId() + "/");
            return up.getS3Key();
        } catch (Exception e) {
            log.error("Selfie upload failed for staff {}", me.getStaffId(), e);
            throw new CustomValidationException(CommonStatusCode.INTERNAL_SERVER_ERROR, "Could not upload the selfie");
        }
    }

    /**
     * Works the day out again from its punches and saves it. A day a supervisor marked stays as
     * marked until the person punches; a locked day is never changed.
     */
    @Transactional
    public AttendanceDay recompute(Staff s, LocalDate workDate) {
        AttendanceDay row = days.findByStaffIdAndWorkDate(s.getStaffId(), workDate).orElse(null);
        if (row != null && Boolean.TRUE.equals(row.getLocked())) return row;
        List<AttendancePunch> all = punches.findByStaffIdAndWorkDateOrderByPunchTimeAscPunchIdAsc(s.getStaffId(), workDate);
        List<AttendancePunch> live = all.stream().filter(AttendanceService::valid).toList();
        if (live.isEmpty()) {
            if (row != null && !Boolean.TRUE.equals(row.getManual())) days.delete(row);
            return null;
        }
        Shift shift = setup.shiftOf(s, null);
        ShiftRule rule = ShiftRule.of(shift);
        DayResult res = compute(live.stream().map(p -> new PunchTime(p.getPunchType(), p.getPunchTime())).toList(), rule, workDate);
        boolean holiday = !offHolidays(s, workDate, workDate).isEmpty();
        boolean offDay = holiday || rule.weekOffs().contains(workDate.getDayOfWeek());
        if (row == null) {
            row = new AttendanceDay();
            row.setCompanyId(s.getCompanyId());
            row.setStaffId(s.getStaffId());
            row.setWorkDate(workDate);
        }
        String status = res.status();
        if (offDay && ABSENT.equals(status)) status = holiday ? HOLIDAY : WEEK_OFF;
        row.setStatus(status);
        row.setShiftId(shift == null ? null : shift.getShiftId());
        row.setFirstIn(res.firstIn());
        row.setLastOut(res.lastOut());
        row.setOpenIn(res.openIn());
        row.setWorkedMinutes(res.workedMinutes());
        row.setLateMinutes(offDay ? 0 : res.lateMinutes());
        row.setEarlyMinutes(offDay ? 0 : res.earlyMinutes());
        row.setMissedOut(live.stream().anyMatch(p -> OUT.equals(p.getPunchType()) && SRC_SYSTEM.equals(p.getSource())));
        row.setOutsideSite(live.stream().anyMatch(p -> Boolean.TRUE.equals(p.getOutsideSite())));
        row.setWorkedOnOffDay(offDay && res.firstIn() != null);
        row.setManual(false);
        row.setMarkedBy(null);
        row.setUpdatedAt(LocalDateTime.now());
        return days.save(row);
    }

    // ── My day ──────────────────────────────────────────────────────

    /** The punch card: today's (or a still-open night shift's) punches and what the person can do next. */
    @Transactional(readOnly = true)
    public Map<String, Object> today() {
        Staff me = meStaff();
        String lang = Lang.current();
        LocalDate today = AttendanceRules.today();
        LocalDateTime now = AttendanceRules.now();
        List<AttendanceDay> open = openDays(me.getStaffId(), today);
        LocalDate date = open.isEmpty() ? today : open.get(0).getWorkDate();
        Shift shift = setup.shiftOf(me, null);
        ShiftRule rule = ShiftRule.of(shift);
        AttendanceDay row = days.findByStaffIdAndWorkDate(me.getStaffId(), date).orElse(null);
        Map<LocalDate, Holiday> hol = offHolidays(me, date, today.plusDays(366));
        Map<Long, String> siteNames = siteNames(me.getCompanyId());

        List<AttendancePunch> dayPunches = punches.findByStaffIdAndWorkDateOrderByPunchTimeAscPunchIdAsc(me.getStaffId(), date)
                .stream().filter(p -> !Boolean.TRUE.equals(p.getSuperseded())).toList();
        LocalDateTime openSince = null;
        if (row != null && Boolean.TRUE.equals(row.getOpenIn())) openSince = lastIn(me.getStaffId(), date);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("date", date);
        m.put("now", now.withNano(0));
        LeaveDaySource.LeaveMark leaveToday = leaveOf(me.getStaffId(), date, date, lang).get(date);
        m.put("status", statusView(derivedStatus(me, date, row, hol.containsKey(date), rule, today, leaveToday), lang));
        m.put("leave", leaveView(leaveToday));
        boolean punchedIn = row != null && Boolean.TRUE.equals(row.getOpenIn());
        m.put("punchedIn", punchedIn);
        m.put("canPunchIn", !punchedIn);
        m.put("canPunchOut", punchedIn);
        m.put("openSince", openSince);
        m.put("firstIn", row == null ? null : row.getFirstIn());
        m.put("lastOut", row == null ? null : row.getLastOut());
        int worked = row == null ? 0 : row.getWorkedMinutes();
        if (openSince != null) worked += (int) Math.max(0, Duration.between(openSince, now).toMinutes());
        m.put("workedMinutes", worked);
        m.put("lateMinutes", row == null ? 0 : row.getLateMinutes());
        m.put("outsideSite", row != null && Boolean.TRUE.equals(row.getOutsideSite()));
        m.put("manual", row != null && Boolean.TRUE.equals(row.getManual()));
        m.put("shift", setup.shiftView(shift));
        Holiday todayHoliday = hol.get(today);
        m.put("offDayReason", todayHoliday != null ? holidays.nameOf(todayHoliday, lang)
                : rule.weekOffs().contains(today.getDayOfWeek()) ? options.find(STATUS_LIST, WEEK_OFF).map(o -> i18n.optionLabel(o, lang)).orElse(WEEK_OFF) : null);
        m.put("punches", dayPunches.stream().map(p -> punchView(p, siteNames, lang)).toList());
        AttendanceSetting settings = setup.settingsOf(me.getCompanyId());
        m.put("selfieRequired", Boolean.TRUE.equals(settings.getSelfieRequired()));
        m.put("sites", setup.activeSites(me.getCompanyId()).stream().map(AttendanceSetupService::siteView).toList());
        Holiday next = hol.entrySet().stream().filter(e -> e.getKey().isAfter(today))
                .min(Map.Entry.comparingByKey()).map(Map.Entry::getValue).orElse(null);
        m.put("nextHoliday", next == null ? null : holidays.view(next, lang));
        m.put("pendingRequests", requests.findByStaffIdOrderByRequestIdDesc(me.getStaffId()).stream()
                .filter(q -> AttendanceRequestService.PENDING.equals(q.getStatus())).count());
        return m;
    }

    // ── Month ───────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Map<String, Object> month(Long staffId, String month) {
        Staff s = staffId == null ? meStaff() : staff(staffId);
        requireSelfOr(PERM_READ, s);
        YearMonth ym;
        try {
            ym = month == null || month.isBlank() ? YearMonth.from(AttendanceRules.today()) : YearMonth.parse(month.trim());
        } catch (DateTimeParseException e) {
            throw invalid("Choose a valid month");
        }
        String lang = Lang.current();
        LocalDate today = AttendanceRules.today();
        LocalDate from = ym.atDay(1);
        LocalDate to = ym.atEndOfMonth();
        Shift shift = setup.shiftOf(s, null);
        ShiftRule rule = ShiftRule.of(shift);
        Map<LocalDate, AttendanceDay> rows = days.findByStaffIdAndWorkDateBetweenOrderByWorkDateAsc(s.getStaffId(), from, to)
                .stream().collect(Collectors.toMap(AttendanceDay::getWorkDate, d -> d, (a, b) -> a));
        Map<LocalDate, Holiday> allHol = new HashMap<>();
        for (Holiday h : holidays.between(s.getCompanyId(), from, to)) {
            if (coversBranch(h.getBranchIds(), s.getBranchId())) allHol.putIfAbsent(h.getHolidayDate(), h);
        }
        Map<LocalDate, Holiday> offHol = offHolidays(s, from, to);
        Map<LocalDate, LeaveDaySource.LeaveMark> leave = leaveOf(s.getStaffId(), from, to, lang);

        List<Map<String, Object>> list = new ArrayList<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        double paid = 0;
        int worked = 0;
        int lateDays = 0;
        int missed = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            AttendanceDay row = rows.get(d);
            LeaveDaySource.LeaveMark lv = leave.get(d);
            String status = derivedStatus(s, d, row, offHol.containsKey(d), rule, today, lv);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", d);
            m.put("status", statusView(status, lang));
            m.put("leave", leaveView(lv));
            Holiday h = allHol.get(d);
            m.put("holidayName", h == null ? null : holidays.nameOf(h, lang));
            if (row != null) {
                m.put("firstIn", row.getFirstIn());
                m.put("lastOut", row.getLastOut());
                m.put("openIn", Boolean.TRUE.equals(row.getOpenIn()));
                m.put("workedMinutes", row.getWorkedMinutes());
                m.put("lateMinutes", row.getLateMinutes());
                m.put("earlyMinutes", row.getEarlyMinutes());
                m.put("missedOut", Boolean.TRUE.equals(row.getMissedOut()));
                m.put("outsideSite", Boolean.TRUE.equals(row.getOutsideSite()));
                m.put("manual", Boolean.TRUE.equals(row.getManual()));
                m.put("workedOnOffDay", Boolean.TRUE.equals(row.getWorkedOnOffDay()));
                worked += row.getWorkedMinutes() == null ? 0 : row.getWorkedMinutes();
                if (row.getLateMinutes() != null && row.getLateMinutes() > 0) lateDays++;
                if (Boolean.TRUE.equals(row.getMissedOut())) missed++;
            }
            list.add(m);
            if (status != null && !NOT_MARKED.equals(status)) {
                counts.merge(status, 1, Integer::sum);
                paid += paidFor(status, lv, row);
            }
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        List<Map<String, Object>> countRows = new ArrayList<>();
        for (var e : counts.entrySet()) {
            Map<String, Object> c = statusView(e.getKey(), lang);
            c.put("count", e.getValue());
            countRows.add(c);
        }
        summary.put("counts", countRows);
        summary.put("paidDays", paid);
        summary.put("workedMinutes", worked);
        summary.put("lateDays", lateDays);
        summary.put("missedOutDays", missed);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("staff", staffHeader(s, lang));
        out.put("month", ym.toString());
        out.put("shift", setup.shiftView(shift));
        out.put("days", list);
        out.put("summary", summary);
        return out;
    }

    Map<String, Object> staffHeader(Staff s, String lang) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("staffId", s.getStaffId());
        m.put("name", nameOf(s));
        m.put("employeeCode", s.getEmployeeCode());
        m.put("designation", s.getDesignationCode() == null ? null
                : options.find(StaffJobService.DESIGNATION, s.getDesignationCode()).map(o -> i18n.optionLabel(o, lang)).orElse(s.getDesignationCode()));
        m.put("mobile", s.getMobileNumber() == null ? null : (s.getMobileCode() == null ? "" : s.getMobileCode()) + s.getMobileNumber());
        return m;
    }

    // ── One day ─────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Map<String, Object> day(Long staffId, LocalDate date) {
        Staff s = staffId == null ? meStaff() : staff(staffId);
        requireSelfOr(PERM_READ, s);
        if (date == null) date = AttendanceRules.today();
        String lang = Lang.current();
        LocalDate today = AttendanceRules.today();
        ShiftRule rule = ShiftRule.of(setup.shiftOf(s, null));
        AttendanceDay row = days.findByStaffIdAndWorkDate(s.getStaffId(), date).orElse(null);
        Map<LocalDate, Holiday> hol = offHolidays(s, date, date);
        Map<Long, String> siteNames = siteNames(s.getCompanyId());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("staff", staffHeader(s, lang));
        m.put("date", date);
        LeaveDaySource.LeaveMark lv = leaveOf(s.getStaffId(), date, date, lang).get(date);
        m.put("status", statusView(derivedStatus(s, date, row, hol.containsKey(date), rule, today, lv), lang));
        m.put("leave", leaveView(lv));
        m.put("holidayName", hol.containsKey(date) ? holidays.nameOf(hol.get(date), lang) : null);
        if (row != null) {
            m.put("firstIn", row.getFirstIn());
            m.put("lastOut", row.getLastOut());
            m.put("openIn", Boolean.TRUE.equals(row.getOpenIn()));
            m.put("workedMinutes", row.getWorkedMinutes());
            m.put("lateMinutes", row.getLateMinutes());
            m.put("earlyMinutes", row.getEarlyMinutes());
            m.put("missedOut", Boolean.TRUE.equals(row.getMissedOut()));
            m.put("manual", Boolean.TRUE.equals(row.getManual()));
            m.put("note", row.getNote());
            if (row.getMarkedBy() != null) {
                m.put("markedBy", staffRepository.findById(row.getMarkedBy()).map(AttendanceService::nameOf).orElse(null));
            }
        }
        m.put("punches", punches.findByStaffIdAndWorkDateOrderByPunchTimeAscPunchIdAsc(s.getStaffId(), date)
                .stream().map(p -> punchView(p, siteNames, lang)).toList());
        m.put("requests", requests.findByStaffIdAndWorkDateOrderByRequestIdDesc(s.getStaffId(), date)
                .stream().map(r -> AttendanceRequestService.view(r, null, options, i18n, lang)).toList());
        m.put("canRequestCorrection", Objects.equals(access.me().staffId(), s.getStaffId())
                && !date.isAfter(today) && !date.isBefore(today.minusDays(AttendanceRequestService.MAX_DAYS_BACK)));
        return m;
    }

    /** Selfie photo of a punch: for the person and anyone who may read their attendance. */
    @Transactional(readOnly = true)
    public byte[] selfie(Long punchId) {
        AttendancePunch p = punches.findById(punchId).orElseThrow(() -> notFound("Punch not found"));
        requireSelfOr(PERM_READ, staff(p.getStaffId()));
        if (p.getSelfieKey() == null) return null;
        return s3.downloadFile(p.getSelfieKey(), StaffService.PROFILE_IMAGE_CONFIG_KEY);
    }

    // ── Today board ─────────────────────────────────────────────────

    /** Who is in, late, outside a site or not punched yet, for the staff the viewer may see. */
    @Transactional(readOnly = true)
    public Map<String, Object> board(LocalDate date) {
        AccessScopeService.Me me = access.me();
        Set<Long> visible = access.visibleOwnerIds(PERM_READ);
        if (visible != null && visible.isEmpty()) throw new ForbiddenAccessException(CommonStatusCode.MSG_FORBIDDEN);
        Integer companyId = me.companyId();
        if (companyId == null) throw invalid("Set up your company first");
        LocalDate today = AttendanceRules.today();
        LocalDate d = date == null ? today : date;
        String lang = Lang.current();
        List<Shift> shifts = setup.activeShifts(companyId);
        Map<Long, AttendanceDay> rows = days.findByCompanyIdAndWorkDate(companyId, d).stream()
                .collect(Collectors.toMap(AttendanceDay::getStaffId, x -> x, (a, b) -> a));
        Map<Long, AttendancePunch> lastPunch = new HashMap<>();
        for (AttendancePunch p : punches.findByCompanyIdAndWorkDateAndSupersededFalseOrderByPunchTimeAsc(companyId, d)) {
            if (p.getLatitude() != null) lastPunch.put(p.getStaffId(), p);
        }
        List<Holiday> dayHolidays = holidays.between(companyId, d, d).stream().filter(holidays::counts).toList();
        Map<Long, String> siteNames = siteNames(companyId);
        Map<Long, LeaveDaySource.LeaveMark> leave = leaveOn(companyId, d, lang);

        List<Map<String, Object>> list = new ArrayList<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String k : List.of("total", "in", "present", "notMarked", "absent", "leave", "off", "late", "outside")) counts.put(k, 0);
        for (Staff s : staffRepository.findAllByCompanyIdAndIsDeletedFalse(companyId)) {
            if (StaffJobService.EXITED.equals(s.getEmploymentStatus())) continue;
            if (visible != null && !visible.contains(s.getStaffId())) continue;
            ShiftRule rule = ShiftRule.of(setup.shiftOf(s, shifts));
            AttendanceDay row = rows.get(s.getStaffId());
            boolean holiday = dayHolidays.stream().anyMatch(h -> coversBranch(h.getBranchIds(), s.getBranchId()));
            LeaveDaySource.LeaveMark lv = leave.get(s.getStaffId());
            String status = derivedStatus(s, d, row, holiday, rule, today, lv);
            if (status == null) continue;
            Map<String, Object> m = staffHeader(s, lang);
            m.put("status", statusView(status, lang));
            m.put("leave", leaveView(lv));
            m.put("firstIn", row == null ? null : row.getFirstIn());
            m.put("lastOut", row == null ? null : row.getLastOut());
            boolean in = row != null && Boolean.TRUE.equals(row.getOpenIn());
            m.put("in", in);
            m.put("lateMinutes", row == null ? 0 : row.getLateMinutes());
            m.put("outsideSite", row != null && Boolean.TRUE.equals(row.getOutsideSite()));
            m.put("manual", row != null && Boolean.TRUE.equals(row.getManual()));
            m.put("lastPunch", lastPunch.containsKey(s.getStaffId()) ? punchView(lastPunch.get(s.getStaffId()), siteNames, lang) : null);
            list.add(m);
            counts.merge("total", 1, Integer::sum);
            if (in) counts.merge("in", 1, Integer::sum);
            switch (status) {
                case PRESENT, HALF_DAY, ON_DUTY, HALF_LEAVE -> counts.merge("present", 1, Integer::sum);
                case NOT_MARKED -> counts.merge("notMarked", 1, Integer::sum);
                case ABSENT -> counts.merge("absent", 1, Integer::sum);
                case ON_LEAVE, COMP_OFF, UNPAID_LEAVE -> counts.merge("leave", 1, Integer::sum);
                default -> counts.merge("off", 1, Integer::sum);
            }
            if (row != null && row.getLateMinutes() != null && row.getLateMinutes() > 0) counts.merge("late", 1, Integer::sum);
            if (row != null && Boolean.TRUE.equals(row.getOutsideSite())) counts.merge("outside", 1, Integer::sum);
        }
        list.sort(Comparator.comparing((Map<String, Object> x) -> boardOrder(x)).thenComparing(x -> String.valueOf(x.get("name"))));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("date", d);
        out.put("counts", counts);
        out.put("staff", list);
        out.put("canMark", access.holds(PERM_MARK));
        out.put("canApprove", access.holds(AttendanceRequestService.PERM_APPROVE));
        return out;
    }

    @SuppressWarnings("unchecked")
    private static int boardOrder(Map<String, Object> row) {
        Object st = row.get("status");
        String code = st instanceof Map<?, ?> m ? String.valueOf(((Map<String, Object>) m).get("code")) : "";
        return switch (code) {
            case NOT_MARKED -> 0;
            case ABSENT -> 1;
            case PRESENT, HALF_DAY, ON_DUTY, HALF_LEAVE -> 2;
            default -> 3;
        };
    }

    // ── Supervisor marking ──────────────────────────────────────────

    public record MarkRequest(LocalDate date, String status, List<Long> staffIds, String note,
                              Double latitude, Double longitude, String address) {}

    /** Marks crew whose phone is off. Staff who punched themselves that day are skipped. */
    @Transactional
    public Map<String, Object> mark(MarkRequest r) {
        if (!access.holds(PERM_MARK)) throw new ForbiddenAccessException(CommonStatusCode.MSG_FORBIDDEN);
        AccessScopeService.Me me = access.me();
        LocalDate today = AttendanceRules.today();
        LocalDate date = r.date() == null ? today : r.date();
        if (date.isAfter(today)) throw invalid("Attendance cannot be marked for a future date");
        if (date.isBefore(today.minusDays(MARK_MAX_DAYS))) throw invalid("Attendance can be marked only for the last 31 days");
        String status = r.status() == null ? "" : r.status().trim().toUpperCase();
        if (!options.meta(STATUS_LIST, status).path("markable").asBoolean(false)) {
            throw invalid("Choose present, half day, absent or on duty");
        }
        if (r.staffIds() == null || r.staffIds().isEmpty()) throw invalid("Choose the staff to mark");
        String lang = Lang.current();
        int marked = 0;
        List<Map<String, Object>> skipped = new ArrayList<>();
        for (Long id : new LinkedHashSet<>(r.staffIds())) {
            Staff s = staffRepository.findByStaffIdAndIsDeleted(id, false).orElse(null);
            if (s == null || !Objects.equals(s.getCompanyId(), me.companyId())) {
                skipped.add(skip(id, null, i18n.message("Staff not found", lang)));
                continue;
            }
            if (Objects.equals(s.getStaffId(), me.staffId()) && !me.superAdmin()) {
                skipped.add(skip(id, s, i18n.message("You cannot mark your own attendance", lang)));
                continue;
            }
            if (!access.canAccess(PERM_MARK, s.getStaffId(), s.getCompanyId())) {
                skipped.add(skip(id, s, i18n.message("Not in your team", lang)));
                continue;
            }
            AttendanceDay row = days.findByStaffIdAndWorkDate(s.getStaffId(), date).orElse(null);
            if (row != null && Boolean.TRUE.equals(row.getLocked())) {
                skipped.add(skip(id, s, i18n.message("This day is locked", lang)));
                continue;
            }
            if (row != null && !Boolean.TRUE.equals(row.getManual())) {
                skipped.add(skip(id, s, i18n.message("Already punched from the app", lang)));
                continue;
            }
            if (row == null) {
                row = new AttendanceDay();
                row.setCompanyId(s.getCompanyId());
                row.setStaffId(s.getStaffId());
                row.setWorkDate(date);
            }
            Shift shift = setup.shiftOf(s, null);
            row.setStatus(status);
            row.setShiftId(shift == null ? null : shift.getShiftId());
            row.setManual(true);
            row.setMarkedBy(me.staffId());
            row.setNote(trim(r.note(), 500));
            row.setOpenIn(false);
            row.setWorkedMinutes(0);
            row.setLateMinutes(0);
            row.setEarlyMinutes(0);
            row.setUpdatedAt(LocalDateTime.now());
            days.save(row);

            AttendancePunch audit = new AttendancePunch();
            audit.setCompanyId(s.getCompanyId());
            audit.setStaffId(s.getStaffId());
            audit.setWorkDate(date);
            audit.setPunchType(MARK);
            audit.setPunchTime(AttendanceRules.now().withNano(0));
            audit.setServerTime(audit.getPunchTime());
            audit.setLatitude(r.latitude());
            audit.setLongitude(r.longitude());
            audit.setAddress(trim(r.address(), 500));
            audit.setSource(SRC_SUPERVISOR);
            audit.setNote(status + (row.getNote() == null ? "" : ": " + row.getNote()));
            audit.setCreatedBy(me.staffId());
            punches.save(audit);
            marked++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("marked", marked);
        out.put("skipped", skipped);
        return out;
    }

    private static Map<String, Object> skip(Long id, Staff s, String reason) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("staffId", id);
        m.put("name", s == null ? null : nameOf(s));
        m.put("reason", reason);
        return m;
    }

    // ── Closing forgotten punch-outs ────────────────────────────────

    /**
     * Closes days still punched in well after the shift ended: adds a SYSTEM punch-out at the
     * shift end (or at the last punch-in when that was later) and flags the day "missed punch-out".
     */
    @Transactional
    public int closeForgotten(LocalDateTime now) {
        int closed = 0;
        Map<Integer, AttendanceSetting> settingsByCompany = new HashMap<>();
        for (AttendanceDay d : days.findByOpenInTrueAndWorkDateGreaterThanEqual(now.toLocalDate().minusDays(MARK_MAX_DAYS))) {
            Staff s = staffRepository.findById(d.getStaffId()).orElse(null);
            if (s == null) continue;
            AttendanceSetting st = settingsByCompany.computeIfAbsent(d.getCompanyId(), setup::settingsOf);
            ShiftRule rule = ShiftRule.of(setup.shiftOf(s, null));
            int after = st.getAutoCloseAfterMinutes() == null ? 240 : st.getAutoCloseAfterMinutes();
            if (now.isBefore(autoCloseAt(rule, d.getWorkDate(), after))) continue;
            LocalDateTime lastIn = lastIn(s.getStaffId(), d.getWorkDate());
            LocalDateTime out = rule.endOn(d.getWorkDate());
            if (lastIn != null && lastIn.isAfter(out)) out = lastIn;
            AttendancePunch p = new AttendancePunch();
            p.setCompanyId(d.getCompanyId());
            p.setStaffId(d.getStaffId());
            p.setWorkDate(d.getWorkDate());
            p.setPunchType(OUT);
            p.setPunchTime(out);
            p.setServerTime(now.withNano(0));
            p.setSource(SRC_SYSTEM);
            p.setNote("Punch-out missed");
            punches.save(p);
            recompute(s, d.getWorkDate());
            closed++;
        }
        return closed;
    }
}
