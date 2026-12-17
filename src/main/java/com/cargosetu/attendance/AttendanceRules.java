package com.cargosetu.attendance;

import java.time.*;
import java.util.*;

/**
 * Pure attendance arithmetic, kept free of Spring and the database so it is easy to test:
 * pairing punches, worked / late / early minutes, the day's status, week offs and distances.
 */
public final class AttendanceRules {

    private AttendanceRules() {}

    /** All attendance dates and times are India time. */
    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    public static final String IN = "IN";
    public static final String OUT = "OUT";
    public static final String MARK = "MARK";

    public static final String PRESENT = "PRESENT";
    public static final String HALF_DAY = "HALF_DAY";
    public static final String ABSENT = "ABSENT";
    public static final String WEEK_OFF = "WEEK_OFF";
    public static final String HOLIDAY = "HOLIDAY";
    public static final String NOT_MARKED = "NOT_MARKED";
    public static final String ON_DUTY = "ON_DUTY";
    public static final String ON_LEAVE = "ON_LEAVE";
    public static final String COMP_OFF = "COMP_OFF";
    public static final String UNPAID_LEAVE = "UNPAID_LEAVE";
    public static final String HALF_LEAVE = "HALF_LEAVE";

    /** Statuses where the person worked (fully or half). */
    public static boolean worked(String status) {
        return PRESENT.equals(status) || HALF_DAY.equals(status) || ON_DUTY.equals(status);
    }

    public static boolean leaveStatus(String status) {
        return ON_LEAVE.equals(status) || COMP_OFF.equals(status) || UNPAID_LEAVE.equals(status) || HALF_LEAVE.equals(status);
    }

    public static LocalDateTime now() {
        return LocalDateTime.now(ZONE);
    }

    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    /** Working hours of a shift. An end at or before the start means the shift ends the next day. */
    public record ShiftRule(LocalTime start, LocalTime end, int graceMinutes, int halfDayMinutes,
                            int fullDayMinutes, Set<DayOfWeek> weekOffs) {

        /** Used when a company has no shift yet: 09:30 to 18:30, Sunday off. */
        public static final ShiftRule FALLBACK = new ShiftRule(LocalTime.of(9, 30), LocalTime.of(18, 30), 15, 240, 480,
                EnumSet.of(DayOfWeek.SUNDAY));

        public boolean overnight() {
            return !end.isAfter(start);
        }

        public LocalDateTime startOn(LocalDate workDate) {
            return workDate.atTime(start);
        }

        public LocalDateTime endOn(LocalDate workDate) {
            return overnight() ? workDate.plusDays(1).atTime(end) : workDate.atTime(end);
        }

        public static ShiftRule of(Shift s) {
            if (s == null) return FALLBACK;
            return new ShiftRule(s.getStartTime(), s.getEndTime(),
                    nz(s.getGraceMinutes(), 15), nz(s.getHalfDayMinutes(), 240), nz(s.getFullDayMinutes(), 480),
                    AttendanceRules.weekOffs(s.getWeekOffs()));
        }
    }

    public record PunchTime(String type, LocalDateTime time) {}

    /** What the punches of one day add up to. */
    public record DayResult(LocalDateTime firstIn, LocalDateTime lastOut, boolean openIn, int workedMinutes,
                            int lateMinutes, int earlyMinutes, String status) {}

    private static int nz(Integer v, int dflt) {
        return v == null ? dflt : v;
    }

    /** "SAT,SUN" -> {SATURDAY, SUNDAY}. Unknown codes are skipped. */
    public static Set<DayOfWeek> weekOffs(String csv) {
        Set<DayOfWeek> out = EnumSet.noneOf(DayOfWeek.class);
        if (csv == null || csv.isBlank()) return out;
        for (String part : csv.split(",")) {
            DayOfWeek d = dayOf(part.trim());
            if (d != null) out.add(d);
        }
        return out;
    }

    /** WEEK_DAY code (MON .. SUN) to DayOfWeek, or null. */
    public static DayOfWeek dayOf(String code) {
        if (code == null || code.length() < 3) return null;
        String c = code.substring(0, 3).toUpperCase(Locale.ROOT);
        for (DayOfWeek d : DayOfWeek.values()) {
            if (d.name().startsWith(c)) return d;
        }
        return null;
    }

    public static String codeOf(DayOfWeek d) {
        return d.name().substring(0, 3);
    }

    /**
     * Pairs punches in time order: an IN opens, the next OUT closes and adds the minutes between.
     * A second IN while open and an OUT with nothing open are ignored. A day still open counts as
     * PRESENT (the person is at work); otherwise full-day minutes make PRESENT, half-day minutes
     * HALF_DAY, and less is ABSENT.
     */
    public static DayResult compute(List<PunchTime> punches, ShiftRule shift, LocalDate workDate) {
        List<PunchTime> sorted = new ArrayList<>(punches == null ? List.of() : punches);
        sorted.removeIf(p -> p == null || p.time() == null || !(IN.equals(p.type()) || OUT.equals(p.type())));
        sorted.sort(Comparator.comparing(PunchTime::time));
        LocalDateTime firstIn = null;
        LocalDateTime lastOut = null;
        LocalDateTime open = null;
        long worked = 0;
        for (PunchTime p : sorted) {
            if (IN.equals(p.type())) {
                if (open != null) continue;
                open = p.time();
                if (firstIn == null) firstIn = open;
            } else if (open != null) {
                worked += Math.max(0, Duration.between(open, p.time()).toMinutes());
                lastOut = p.time();
                open = null;
            }
        }
        ShiftRule rule = shift == null ? ShiftRule.FALLBACK : shift;
        int late = 0;
        if (firstIn != null) {
            LocalDateTime start = rule.startOn(workDate);
            if (firstIn.isAfter(start.plusMinutes(rule.graceMinutes()))) {
                late = (int) Duration.between(start, firstIn).toMinutes();
            }
        }
        int early = 0;
        if (open == null && lastOut != null) {
            LocalDateTime end = rule.endOn(workDate);
            if (lastOut.isBefore(end)) early = (int) Duration.between(lastOut, end).toMinutes();
        }
        String status;
        if (firstIn == null) status = ABSENT;
        else if (open != null || worked >= rule.fullDayMinutes()) status = PRESENT;
        else if (worked >= rule.halfDayMinutes()) status = HALF_DAY;
        else status = ABSENT;
        return new DayResult(firstIn, lastOut, open != null, (int) worked, late, early, status);
    }

    /** Distance in metres between two points on Earth (haversine). */
    public static double distanceMetres(double lat1, double lng1, double lat2, double lng2) {
        double r = 6_371_000d;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /** When an open punch-in gets closed by the system: shift end plus the grace the company set. */
    public static LocalDateTime autoCloseAt(ShiftRule shift, LocalDate workDate, int afterMinutes) {
        return shift.endOn(workDate).plusMinutes(Math.max(0, afterMinutes));
    }

    /** "1,4" -> {1, 4}; blank -> empty (every branch). */
    public static Set<Long> ids(String csv) {
        Set<Long> out = new LinkedHashSet<>();
        if (csv == null || csv.isBlank()) return out;
        for (String part : csv.split(",")) {
            try {
                out.add(Long.parseLong(part.trim()));
            } catch (NumberFormatException ignored) {
                // skip bad values
            }
        }
        return out;
    }

    /** True when a holiday limited to {@code branchCsv} covers a staff member of {@code branchId}. */
    public static boolean coversBranch(String branchCsv, Long branchId) {
        Set<Long> ids = ids(branchCsv);
        return ids.isEmpty() || branchId != null && ids.contains(branchId);
    }
}
