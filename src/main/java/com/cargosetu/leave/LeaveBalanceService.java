package com.cargosetu.leave;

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

import static com.cargosetu.leave.LeaveRules.round2;
import static com.cargosetu.leave.LeaveSetupService.*;

/**
 * Leave balances. Credits by accrual and carry forward are worked out on read; leave taken,
 * returned, HR changes and comp off earned come from the ledger, which is only ever added to.
 */
@Service
public class LeaveBalanceService {

    public static final String KIND_LIST = "LEAVE_LEDGER_KIND";
    public static final String TAKEN = "TAKEN";
    public static final String RETURNED = "RETURNED";
    public static final String ADJUST = "ADJUST";
    public static final String COMP_OFF_EARNED = "COMP_OFF_EARNED";
    /** Carry forward is replayed for at most this many earlier years. */
    private static final int MAX_YEARS_BACK = 5;

    private final LeaveLedgerRepository ledger;
    private final LeaveRequestRepository requests;
    private final LeaveSetupService setup;
    private final StaffRepository staffRepository;
    private final AttendanceService attendance;
    private final AccessScopeService access;
    private final OptionListService options;
    private final I18nService i18n;

    public LeaveBalanceService(LeaveLedgerRepository ledger, LeaveRequestRepository requests, LeaveSetupService setup,
                               StaffRepository staffRepository, AttendanceService attendance, AccessScopeService access,
                               OptionListService options, I18nService i18n) {
        this.ledger = ledger;
        this.requests = requests;
        this.setup = setup;
        this.staffRepository = staffRepository;
        this.attendance = attendance;
        this.access = access;
        this.options = options;
        this.i18n = i18n;
    }

    Staff staff(Long staffId) {
        return staffRepository.findByStaffIdAndIsDeleted(staffId, false).orElseThrow(() -> notFound("Staff not found"));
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

    // ── Balance arithmetic ──────────────────────────────────────────

    /** One type's balance for a year (or, for comp off, right now). */
    public record Balance(LeaveType type, int year, double accrued, double carried, double taken, double adjusted,
                          double earned, double expired, double pending, Double balance, Double available,
                          LocalDate nextExpiry, double nextExpiryDays) {}

    private int floorYear(Staff s, LeaveType t, int year) {
        int floor = year - MAX_YEARS_BACK;
        if (s.getJoiningDate() != null) floor = Math.max(floor, s.getJoiningDate().getYear());
        if (t.getCreatedAt() != null) floor = Math.max(floor, t.getCreatedAt().getYear());
        return floor;
    }

    private double accruedFor(Staff s, LeaveType t, int year, LocalDate asOf, Map<Integer, Double> workedCache) {
        LeaveRules.Policy p = LeaveRules.Policy.of(t);
        double worked = 0;
        if (LeaveRules.PER_DAYS_WORKED.equals(p.accrual())) {
            worked = workedCache.computeIfAbsent(year, y -> {
                LocalDate today = AttendanceRules.today();
                LocalDate end = LocalDate.of(y, 12, 31);
                if (end.isAfter(today)) end = today;
                LocalDate start = LocalDate.of(y, 1, 1);
                return end.isBefore(start) ? 0d : attendance.workedDays(s.getStaffId(), start, end);
            });
        }
        return LeaveRules.accrued(p, year, s.getJoiningDate(), asOf, worked);
    }

    private static double sumYear(List<LeaveLedgerEntry> rows, int year) {
        double t = 0;
        for (LeaveLedgerEntry e : rows) if (e.getLeaveYear() == year) t += e.getDays();
        return t;
    }

    /** Closing balance of a past year (whole-year accrual), used for carry forward. */
    private double closing(Staff s, LeaveType t, int year, List<LeaveLedgerEntry> rows, Map<Integer, Double> workedCache, int floor) {
        if (year < floor) return 0;
        double carried = carriedInto(s, t, year, rows, workedCache, floor);
        return carried + accruedFor(s, t, year, LocalDate.of(year, 12, 31), workedCache) + sumYear(rows, year);
    }

    private double carriedInto(Staff s, LeaveType t, int year, List<LeaveLedgerEntry> rows, Map<Integer, Double> workedCache, int floor) {
        double max = LeaveRules.nz(t.getCarryForwardMax());
        if (max <= 0 || year - 1 < floor) return 0;
        return LeaveRules.carryForward(closing(s, t, year - 1, rows, workedCache, floor), max);
    }

    /** Pending (not yet approved) paid days of this type in the year, held back from "available". */
    private double pendingPaid(Staff s, LeaveType t, Integer year, Long exceptRequestId) {
        double sum = 0;
        for (LeaveRequest r : requests.findByStaffIdAndLeaveTypeIdAndStatusIn(s.getStaffId(), t.getLeaveTypeId(), List.of(LeaveService.PENDING))) {
            if (exceptRequestId != null && exceptRequestId.equals(r.getRequestId())) continue;
            if (year != null && r.getFromDate().getYear() != year) continue;
            sum += r.getPaidDays() == null ? 0 : r.getPaidDays();
        }
        return sum;
    }

    /**
     * Balance of a type for {@code year} as of {@code asOf} (monthly credits count up to that
     * month). {@code exceptRequestId} leaves that request out of "pending" (when re-checking it).
     */
    @Transactional(readOnly = true)
    public Balance balance(Staff s, LeaveType t, int year, LocalDate asOf, Long exceptRequestId) {
        List<LeaveLedgerEntry> rows = ledger.findByStaffIdAndLeaveTypeIdOrderByEntryDateAscEntryIdAsc(s.getStaffId(), t.getLeaveTypeId());
        if (Boolean.TRUE.equals(t.getCompOff())) return compOffBalance(s, t, rows, asOf, exceptRequestId);
        double taken = 0;
        double adjusted = 0;
        for (LeaveLedgerEntry e : rows) {
            if (e.getLeaveYear() != year) continue;
            if (TAKEN.equals(e.getKind()) || RETURNED.equals(e.getKind())) taken -= e.getDays();
            else adjusted += e.getDays();
        }
        if (Boolean.TRUE.equals(t.getUnlimited()) || !Boolean.TRUE.equals(t.getPaid())) {
            return new Balance(t, year, 0, 0, round2(takenDays(s, t, year)), round2(adjusted), 0, 0, 0, null, null, null, 0);
        }
        Map<Integer, Double> workedCache = new HashMap<>();
        int floor = floorYear(s, t, year);
        double accrued = accruedFor(s, t, year, asOf, workedCache);
        double carried = carriedInto(s, t, year, rows, workedCache, floor);
        double pending = pendingPaid(s, t, year, exceptRequestId);
        double bal = carried + accrued - taken + adjusted;
        return new Balance(t, year, round2(accrued), round2(carried), round2(taken), round2(adjusted), 0, 0,
                round2(pending), round2(bal), round2(bal - pending), null, 0);
    }

    /** Unpaid / unlimited types keep no balance: count the approved days instead. */
    private double takenDays(Staff s, LeaveType t, int year) {
        double sum = 0;
        for (LeaveRequest r : requests.findByStaffIdAndLeaveTypeIdAndStatusIn(s.getStaffId(), t.getLeaveTypeId(), LeaveDayLookup.ON_CALENDAR)) {
            if (r.getFromDate().getYear() == year) sum += r.getDays() == null ? 0 : r.getDays();
        }
        return sum;
    }

    private Balance compOffBalance(Staff s, LeaveType t, List<LeaveLedgerEntry> rows, LocalDate asOf, Long exceptRequestId) {
        List<LeaveRules.CompOffMove> moves = new ArrayList<>();
        Map<String, double[]> netByRequest = new LinkedHashMap<>();
        Map<String, LocalDate> dateByRequest = new HashMap<>();
        double adjusted = 0;
        int validity = t.getValidityDays() == null ? 60 : t.getValidityDays();
        for (LeaveLedgerEntry e : rows) {
            if (TAKEN.equals(e.getKind()) || RETURNED.equals(e.getKind())) {
                String base = e.getRefKey().endsWith("-R") ? e.getRefKey().substring(0, e.getRefKey().length() - 2) : e.getRefKey();
                netByRequest.computeIfAbsent(base, k -> new double[1])[0] += e.getDays();
                if (TAKEN.equals(e.getKind())) dateByRequest.put(base, e.getEntryDate());
                continue;
            }
            if (ADJUST.equals(e.getKind())) adjusted += e.getDays();
            LocalDate exp = e.getExpiresOn();
            if (exp == null && e.getDays() > 0) exp = e.getEntryDate().plusDays(validity);
            moves.add(new LeaveRules.CompOffMove(e.getEntryDate(), e.getDays(), exp));
        }
        for (var en : netByRequest.entrySet()) {
            double net = en.getValue()[0];
            if (net < 0) {
                LocalDate d = dateByRequest.getOrDefault(en.getKey(), asOf);
                moves.add(new LeaveRules.CompOffMove(d, net, null));
            }
        }
        LeaveRules.CompOffBalance b = LeaveRules.compOff(moves, asOf);
        double pending = pendingPaid(s, t, null, exceptRequestId);
        return new Balance(t, asOf.getYear(), 0, 0, b.used(), round2(adjusted), b.earned(), b.expired(), round2(pending),
                b.available(), round2(b.available() - pending), b.nextExpiry(), b.nextExpiryDays());
    }

    Map<String, Object> balanceView(Balance b, String lang) {
        LeaveType t = b.type();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("leaveTypeId", t.getLeaveTypeId());
        m.put("code", t.getCode());
        m.put("name", setup.nameOf(t, lang));
        m.put("short", setup.shortOf(t));
        m.put("color", t.getColor());
        m.put("paid", Boolean.TRUE.equals(t.getPaid()));
        m.put("unlimited", Boolean.TRUE.equals(t.getUnlimited()) || !Boolean.TRUE.equals(t.getPaid()));
        m.put("compOff", Boolean.TRUE.equals(t.getCompOff()));
        m.put("halfDayAllowed", !Boolean.FALSE.equals(t.getHalfDayAllowed()));
        m.put("docAfterDays", t.getDocAfterDays());
        m.put("year", b.year());
        m.put("accrued", b.accrued());
        m.put("carriedForward", b.carried());
        m.put("taken", b.taken());
        m.put("adjusted", b.adjusted());
        m.put("earned", b.earned());
        m.put("expired", b.expired());
        m.put("pending", b.pending());
        m.put("balance", b.balance());
        m.put("available", b.available());
        m.put("nextExpiry", b.nextExpiry());
        m.put("nextExpiryDays", b.nextExpiryDays());
        m.put("quotaPerYear", t.getQuotaPerYear());
        m.put("accrual", t.getAccrual());
        return m;
    }

    /** Balances of every type the person may take, for a year (default: this year). */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> balancesOf(Staff s, int year, String lang) {
        LocalDate today = AttendanceRules.today();
        LocalDate asOf = year == today.getYear() ? today : LocalDate.of(year, 12, 31);
        List<Map<String, Object>> out = new ArrayList<>();
        for (LeaveType t : setup.companyTypes(s.getCompanyId())) {
            if (!eligible(t, s)) continue;
            out.add(balanceView(balance(s, t, year, asOf, null), lang));
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> balances(Long staffId, Integer year) {
        Staff s = staffId == null ? meStaff() : staff(staffId);
        requireSelfOr(PERM_READ, s);
        int y = year == null ? AttendanceRules.today().getYear() : year;
        String lang = Lang.current();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("staff", attendanceHeader(s));
        m.put("year", y);
        m.put("balances", balancesOf(s, y, lang));
        m.put("canAdjust", access.holds(PERM_CONFIG) && access.canAccess(PERM_CONFIG, s.getStaffId(), s.getCompanyId()));
        return m;
    }

    private Map<String, Object> attendanceHeader(Staff s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("staffId", s.getStaffId());
        String n = ((s.getFirstName() == null ? "" : s.getFirstName()) + " " + (s.getLastName() == null ? "" : s.getLastName())).trim();
        m.put("name", n.isEmpty() ? s.getEmployeeCode() : n);
        m.put("employeeCode", s.getEmployeeCode());
        m.put("joiningDate", s.getJoiningDate());
        return m;
    }

    /** Ledger lines of one type, plus the worked-out lines (credits and carry forward). */
    @Transactional(readOnly = true)
    public Map<String, Object> history(Long staffId, Long leaveTypeId, Integer year) {
        Staff s = staffId == null ? meStaff() : staff(staffId);
        requireSelfOr(PERM_READ, s);
        LeaveType t = setup.type(leaveTypeId, s.getCompanyId());
        int y = year == null ? AttendanceRules.today().getYear() : year;
        String lang = Lang.current();
        LocalDate today = AttendanceRules.today();
        LocalDate asOf = y == today.getYear() ? today : LocalDate.of(y, 12, 31);
        Balance b = balance(s, t, y, asOf, null);
        boolean compOff = Boolean.TRUE.equals(t.getCompOff());
        List<Map<String, Object>> lines = new ArrayList<>();
        for (LeaveLedgerEntry e : ledger.findByStaffIdAndLeaveTypeIdOrderByEntryDateAscEntryIdAsc(s.getStaffId(), t.getLeaveTypeId())) {
            if (!compOff && e.getLeaveYear() != y) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("entryId", e.getEntryId());
            m.put("date", e.getEntryDate());
            m.put("kind", e.getKind());
            m.put("kindLabel", options.find(KIND_LIST, e.getKind()).map(o -> i18n.optionLabel(o, lang)).orElse(e.getKind()));
            m.put("days", e.getDays());
            m.put("expiresOn", e.getExpiresOn());
            m.put("note", e.getNote());
            if (e.getCreatedBy() != null && !e.getCreatedBy().equals(s.getStaffId())) {
                m.put("by", staffRepository.findById(e.getCreatedBy()).map(x -> ((x.getFirstName() == null ? "" : x.getFirstName())
                        + " " + (x.getLastName() == null ? "" : x.getLastName())).trim()).orElse(null));
            }
            lines.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("balance", balanceView(b, lang));
        out.put("entries", lines);
        return out;
    }

    // ── HR change ───────────────────────────────────────────────────

    public record AdjustRequest(Long staffId, Long leaveTypeId, Double days, Integer year, String note) {}

    /** Adds or removes days by hand (opening balance, correction). Needs LEAVE_CONFIG over the person. */
    @Transactional
    public Map<String, Object> adjust(AdjustRequest r) {
        if (r.staffId() == null) throw invalid("Choose the staff member");
        Staff s = staff(r.staffId());
        access.require(PERM_CONFIG, s.getStaffId(), s.getCompanyId());
        if (r.leaveTypeId() == null) throw invalid("Choose the leave type");
        LeaveType t = setup.type(r.leaveTypeId(), s.getCompanyId());
        if (!Boolean.TRUE.equals(t.getPaid()) || Boolean.TRUE.equals(t.getUnlimited())) {
            throw invalid("This leave type has no balance to change");
        }
        if (r.days() == null || r.days() == 0) throw invalid("Enter the days to add or remove");
        double days = Math.signum(r.days()) * LeaveRules.halfDown(Math.abs(r.days()));
        if (days == 0 || Math.abs(days) > 366) throw invalid("Days must be in half days, up to 366");
        if (r.note() == null || r.note().isBlank()) throw invalid("Write the reason");
        LocalDate today = AttendanceRules.today();
        int year = r.year() == null ? today.getYear() : r.year();
        if (year < today.getYear() - 1 || year > today.getYear() + 1) throw invalid("Choose this year, last year or next year");
        LeaveLedgerEntry e = new LeaveLedgerEntry();
        e.setCompanyId(s.getCompanyId());
        e.setStaffId(s.getStaffId());
        e.setLeaveTypeId(t.getLeaveTypeId());
        e.setLeaveYear(year);
        e.setEntryDate(year == today.getYear() ? today : LocalDate.of(year, 1, 1));
        e.setKind(ADJUST);
        e.setDays(days);
        e.setRefKey("ADJ-" + UUID.randomUUID());
        if (Boolean.TRUE.equals(t.getCompOff()) && days > 0) {
            e.setExpiresOn(today.plusDays(t.getValidityDays() == null ? 60 : t.getValidityDays()));
        }
        String note = r.note().trim();
        e.setNote(note.length() > 500 ? note.substring(0, 500) : note);
        e.setCreatedBy(access.me().staffId());
        e.setCreatedAt(LocalDateTime.now());
        ledger.save(e);
        return history(s.getStaffId(), t.getLeaveTypeId(), year);
    }

    /** Adds a ledger row unless one with the same reference is already there (retries never count twice). */
    @Transactional
    public void post(Staff s, LeaveType t, int year, LocalDate date, String kind, double days, String ref,
                     LocalDate expiresOn, String note, Long by) {
        if (days == 0) return;
        if (ledger.existsByStaffIdAndLeaveTypeIdAndRefKey(s.getStaffId(), t.getLeaveTypeId(), ref)) return;
        LeaveLedgerEntry e = new LeaveLedgerEntry();
        e.setCompanyId(s.getCompanyId());
        e.setStaffId(s.getStaffId());
        e.setLeaveTypeId(t.getLeaveTypeId());
        e.setLeaveYear(year);
        e.setEntryDate(date);
        e.setKind(kind);
        e.setDays(days);
        e.setRefKey(ref);
        e.setExpiresOn(expiresOn);
        e.setNote(note == null ? null : (note.length() > 500 ? note.substring(0, 500) : note));
        e.setCreatedBy(by);
        e.setCreatedAt(LocalDateTime.now());
        ledger.save(e);
    }
}
