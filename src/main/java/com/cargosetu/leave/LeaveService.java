package com.cargosetu.leave;

import com.cargosetu.attendance.AttendanceRules;
import com.cargosetu.attendance.AttendanceService;
import com.cargosetu.attendance.Holiday;
import com.cargosetu.attendance.HolidayService;
import com.cargosetu.dto.S3UploadResult;
import com.cargosetu.handler.CustomValidationException;
import com.cargosetu.hr.AccessScopeService;
import com.cargosetu.i18n.I18nService;
import com.cargosetu.i18n.Lang;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.service.OptionListService;
import com.cargosetu.service.S3StorageService;
import com.cargosetu.service.StaffService;
import com.cargosetu.utils.CommonStatusCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.*;

import static com.cargosetu.leave.LeaveRules.round2;
import static com.cargosetu.leave.LeaveSetupService.*;

/**
 * Leave requests: preview, apply, manager approval, cancel (after the start the manager has to
 * agree), the document and the team leave calendar. Approving takes the paid days from the
 * balance through the ledger; cancelling an approved leave gives them back.
 */
@Service
@Slf4j
public class LeaveService {

    public static final String STATUS_LIST = "LEAVE_REQUEST_STATUS";
    public static final String PENDING = "PENDING";
    public static final String APPROVED = "APPROVED";
    public static final String REJECTED = "REJECTED";
    public static final String CANCEL_REQUESTED = "CANCEL_REQUESTED";
    public static final String CANCELLED = "CANCELLED";
    static final List<String> ACTIVE = List.of(PENDING, APPROVED, CANCEL_REQUESTED);

    /** Leave can be applied up to this many days back (sick leave after coming back). */
    public static final int MAX_DAYS_BACK = 31;
    private static final int MAX_DAYS_AHEAD = 366;
    private static final int MAX_LENGTH_DAYS = 200;
    private static final long MAX_DOC_BYTES = 10L * 1024 * 1024;

    private final LeaveRequestRepository requests;
    private final LeaveDayRepository leaveDays;
    private final LeaveSetupService setup;
    private final LeaveBalanceService balances;
    private final AttendanceService attendance;
    private final HolidayService holidays;
    private final StaffRepository staffRepository;
    private final AccessScopeService access;
    private final OptionListService options;
    private final I18nService i18n;
    private final S3StorageService s3;

    public LeaveService(LeaveRequestRepository requests, LeaveDayRepository leaveDays, LeaveSetupService setup,
                        LeaveBalanceService balances, AttendanceService attendance, HolidayService holidays,
                        StaffRepository staffRepository, AccessScopeService access, OptionListService options,
                        I18nService i18n, S3StorageService s3) {
        this.requests = requests;
        this.leaveDays = leaveDays;
        this.setup = setup;
        this.balances = balances;
        this.attendance = attendance;
        this.holidays = holidays;
        this.staffRepository = staffRepository;
        this.access = access;
        this.options = options;
        this.i18n = i18n;
        this.s3 = s3;
    }

    static String nameOf(Staff s) {
        String n = ((s.getFirstName() == null ? "" : s.getFirstName()) + " " + (s.getLastName() == null ? "" : s.getLastName())).trim();
        return n.isEmpty() ? (s.getEmployeeCode() == null ? "-" : s.getEmployeeCode()) : n;
    }

    private static String trim(String v, int max) {
        if (v == null || v.isBlank()) return null;
        String t = v.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    Map<String, Object> view(LeaveRequest r, Staff staff, LeaveType t, String lang, boolean withDays) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requestId", r.getRequestId());
        m.put("staffId", r.getStaffId());
        if (staff != null) {
            m.put("staffName", nameOf(staff));
            m.put("employeeCode", staff.getEmployeeCode());
        }
        m.put("leaveTypeId", r.getLeaveTypeId());
        if (t != null) {
            m.put("typeName", setup.nameOf(t, lang));
            m.put("typeShort", setup.shortOf(t));
            m.put("typeColor", t.getColor());
        }
        m.put("fromDate", r.getFromDate());
        m.put("toDate", r.getToDate());
        m.put("dayPart", r.getDayPart());
        m.put("dayPartLabel", options.find(DAY_PART, r.getDayPart()).map(o -> i18n.optionLabel(o, lang)).orElse(r.getDayPart()));
        m.put("days", r.getDays());
        m.put("paidDays", r.getPaidDays());
        m.put("unpaidDays", r.getUnpaidDays());
        m.put("reason", r.getReason());
        m.put("hasDocument", r.getDocumentKey() != null);
        m.put("status", r.getStatus());
        m.put("statusLabel", options.find(STATUS_LIST, r.getStatus()).map(o -> i18n.optionLabel(o, lang)).orElse(r.getStatus()));
        m.put("statusColor", options.meta(STATUS_LIST, r.getStatus()).path("color").asText(null));
        m.put("decisionNote", r.getDecisionNote());
        m.put("cancelReason", r.getCancelReason());
        m.put("decidedAt", r.getDecidedAt());
        if (r.getDecidedBy() != null) {
            m.put("decidedBy", staffRepository.findById(r.getDecidedBy()).map(LeaveService::nameOf).orElse(null));
        }
        m.put("createdAt", r.getCreatedAt());
        LocalDate today = AttendanceRules.today();
        boolean mine = Objects.equals(access.me().staffId(), r.getStaffId());
        m.put("canCancel", mine && (PENDING.equals(r.getStatus()) || APPROVED.equals(r.getStatus())));
        m.put("cancelNeedsApproval", APPROVED.equals(r.getStatus()) && !r.getFromDate().isAfter(today));
        if (withDays) {
            m.put("dates", leaveDays.findByRequestIdOrderByLeaveDateAsc(r.getRequestId()).stream().map(d -> {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("date", d.getLeaveDate());
                x.put("fraction", d.getFraction());
                x.put("paid", d.getPaidFraction());
                return x;
            }).toList());
        }
        return m;
    }

    // ── Working out a request ───────────────────────────────────────

    public record LeaveInput(Long leaveTypeId, LocalDate fromDate, LocalDate toDate, String dayPart, String reason,
                             Boolean acceptUnpaid) {}

    /** What a request would be: the dates it covers, paid / unpaid split and the rules it must meet. */
    record Plan(Staff staff, LeaveType type, List<LeaveRules.DayShare> days, double[] paid, double total,
                double paidTotal, double unpaidTotal, LeaveBalanceService.Balance balance, boolean docRequired,
                List<LocalDate> skippedOffDays, String dayPart) {}

    private Plan plan(Staff s, LeaveInput in, Long exceptRequestId, boolean checkWindow) {
        if (in.leaveTypeId() == null) throw invalid("Choose the leave type");
        LeaveType t = setup.type(in.leaveTypeId(), s.getCompanyId());
        if (!eligible(t, s)) throw invalid("You cannot take this leave type");
        if (in.fromDate() == null) throw invalid("Choose the from date");
        LocalDate to = in.toDate() == null ? in.fromDate() : in.toDate();
        if (to.isBefore(in.fromDate())) throw invalid("To date is before from date");
        if (to.getYear() != in.fromDate().getYear()) throw invalid("Apply separately for each year");
        LocalDate today = AttendanceRules.today();
        if (checkWindow && in.fromDate().isBefore(today.minusDays(MAX_DAYS_BACK))) throw invalid("Leave can be applied only for the last 31 days");
        if (checkWindow && to.isAfter(today.plusDays(MAX_DAYS_AHEAD))) throw invalid("Leave can be applied up to one year ahead");
        if (in.fromDate().plusDays(MAX_LENGTH_DAYS).isBefore(to)) throw invalid("One request can be at most 200 days");
        if (s.getJoiningDate() != null && in.fromDate().isBefore(s.getJoiningDate())) throw invalid("This date is before your joining date");
        String part = in.dayPart() == null || in.dayPart().isBlank() ? LeaveRules.FULL : in.dayPart().trim().toUpperCase();
        if (!options.isValid(DAY_PART, part)) throw invalid("Choose full day or a half");
        if (!LeaveRules.FULL.equals(part)) {
            if (!to.equals(in.fromDate())) throw invalid("Half day leave is for one date only");
            if (Boolean.FALSE.equals(t.getHalfDayAllowed())) throw invalid("This leave type cannot be taken for half a day");
        }
        Set<LocalDate> off = attendance.offDays(s, in.fromDate(), to);
        boolean countOff = Boolean.TRUE.equals(t.getCountOffDays());
        List<LeaveRules.DayShare> days = LeaveRules.leaveDays(in.fromDate(), to, part, off, countOff, s.getJoiningDate(), s.getExitDate());
        List<LocalDate> skipped = new ArrayList<>();
        if (!countOff) for (LocalDate d = in.fromDate(); !d.isAfter(to); d = d.plusDays(1)) if (off.contains(d)) skipped.add(d);
        if (days.isEmpty()) throw invalid("These dates are holidays or week offs; no leave is needed");
        LeaveBalanceService.Balance b = balances.balance(s, t, in.fromDate().getYear(), to, exceptRequestId);
        boolean paidType = Boolean.TRUE.equals(t.getPaid());
        boolean unlimited = Boolean.TRUE.equals(t.getUnlimited());
        double available = b.available() == null ? 0 : Math.max(0, b.available());
        double[] paid = LeaveRules.splitPaid(days, available, paidType, unlimited);
        double total = LeaveRules.total(days);
        double paidTotal = 0;
        for (double p : paid) paidTotal += p;
        boolean docRequired = t.getDocAfterDays() != null && t.getDocAfterDays() > 0 && total > t.getDocAfterDays();
        return new Plan(s, t, days, paid, total, round2(paidTotal), round2(total - paidTotal), b, docRequired, skipped, part);
    }

    /** Overlap with the person's other active requests (a first half and a second half may share a date). */
    private void checkOverlap(Staff s, Plan p, Long exceptRequestId) {
        LocalDate from = p.days().get(0).date();
        LocalDate to = p.days().get(p.days().size() - 1).date();
        for (Object[] row : leaveDays.forStaff(s.getStaffId(), from, to, ACTIVE)) {
            LeaveDay d = (LeaveDay) row[0];
            LeaveRequest r = (LeaveRequest) row[1];
            if (exceptRequestId != null && exceptRequestId.equals(r.getRequestId())) continue;
            boolean mine = p.days().stream().anyMatch(x -> x.date().equals(d.getLeaveDate()));
            if (!mine) continue;
            boolean halves = !LeaveRules.FULL.equals(p.dayPart()) && !LeaveRules.FULL.equals(r.getDayPart())
                    && !p.dayPart().equals(r.getDayPart());
            if (!halves) throw invalid("You already have leave on one of these dates");
        }
    }

    Map<String, Object> planView(Plan p, String lang) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("leaveTypeId", p.type().getLeaveTypeId());
        m.put("typeName", setup.nameOf(p.type(), lang));
        m.put("days", round2(p.total()));
        m.put("paidDays", p.paidTotal());
        m.put("unpaidDays", p.unpaidTotal());
        m.put("balance", balances.balanceView(p.balance(), lang));
        Double before = p.balance().available();
        m.put("availableBefore", before);
        m.put("availableAfter", before == null ? null : round2(before - p.paidTotal()));
        m.put("docRequired", p.docRequired());
        m.put("skippedOffDays", p.skippedOffDays());
        List<Map<String, Object>> dates = new ArrayList<>();
        for (int i = 0; i < p.days().size(); i++) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("date", p.days().get(i).date());
            x.put("fraction", p.days().get(i).fraction());
            x.put("paid", p.paid()[i]);
            dates.add(x);
        }
        m.put("dates", dates);
        List<String> warnings = new ArrayList<>();
        if (Boolean.TRUE.equals(p.type().getPaid()) && p.unpaidTotal() > 0) {
            warnings.add(i18n.message("Not enough balance: the extra days will be unpaid", lang));
        }
        if (p.docRequired()) warnings.add(i18n.message("A document is needed for this many days", lang));
        m.put("warnings", warnings);
        return m;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> preview(LeaveInput in) {
        Staff me = balances.meStaff();
        Plan p = plan(me, in, null, true);
        checkOverlap(me, p, null);
        return planView(p, Lang.current());
    }

    // ── Apply ───────────────────────────────────────────────────────

    @Transactional
    public Map<String, Object> apply(LeaveInput in, MultipartFile document) {
        Staff me = balances.meStaff();
        Plan p = plan(me, in, null, true);
        checkOverlap(me, p, null);
        if (in.reason() == null || in.reason().isBlank()) throw invalid("Write the reason");
        boolean hasDoc = document != null && !document.isEmpty();
        if (p.docRequired() && !hasDoc) throw invalid("Attach a document (like a doctor's note) for this many days");
        if (Boolean.TRUE.equals(p.type().getPaid()) && p.unpaidTotal() > 0 && !Boolean.TRUE.equals(in.acceptUnpaid())) {
            throw invalid("Not enough balance: the extra days will be unpaid. Agree to continue");
        }
        LeaveRequest r = new LeaveRequest();
        r.setCompanyId(me.getCompanyId());
        r.setStaffId(me.getStaffId());
        r.setLeaveTypeId(p.type().getLeaveTypeId());
        r.setFromDate(in.fromDate());
        r.setToDate(in.toDate() == null ? in.fromDate() : in.toDate());
        r.setDayPart(p.dayPart());
        r.setReason(trim(in.reason(), 500));
        r.setStatus(PENDING);
        r.setCreatedAt(LocalDateTime.now());
        r.setUpdatedAt(r.getCreatedAt());
        setTotals(r, p);
        if (hasDoc) r.setDocumentKey(uploadDocument(me, document));
        r = requests.save(r);
        saveDays(r, p);
        return view(r, me, p.type(), Lang.current(), true);
    }

    private static void setTotals(LeaveRequest r, Plan p) {
        r.setDays(round2(p.total()));
        r.setPaidDays(p.paidTotal());
        r.setUnpaidDays(p.unpaidTotal());
    }

    private void saveDays(LeaveRequest r, Plan p) {
        List<LeaveDay> old = leaveDays.findByRequestIdOrderByLeaveDateAsc(r.getRequestId());
        if (!old.isEmpty()) leaveDays.deleteAll(old);
        for (int i = 0; i < p.days().size(); i++) {
            LeaveDay d = new LeaveDay();
            d.setRequestId(r.getRequestId());
            d.setCompanyId(r.getCompanyId());
            d.setStaffId(r.getStaffId());
            d.setLeaveDate(p.days().get(i).date());
            d.setFraction(p.days().get(i).fraction());
            d.setPaidFraction(p.paid()[i]);
            leaveDays.save(d);
        }
    }

    private String uploadDocument(Staff me, MultipartFile doc) {
        if (doc.getSize() > MAX_DOC_BYTES) throw invalid("Document must be 10 MB or smaller");
        String ct = doc.getContentType() == null ? "" : doc.getContentType();
        if (!ct.isEmpty() && !ct.startsWith("image/") && !ct.equals("application/pdf") && !ct.equals("application/octet-stream")) {
            throw invalid("Document must be a photo or a PDF");
        }
        try {
            S3UploadResult up = s3.uploadFile(doc, StaffService.PROFILE_IMAGE_CONFIG_KEY, "leave/" + me.getStaffId() + "/");
            return up.getS3Key();
        } catch (Exception e) {
            log.error("Leave document upload failed for staff {}", me.getStaffId(), e);
            throw new CustomValidationException(CommonStatusCode.INTERNAL_SERVER_ERROR, "Could not upload the document");
        }
    }

    // ── Lists ───────────────────────────────────────────────────────

    /** {@code mine}: the user's own requests. Otherwise the requests of the people they may approve. */
    @Transactional(readOnly = true)
    public Map<String, Object> list(boolean mine, String status) {
        AccessScopeService.Me me = access.me();
        String lang = Lang.current();
        String st = status == null || status.isBlank() ? null : status.trim().toUpperCase();
        List<LeaveRequest> rows;
        if (mine) {
            rows = requests.findByStaffIdOrderByRequestIdDesc(me.staffId());
        } else {
            Set<Long> visible = access.visibleOwnerIds(PERM_APPROVE);
            if (visible != null && visible.isEmpty()) throw forbidden();
            if (me.companyId() == null) throw invalid("Set up your company first");
            rows = requests.findByCompanyIdOrderByRequestIdDesc(me.companyId()).stream()
                    .filter(q -> visible == null || visible.contains(q.getStaffId()))
                    .filter(q -> !q.getStaffId().equals(me.staffId()) || me.owner())
                    .toList();
        }
        Map<Long, Staff> people = new HashMap<>();
        Map<Long, LeaveType> types = new HashMap<>();
        List<Map<String, Object>> out = new ArrayList<>();
        int waiting = 0;
        for (LeaveRequest q : rows) {
            boolean open = PENDING.equals(q.getStatus()) || CANCEL_REQUESTED.equals(q.getStatus());
            if (open) waiting++;
            if (st != null && !("OPEN".equals(st) ? open : st.equals(q.getStatus()))) continue;
            if (out.size() >= 200) continue;
            Staff s = people.computeIfAbsent(q.getStaffId(), id -> staffRepository.findById(id).orElse(null));
            LeaveType t = types.computeIfAbsent(q.getLeaveTypeId(), id -> setup.type(id, q.getCompanyId()));
            out.add(view(q, s, t, lang, false));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requests", out);
        m.put("waiting", waiting);
        return m;
    }

    private LeaveRequest request(Long id) {
        LeaveRequest r = requests.findById(id).orElseThrow(() -> notFound("Leave request not found"));
        Staff s = balances.staff(r.getStaffId());
        if (!Objects.equals(access.me().staffId(), s.getStaffId())) {
            if (!access.canAccess(PERM_APPROVE, s.getStaffId(), s.getCompanyId())) {
                access.require(PERM_READ, s.getStaffId(), s.getCompanyId());
            }
        }
        return r;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> get(Long id) {
        LeaveRequest r = request(id);
        Staff s = balances.staff(r.getStaffId());
        LeaveType t = setup.type(r.getLeaveTypeId(), r.getCompanyId());
        Map<String, Object> m = view(r, s, t, Lang.current(), true);
        boolean mine = Objects.equals(access.me().staffId(), s.getStaffId());
        boolean decider = (!mine || access.me().owner()) && access.canAccess(PERM_APPROVE, s.getStaffId(), s.getCompanyId());
        m.put("canDecide", decider && (PENDING.equals(r.getStatus()) || CANCEL_REQUESTED.equals(r.getStatus())));
        if (decider && PENDING.equals(r.getStatus())) {
            // what the balance looks like now, for the manager
            LeaveBalanceService.Balance b = balances.balance(s, t, r.getFromDate().getYear(), r.getToDate(), r.getRequestId());
            m.put("balanceNow", balances.balanceView(b, Lang.current()));
        }
        return m;
    }

    @Transactional(readOnly = true)
    public byte[] document(Long id) {
        LeaveRequest r = request(id);
        if (r.getDocumentKey() == null) return null;
        return s3.downloadFile(r.getDocumentKey(), StaffService.PROFILE_IMAGE_CONFIG_KEY);
    }

    // ── Decisions ───────────────────────────────────────────────────

    /** Managers decide; nobody decides their own request except the company owner (who has no manager). */
    private Staff requireDecider(LeaveRequest r) {
        AccessScopeService.Me me = access.me();
        Staff s = balances.staff(r.getStaffId());
        if (r.getStaffId().equals(me.staffId()) && !me.owner() && !me.superAdmin()) {
            throw invalid("Your manager has to approve your own request");
        }
        access.require(PERM_APPROVE, s.getStaffId(), s.getCompanyId());
        return s;
    }

    public record Decision(String note) {}

    private static String note(Decision d) {
        return d == null ? null : trim(d.note(), 500);
    }

    /** Approves: the split is worked out again with today's balance and the paid days leave the balance. */
    @Transactional
    public Map<String, Object> approve(Long id, Decision d) {
        LeaveRequest r = request(id);
        if (!PENDING.equals(r.getStatus())) throw invalid("This request is already decided");
        Staff s = requireDecider(r);
        LeaveType t = setup.type(r.getLeaveTypeId(), r.getCompanyId());
        Plan p = plan(s, new LeaveInput(t.getLeaveTypeId(), r.getFromDate(), r.getToDate(), r.getDayPart(), r.getReason(), true),
                r.getRequestId(), false);
        checkOverlap(s, p, r.getRequestId());
        setTotals(r, p);
        saveDays(r, p);
        Long by = access.me().staffId();
        balances.post(s, t, r.getFromDate().getYear(), r.getFromDate(), LeaveBalanceService.TAKEN, -r.getPaidDays(),
                "LR-" + r.getRequestId(), null, null, by);
        r.setStatus(APPROVED);
        r.setDecidedBy(by);
        r.setDecidedAt(LocalDateTime.now());
        r.setDecisionNote(note(d));
        r.setUpdatedAt(LocalDateTime.now());
        return view(requests.save(r), s, t, Lang.current(), true);
    }

    @Transactional
    public Map<String, Object> reject(Long id, Decision d) {
        LeaveRequest r = request(id);
        if (!PENDING.equals(r.getStatus())) throw invalid("This request is already decided");
        Staff s = requireDecider(r);
        if (d == null || d.note() == null || d.note().isBlank()) throw invalid("Write why it is rejected");
        r.setStatus(REJECTED);
        r.setDecidedBy(access.me().staffId());
        r.setDecidedAt(LocalDateTime.now());
        r.setDecisionNote(note(d));
        r.setUpdatedAt(LocalDateTime.now());
        return view(requests.save(r), s, setup.type(r.getLeaveTypeId(), r.getCompanyId()), Lang.current(), true);
    }

    public record CancelRequest(String reason) {}

    /**
     * The person cancels: a waiting request or an approved leave that has not started goes at
     * once (days return to the balance); a leave already started needs the manager to agree.
     */
    @Transactional
    public Map<String, Object> cancel(Long id, CancelRequest c) {
        LeaveRequest r = request(id);
        if (!Objects.equals(access.me().staffId(), r.getStaffId())) throw forbidden();
        Staff s = balances.staff(r.getStaffId());
        LeaveType t = setup.type(r.getLeaveTypeId(), r.getCompanyId());
        String reason = c == null ? null : trim(c.reason(), 500);
        LocalDate today = AttendanceRules.today();
        if (PENDING.equals(r.getStatus())) {
            r.setStatus(CANCELLED);
        } else if (APPROVED.equals(r.getStatus())) {
            if (r.getFromDate().isAfter(today)) {
                giveBack(s, t, r, r.getStaffId());
                r.setStatus(CANCELLED);
            } else {
                if (reason == null) throw invalid("Write why you want to cancel");
                r.setStatus(CANCEL_REQUESTED);
            }
        } else {
            throw invalid("This request cannot be cancelled");
        }
        r.setCancelReason(reason);
        r.setUpdatedAt(LocalDateTime.now());
        return view(requests.save(r), s, t, Lang.current(), true);
    }

    private void giveBack(Staff s, LeaveType t, LeaveRequest r, Long by) {
        double paid = r.getPaidDays() == null ? 0 : r.getPaidDays();
        balances.post(s, t, r.getFromDate().getYear(), AttendanceRules.today(), LeaveBalanceService.RETURNED, paid,
                "LR-" + r.getRequestId() + "-R", null, null, by);
    }

    /** Manager agrees to cancel a leave that already started: days return to the balance. */
    @Transactional
    public Map<String, Object> approveCancel(Long id, Decision d) {
        LeaveRequest r = request(id);
        if (!CANCEL_REQUESTED.equals(r.getStatus())) throw invalid("No cancel is waiting on this request");
        Staff s = requireDecider(r);
        LeaveType t = setup.type(r.getLeaveTypeId(), r.getCompanyId());
        giveBack(s, t, r, access.me().staffId());
        r.setStatus(CANCELLED);
        r.setDecidedBy(access.me().staffId());
        r.setDecidedAt(LocalDateTime.now());
        if (d != null && d.note() != null && !d.note().isBlank()) r.setDecisionNote(note(d));
        r.setUpdatedAt(LocalDateTime.now());
        return view(requests.save(r), s, t, Lang.current(), true);
    }

    /** Manager says no to the cancel: the leave stays approved. */
    @Transactional
    public Map<String, Object> rejectCancel(Long id, Decision d) {
        LeaveRequest r = request(id);
        if (!CANCEL_REQUESTED.equals(r.getStatus())) throw invalid("No cancel is waiting on this request");
        Staff s = requireDecider(r);
        r.setStatus(APPROVED);
        if (d != null && d.note() != null && !d.note().isBlank()) r.setDecisionNote(note(d));
        r.setUpdatedAt(LocalDateTime.now());
        return view(requests.save(r), s, setup.type(r.getLeaveTypeId(), r.getCompanyId()), Lang.current(), true);
    }

    // ── My leave screen ─────────────────────────────────────────────

    @Transactional(readOnly = true)
    public Map<String, Object> me() {
        Staff me = balances.meStaff();
        String lang = Lang.current();
        int year = AttendanceRules.today().getYear();
        Map<Long, LeaveType> types = new HashMap<>();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("year", year);
        m.put("balances", balances.balancesOf(me, year, lang));
        m.put("requests", requests.findByStaffIdOrderByRequestIdDesc(me.getStaffId()).stream().limit(50)
                .map(r -> view(r, null, types.computeIfAbsent(r.getLeaveTypeId(), id -> setup.type(id, r.getCompanyId())), lang, false))
                .toList());
        m.put("canApprove", access.holds(PERM_APPROVE));
        m.put("canRead", access.holds(PERM_READ));
        m.put("canConfig", access.holds(PERM_CONFIG));
        return m;
    }

    // ── Team leave calendar ─────────────────────────────────────────

    /** Who is on leave in a month (approved, waiting and cancel-waiting), for the people the viewer may see. */
    @Transactional(readOnly = true)
    public Map<String, Object> calendar(String month) {
        AccessScopeService.Me me = access.me();
        if (me.companyId() == null) throw invalid("Set up your company first");
        YearMonth ym;
        try {
            ym = month == null || month.isBlank() ? YearMonth.from(AttendanceRules.today()) : YearMonth.parse(month.trim());
        } catch (DateTimeParseException e) {
            throw invalid("Choose a valid month");
        }
        Set<Long> visible = access.visibleOwnerIds(PERM_READ);
        boolean onlyMe = visible != null && visible.isEmpty();
        String lang = Lang.current();
        LocalDate from = ym.atDay(1);
        LocalDate to = ym.atEndOfMonth();
        Map<Long, Staff> people = new HashMap<>();
        Map<Long, LeaveType> types = new HashMap<>();
        List<Map<String, Object>> list = new ArrayList<>();
        Map<LocalDate, Integer> perDay = new TreeMap<>();
        for (LeaveRequest r : requests.overlapping(me.companyId(), from, to, ACTIVE)) {
            if (onlyMe && !r.getStaffId().equals(me.staffId())) continue;
            if (!onlyMe && visible != null && !visible.contains(r.getStaffId()) && !r.getStaffId().equals(me.staffId())) continue;
            Staff s = people.computeIfAbsent(r.getStaffId(), id -> staffRepository.findById(id).orElse(null));
            LeaveType t = types.computeIfAbsent(r.getLeaveTypeId(), id -> setup.type(id, r.getCompanyId()));
            Map<String, Object> v = view(r, s, t, lang, true);
            list.add(v);
            if (!PENDING.equals(r.getStatus())) {
                for (LeaveDay d : leaveDays.findByRequestIdOrderByLeaveDateAsc(r.getRequestId())) {
                    if (!d.getLeaveDate().isBefore(from) && !d.getLeaveDate().isAfter(to)) perDay.merge(d.getLeaveDate(), 1, Integer::sum);
                }
            }
        }
        List<Map<String, Object>> holidayList = new ArrayList<>();
        for (Holiday h : holidays.between(me.companyId(), from, to)) holidayList.add(holidays.view(h, lang));
        List<Map<String, Object>> days = new ArrayList<>();
        for (var e : perDay.entrySet()) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("date", e.getKey());
            x.put("onLeave", e.getValue());
            days.add(x);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("month", ym.toString());
        m.put("requests", list);
        m.put("days", days);
        m.put("holidays", holidayList);
        m.put("team", !onlyMe);
        return m;
    }
}
