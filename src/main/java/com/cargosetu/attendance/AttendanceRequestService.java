package com.cargosetu.attendance;

import com.cargosetu.handler.ForbiddenAccessException;
import com.cargosetu.hr.AccessScopeService;
import com.cargosetu.i18n.I18nService;
import com.cargosetu.i18n.Lang;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.CommonStatusCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;

import static com.cargosetu.attendance.AttendanceRules.IN;
import static com.cargosetu.attendance.AttendanceRules.OUT;
import static com.cargosetu.attendance.AttendanceSetupService.invalid;
import static com.cargosetu.attendance.AttendanceSetupService.notFound;

/**
 * Attendance corrections ("I forgot to punch out"). The person asks with the right times; their
 * manager (ATTENDANCE_APPROVE within scope, never themself) approves. Approving keeps the old
 * punches as superseded and adds CORRECTION punches, then works the day out again.
 */
@Service
public class AttendanceRequestService {

    public static final String PERM_APPROVE = "ATTENDANCE_APPROVE";
    public static final String STATUS_LIST = "ATTENDANCE_REQUEST_STATUS";
    public static final String PENDING = "PENDING";
    public static final String APPROVED = "APPROVED";
    public static final String REJECTED = "REJECTED";
    public static final String CANCELLED = "CANCELLED";
    /** Corrections can be asked for the last 31 days. */
    public static final int MAX_DAYS_BACK = 31;

    private final AttendanceRequestRepository requests;
    private final AttendancePunchRepository punches;
    private final AttendanceDayRepository days;
    private final StaffRepository staffRepository;
    private final AttendanceService attendance;
    private final AccessScopeService access;
    private final OptionListService options;
    private final I18nService i18n;

    public AttendanceRequestService(AttendanceRequestRepository requests, AttendancePunchRepository punches,
                                    AttendanceDayRepository days, StaffRepository staffRepository,
                                    AttendanceService attendance, AccessScopeService access,
                                    OptionListService options, I18nService i18n) {
        this.requests = requests;
        this.punches = punches;
        this.days = days;
        this.staffRepository = staffRepository;
        this.attendance = attendance;
        this.access = access;
        this.options = options;
        this.i18n = i18n;
    }

    static Map<String, Object> view(AttendanceRequest r, Staff staff, OptionListService options, I18nService i18n, String lang) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requestId", r.getRequestId());
        m.put("staffId", r.getStaffId());
        if (staff != null) {
            m.put("staffName", AttendanceService.nameOf(staff));
            m.put("employeeCode", staff.getEmployeeCode());
        }
        m.put("workDate", r.getWorkDate());
        m.put("inTime", r.getInTime());
        m.put("outTime", r.getOutTime());
        m.put("reason", r.getReason());
        m.put("status", r.getStatus());
        m.put("statusLabel", options.find(STATUS_LIST, r.getStatus()).map(o -> i18n.optionLabel(o, lang)).orElse(r.getStatus()));
        m.put("color", options.meta(STATUS_LIST, r.getStatus()).path("color").asText(null));
        m.put("decisionNote", r.getDecisionNote());
        m.put("decidedAt", r.getDecidedAt());
        m.put("createdAt", r.getCreatedAt());
        return m;
    }

    public record CreateRequest(LocalDate workDate, LocalTime inTime, LocalTime outTime, String reason) {}

    @Transactional
    public Map<String, Object> create(CreateRequest r) {
        Staff me = attendance.meStaff();
        LocalDate today = AttendanceRules.today();
        if (r.workDate() == null) throw invalid("Choose the date to correct");
        if (r.workDate().isAfter(today)) throw invalid("You cannot correct a future date");
        if (r.workDate().isBefore(today.minusDays(MAX_DAYS_BACK))) throw invalid("Corrections can be asked only for the last 31 days");
        if (me.getJoiningDate() != null && r.workDate().isBefore(me.getJoiningDate())) {
            throw invalid("This date is before your joining date");
        }
        if (r.inTime() == null && r.outTime() == null) throw invalid("Enter the punch in or punch out time");
        if (r.reason() == null || r.reason().isBlank()) throw invalid("Write the reason");
        if (r.inTime() == null && firstIn(me.getStaffId(), r.workDate()) == null) throw invalid("Enter the punch in time");
        if (requests.existsByStaffIdAndWorkDateAndStatus(me.getStaffId(), r.workDate(), PENDING)) {
            throw invalid("A correction for this date is already waiting for approval");
        }
        AttendanceRequest q = new AttendanceRequest();
        q.setCompanyId(me.getCompanyId());
        q.setStaffId(me.getStaffId());
        q.setWorkDate(r.workDate());
        q.setInTime(r.inTime() == null ? null : r.inTime().withSecond(0).withNano(0));
        q.setOutTime(r.outTime() == null ? null : r.outTime().withSecond(0).withNano(0));
        String reason = r.reason().trim();
        q.setReason(reason.length() > 500 ? reason.substring(0, 500) : reason);
        q.setStatus(PENDING);
        q.setCreatedAt(LocalDateTime.now());
        return view(requests.save(q), me, options, i18n, Lang.current());
    }

    private LocalDateTime firstIn(Long staffId, LocalDate date) {
        for (AttendancePunch p : punches.findByStaffIdAndWorkDateOrderByPunchTimeAscPunchIdAsc(staffId, date)) {
            if (!Boolean.TRUE.equals(p.getSuperseded()) && IN.equals(p.getPunchType())) return p.getPunchTime();
        }
        return null;
    }

    /** {@code mine}: the user's own requests. Otherwise the team's requests they may decide. */
    @Transactional(readOnly = true)
    public Map<String, Object> list(boolean mine, String status) {
        AccessScopeService.Me me = access.me();
        String lang = Lang.current();
        String st = status == null || status.isBlank() ? null : status.trim().toUpperCase();
        List<AttendanceRequest> rows;
        if (mine) {
            rows = requests.findByStaffIdOrderByRequestIdDesc(me.staffId());
        } else {
            Set<Long> visible = access.visibleOwnerIds(PERM_APPROVE);
            if (visible != null && visible.isEmpty()) throw new ForbiddenAccessException(CommonStatusCode.MSG_FORBIDDEN);
            if (me.companyId() == null) throw invalid("Set up your company first");
            rows = requests.findByCompanyIdOrderByRequestIdDesc(me.companyId()).stream()
                    .filter(q -> visible == null || visible.contains(q.getStaffId()))
                    .filter(q -> !q.getStaffId().equals(me.staffId()) || me.owner())
                    .toList();
        }
        Map<Long, Staff> people = new HashMap<>();
        List<Map<String, Object>> out = new ArrayList<>();
        int pending = 0;
        for (AttendanceRequest q : rows) {
            if (PENDING.equals(q.getStatus())) pending++;
            if (st != null && !st.equals(q.getStatus())) continue;
            if (out.size() >= 200) continue;
            Staff s = people.computeIfAbsent(q.getStaffId(), id -> staffRepository.findById(id).orElse(null));
            out.add(view(q, s, options, i18n, lang));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requests", out);
        m.put("pending", pending);
        return m;
    }

    private AttendanceRequest pendingRequest(Long requestId) {
        AttendanceRequest q = requests.findById(requestId).orElseThrow(() -> notFound("Request not found"));
        if (!PENDING.equals(q.getStatus())) throw invalid("This request is already decided");
        return q;
    }

    /** Managers decide; nobody decides their own request except the company owner (who has no manager). */
    private Staff requireDecider(AttendanceRequest q) {
        AccessScopeService.Me me = access.me();
        Staff s = attendance.staff(q.getStaffId());
        if (q.getStaffId().equals(me.staffId()) && !me.owner() && !me.superAdmin()) {
            throw invalid("Your manager has to approve your own request");
        }
        access.require(PERM_APPROVE, s.getStaffId(), s.getCompanyId());
        return s;
    }

    public record Decision(String note) {}

    @Transactional
    public Map<String, Object> approve(Long requestId, Decision d) {
        AttendanceRequest q = pendingRequest(requestId);
        Staff s = requireDecider(q);
        AttendanceDay row = days.findByStaffIdAndWorkDate(s.getStaffId(), q.getWorkDate()).orElse(null);
        if (row != null && Boolean.TRUE.equals(row.getLocked())) throw invalid("This day is locked");

        List<AttendancePunch> existing = punches.findByStaffIdAndWorkDateOrderByPunchTimeAscPunchIdAsc(s.getStaffId(), q.getWorkDate())
                .stream().filter(p -> !Boolean.TRUE.equals(p.getSuperseded())
                        && (IN.equals(p.getPunchType()) || OUT.equals(p.getPunchType()))).toList();
        LocalDateTime in = q.getInTime() != null ? q.getWorkDate().atTime(q.getInTime())
                : existing.stream().filter(p -> IN.equals(p.getPunchType())).map(AttendancePunch::getPunchTime).findFirst().orElse(null);
        if (in == null) throw invalid("Enter the punch in time");
        LocalDateTime out = null;
        if (q.getOutTime() != null) {
            out = q.getWorkDate().atTime(q.getOutTime());
            if (!out.isAfter(in)) out = out.plusDays(1); // night shift ends next day
        } else {
            out = existing.stream().filter(p -> OUT.equals(p.getPunchType()) && !AttendanceService.SRC_SYSTEM.equals(p.getSource()))
                    .map(AttendancePunch::getPunchTime).filter(t -> t.isAfter(in)).reduce((a, b) -> b).orElse(null);
        }
        Long by = access.me().staffId();
        LocalDateTime now = AttendanceRules.now().withNano(0);
        for (AttendancePunch p : existing) {
            p.setSuperseded(true);
            punches.save(p);
        }
        punches.save(correction(s, q, IN, in, by, now));
        if (out != null) punches.save(correction(s, q, OUT, out, by, now));
        if (row != null && Boolean.TRUE.equals(row.getManual())) {
            // a supervisor marking gives way to the approved times
            row.setManual(false);
            days.save(row);
        }
        attendance.recompute(s, q.getWorkDate());

        q.setStatus(APPROVED);
        q.setDecidedBy(by);
        q.setDecidedAt(LocalDateTime.now());
        q.setDecisionNote(note(d));
        return view(requests.save(q), s, options, i18n, Lang.current());
    }

    private static AttendancePunch correction(Staff s, AttendanceRequest q, String type, LocalDateTime time, Long by, LocalDateTime now) {
        AttendancePunch p = new AttendancePunch();
        p.setCompanyId(s.getCompanyId());
        p.setStaffId(s.getStaffId());
        p.setWorkDate(q.getWorkDate());
        p.setPunchType(type);
        p.setPunchTime(time);
        p.setServerTime(now);
        p.setSource(AttendanceService.SRC_CORRECTION);
        p.setNote(q.getReason());
        p.setCreatedBy(by);
        return p;
    }

    private static String note(Decision d) {
        if (d == null || d.note() == null || d.note().isBlank()) return null;
        String n = d.note().trim();
        return n.length() > 500 ? n.substring(0, 500) : n;
    }

    @Transactional
    public Map<String, Object> reject(Long requestId, Decision d) {
        AttendanceRequest q = pendingRequest(requestId);
        Staff s = requireDecider(q);
        q.setStatus(REJECTED);
        q.setDecidedBy(access.me().staffId());
        q.setDecidedAt(LocalDateTime.now());
        q.setDecisionNote(note(d));
        return view(requests.save(q), s, options, i18n, Lang.current());
    }

    @Transactional
    public Map<String, Object> cancel(Long requestId) {
        AttendanceRequest q = pendingRequest(requestId);
        if (!q.getStaffId().equals(access.me().staffId())) throw new ForbiddenAccessException(CommonStatusCode.MSG_FORBIDDEN);
        q.setStatus(CANCELLED);
        q.setDecidedAt(LocalDateTime.now());
        return view(requests.save(q), null, options, i18n, Lang.current());
    }
}
