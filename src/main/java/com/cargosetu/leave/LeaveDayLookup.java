package com.cargosetu.leave;

import com.cargosetu.attendance.AttendanceRules;
import com.cargosetu.attendance.LeaveDaySource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.*;

/** Gives attendance the approved leave by day (cancel-requested leave still counts until decided). */
@Component
public class LeaveDayLookup implements LeaveDaySource {

    static final List<String> ON_CALENDAR = List.of(LeaveService.APPROVED, LeaveService.CANCEL_REQUESTED);

    private final LeaveDayRepository days;
    private final LeaveTypeRepository types;
    private final LeaveSetupService setup;

    public LeaveDayLookup(LeaveDayRepository days, LeaveTypeRepository types, LeaveSetupService setup) {
        this.days = days;
        this.types = types;
        this.setup = setup;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<LocalDate, LeaveMark> forStaff(Long staffId, LocalDate from, LocalDate to, String lang) {
        Map<LocalDate, LeaveMark> out = new HashMap<>();
        Map<Long, LeaveType> typeCache = new HashMap<>();
        for (Object[] row : days.forStaff(staffId, from, to, ON_CALENDAR)) {
            LeaveDay d = (LeaveDay) row[0];
            LeaveRequest r = (LeaveRequest) row[1];
            merge(out, d.getLeaveDate(), mark(d, r, typeCache, lang));
        }
        return out;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, LeaveMark> forCompany(Integer companyId, LocalDate date, String lang) {
        Map<Long, LeaveMark> out = new HashMap<>();
        Map<Long, LeaveType> typeCache = new HashMap<>();
        for (Object[] row : days.forCompany(companyId, date, date, ON_CALENDAR)) {
            LeaveDay d = (LeaveDay) row[0];
            LeaveRequest r = (LeaveRequest) row[1];
            merge(out, d.getStaffId(), mark(d, r, typeCache, lang));
        }
        return out;
    }

    /** Two half-day leaves on one date (first and second half) make a full day. */
    private static <K> void merge(Map<K, LeaveMark> out, K key, LeaveMark m) {
        LeaveMark old = out.get(key);
        if (old == null) {
            out.put(key, m);
            return;
        }
        double fraction = Math.min(1, old.fraction() + m.fraction());
        double paid = Math.min(fraction, old.paid() + m.paid());
        out.put(key, new LeaveMark(status(fraction, paid, false), fraction, paid, old.typeName() + " + " + m.typeName(),
                old.shortName(), old.color(), old.requestId()));
    }

    static String status(double fraction, double paid, boolean compOff) {
        if (fraction < 1) return AttendanceRules.HALF_LEAVE;
        if (paid <= 0) return AttendanceRules.UNPAID_LEAVE;
        return compOff ? AttendanceRules.COMP_OFF : AttendanceRules.ON_LEAVE;
    }

    private LeaveMark mark(LeaveDay d, LeaveRequest r, Map<Long, LeaveType> typeCache, String lang) {
        LeaveType t = typeCache.computeIfAbsent(r.getLeaveTypeId(), id -> types.findById(id).orElse(null));
        double fraction = d.getFraction() == null ? 1 : d.getFraction();
        double paid = d.getPaidFraction() == null ? 0 : d.getPaidFraction();
        boolean compOff = t != null && Boolean.TRUE.equals(t.getCompOff());
        return new LeaveMark(status(fraction, paid, compOff), fraction, paid,
                t == null ? null : setup.nameOf(t, lang), t == null ? "L" : setup.shortOf(t),
                t == null ? null : t.getColor(), r.getRequestId());
    }
}
