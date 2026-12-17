package com.cargosetu.leave;

import com.cargosetu.attendance.AttendanceDay;
import com.cargosetu.attendance.AttendanceRules;
import com.cargosetu.attendance.AttendanceService;
import com.cargosetu.hr.AccessScopeService;
import com.cargosetu.i18n.I18nService;
import com.cargosetu.i18n.Lang;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.service.OptionListService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static com.cargosetu.leave.LeaveSetupService.*;

/**
 * Comp off: a person who worked on a holiday or week off asks for it; when their manager approves,
 * 1 day (0.5 for a half day worked) is added to the comp off balance, valid for the type's
 * validity days from approval. Credits that pass their expiry lapse on read (oldest used first).
 */
@Service
public class CompOffService {

    private final CompOffRequestRepository requests;
    private final LeaveSetupService setup;
    private final LeaveBalanceService balances;
    private final AttendanceService attendance;
    private final StaffRepository staffRepository;
    private final AccessScopeService access;
    private final OptionListService options;
    private final I18nService i18n;

    public CompOffService(CompOffRequestRepository requests, LeaveSetupService setup, LeaveBalanceService balances,
                          AttendanceService attendance, StaffRepository staffRepository, AccessScopeService access,
                          OptionListService options, I18nService i18n) {
        this.requests = requests;
        this.setup = setup;
        this.balances = balances;
        this.attendance = attendance;
        this.staffRepository = staffRepository;
        this.access = access;
        this.options = options;
        this.i18n = i18n;
    }

    private LeaveType compOffType(Integer companyId) {
        return setup.compOffType(companyId).orElseThrow(() -> invalid("Comp off is switched off for your company"));
    }

    private static int validity(LeaveType t) {
        return t.getValidityDays() == null ? 60 : t.getValidityDays();
    }

    Map<String, Object> view(CompOffRequest r, Staff s, String lang) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requestId", r.getRequestId());
        m.put("staffId", r.getStaffId());
        if (s != null) {
            m.put("staffName", LeaveService.nameOf(s));
            m.put("employeeCode", s.getEmployeeCode());
        }
        m.put("workDate", r.getWorkDate());
        m.put("days", r.getDays());
        m.put("reason", r.getReason());
        m.put("status", r.getStatus());
        m.put("statusLabel", options.find(LeaveService.STATUS_LIST, r.getStatus()).map(o -> i18n.optionLabel(o, lang)).orElse(r.getStatus()));
        m.put("statusColor", options.meta(LeaveService.STATUS_LIST, r.getStatus()).path("color").asText(null));
        m.put("expiresOn", r.getExpiresOn());
        m.put("decisionNote", r.getDecisionNote());
        m.put("decidedAt", r.getDecidedAt());
        m.put("createdAt", r.getCreatedAt());
        m.put("canCancel", Objects.equals(access.me().staffId(), r.getStaffId()) && LeaveService.PENDING.equals(r.getStatus()));
        return m;
    }

    /** Off days the person worked in the comp off window that have not been asked for yet. */
    private List<Map<String, Object>> eligibleDays(Staff s, LeaveType t) {
        LocalDate today = AttendanceRules.today();
        LocalDate from = today.minusDays(validity(t));
        if (s.getJoiningDate() != null && from.isBefore(s.getJoiningDate())) from = s.getJoiningDate();
        if (from.isAfter(today)) return List.of();
        Set<LocalDate> asked = new HashSet<>();
        for (CompOffRequest r : requests.findByStaffIdAndStatusIn(s.getStaffId(), List.of(LeaveService.PENDING, LeaveService.APPROVED))) {
            asked.add(r.getWorkDate());
        }
        Set<LocalDate> off = attendance.offDays(s, from, today);
        List<Map<String, Object>> out = new ArrayList<>();
        for (AttendanceDay d : attendance.dayRows(s.getStaffId(), from, today)) {
            if (!AttendanceRules.worked(d.getStatus())) continue;
            if (!off.contains(d.getWorkDate()) && !Boolean.TRUE.equals(d.getWorkedOnOffDay())) continue;
            if (asked.contains(d.getWorkDate())) continue;
            if (Boolean.TRUE.equals(d.getOpenIn())) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("workDate", d.getWorkDate());
            m.put("days", daysFor(d));
            m.put("workedMinutes", d.getWorkedMinutes());
            out.add(m);
        }
        out.sort(Comparator.comparing((Map<String, Object> x) -> (LocalDate) x.get("workDate")).reversed());
        return out;
    }

    private static double daysFor(AttendanceDay d) {
        return AttendanceRules.HALF_DAY.equals(d.getStatus()) ? 0.5 : 1;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> mine() {
        Staff me = balances.meStaff();
        String lang = Lang.current();
        Map<String, Object> m = new LinkedHashMap<>();
        Optional<LeaveType> t = setup.compOffType(me.getCompanyId());
        m.put("enabled", t.isPresent());
        m.put("validityDays", t.map(CompOffService::validity).orElse(null));
        m.put("eligible", t.map(x -> eligibleDays(me, x)).orElse(List.of()));
        m.put("requests", requests.findByStaffIdOrderByRequestIdDesc(me.getStaffId()).stream().limit(50)
                .map(r -> view(r, null, lang)).toList());
        return m;
    }

    public record CreateRequest(LocalDate workDate, String reason) {}

    @Transactional
    public Map<String, Object> create(CreateRequest r) {
        Staff me = balances.meStaff();
        LeaveType t = compOffType(me.getCompanyId());
        if (r.workDate() == null) throw invalid("Choose the day you worked");
        Map<String, Object> day = eligibleDays(me, t).stream()
                .filter(x -> r.workDate().equals(x.get("workDate"))).findFirst()
                .orElseThrow(() -> invalid("Comp off can be asked only for a holiday or week off you worked, in the last few weeks"));
        CompOffRequest q = new CompOffRequest();
        q.setCompanyId(me.getCompanyId());
        q.setStaffId(me.getStaffId());
        q.setWorkDate(r.workDate());
        q.setDays((Double) day.get("days"));
        String reason = r.reason() == null ? null : r.reason().trim();
        q.setReason(reason == null || reason.isEmpty() ? null : (reason.length() > 500 ? reason.substring(0, 500) : reason));
        q.setStatus(LeaveService.PENDING);
        q.setCreatedAt(LocalDateTime.now());
        return view(requests.save(q), me, Lang.current());
    }

    @Transactional(readOnly = true)
    public Map<String, Object> list(String status) {
        AccessScopeService.Me me = access.me();
        Set<Long> visible = access.visibleOwnerIds(PERM_APPROVE);
        if (visible != null && visible.isEmpty()) throw forbidden();
        if (me.companyId() == null) throw invalid("Set up your company first");
        String st = status == null || status.isBlank() ? null : status.trim().toUpperCase();
        String lang = Lang.current();
        Map<Long, Staff> people = new HashMap<>();
        List<Map<String, Object>> out = new ArrayList<>();
        int waiting = 0;
        for (CompOffRequest q : requests.findByCompanyIdOrderByRequestIdDesc(me.companyId())) {
            if (visible != null && !visible.contains(q.getStaffId())) continue;
            if (q.getStaffId().equals(me.staffId()) && !me.owner()) continue;
            boolean open = LeaveService.PENDING.equals(q.getStatus());
            if (open) waiting++;
            if (st != null && !("OPEN".equals(st) ? open : st.equals(q.getStatus()))) continue;
            if (out.size() >= 200) continue;
            Staff s = people.computeIfAbsent(q.getStaffId(), id -> staffRepository.findById(id).orElse(null));
            out.add(view(q, s, lang));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requests", out);
        m.put("waiting", waiting);
        return m;
    }

    private CompOffRequest pending(Long id) {
        CompOffRequest q = requests.findById(id).orElseThrow(() -> notFound("Comp off request not found"));
        if (!LeaveService.PENDING.equals(q.getStatus())) throw invalid("This request is already decided");
        return q;
    }

    private Staff requireDecider(CompOffRequest q) {
        AccessScopeService.Me me = access.me();
        Staff s = balances.staff(q.getStaffId());
        if (q.getStaffId().equals(me.staffId()) && !me.owner() && !me.superAdmin()) {
            throw invalid("Your manager has to approve your own request");
        }
        access.require(PERM_APPROVE, s.getStaffId(), s.getCompanyId());
        return s;
    }

    private static String note(LeaveService.Decision d) {
        if (d == null || d.note() == null || d.note().isBlank()) return null;
        String n = d.note().trim();
        return n.length() > 500 ? n.substring(0, 500) : n;
    }

    @Transactional
    public Map<String, Object> approve(Long id, LeaveService.Decision d) {
        CompOffRequest q = pending(id);
        Staff s = requireDecider(q);
        LeaveType t = compOffType(s.getCompanyId());
        LocalDate today = AttendanceRules.today();
        LocalDate expires = today.plusDays(validity(t));
        Long by = access.me().staffId();
        balances.post(s, t, today.getYear(), today, LeaveBalanceService.COMP_OFF_EARNED, q.getDays(),
                "CO-" + q.getRequestId(), expires, q.getWorkDate().toString(), by);
        q.setStatus(LeaveService.APPROVED);
        q.setExpiresOn(expires);
        q.setDecidedBy(by);
        q.setDecidedAt(LocalDateTime.now());
        q.setDecisionNote(note(d));
        return view(requests.save(q), s, Lang.current());
    }

    @Transactional
    public Map<String, Object> reject(Long id, LeaveService.Decision d) {
        CompOffRequest q = pending(id);
        Staff s = requireDecider(q);
        if (d == null || d.note() == null || d.note().isBlank()) throw invalid("Write why it is rejected");
        q.setStatus(LeaveService.REJECTED);
        q.setDecidedBy(access.me().staffId());
        q.setDecidedAt(LocalDateTime.now());
        q.setDecisionNote(note(d));
        return view(requests.save(q), s, Lang.current());
    }

    @Transactional
    public Map<String, Object> cancel(Long id) {
        CompOffRequest q = pending(id);
        if (!q.getStaffId().equals(access.me().staffId())) throw forbidden();
        q.setStatus(LeaveService.CANCELLED);
        q.setDecidedAt(LocalDateTime.now());
        return view(requests.save(q), null, Lang.current());
    }
}
