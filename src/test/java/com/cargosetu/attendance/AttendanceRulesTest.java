package com.cargosetu.attendance;

import com.cargosetu.attendance.AttendanceRules.DayResult;
import com.cargosetu.attendance.AttendanceRules.PunchTime;
import com.cargosetu.attendance.AttendanceRules.ShiftRule;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AttendanceRulesTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 16);
    private static final ShiftRule GENERAL = new ShiftRule(LocalTime.of(9, 30), LocalTime.of(18, 30), 15, 240, 480,
            EnumSet.of(DayOfWeek.SUNDAY));

    private static PunchTime in(int h, int m) {
        return new PunchTime("IN", DAY.atTime(h, m));
    }

    private static PunchTime out(int h, int m) {
        return new PunchTime("OUT", DAY.atTime(h, m));
    }

    @Test
    void fullDayOnTime() {
        DayResult r = AttendanceRules.compute(List.of(in(9, 35), out(18, 40)), GENERAL, DAY);
        assertEquals("PRESENT", r.status());
        assertEquals(545, r.workedMinutes());
        assertEquals(0, r.lateMinutes(), "inside grace is not late");
        assertEquals(0, r.earlyMinutes());
        assertFalse(r.openIn());
    }

    @Test
    void lateIsCountedFromShiftStartOnceGraceIsCrossed() {
        DayResult r = AttendanceRules.compute(List.of(in(10, 0), out(19, 0)), GENERAL, DAY);
        assertEquals(30, r.lateMinutes());
    }

    @Test
    void halfDayAndAbsentByMinutes() {
        assertEquals("HALF_DAY", AttendanceRules.compute(List.of(in(9, 30), out(14, 0)), GENERAL, DAY).status());
        DayResult shortDay = AttendanceRules.compute(List.of(in(9, 30), out(11, 0)), GENERAL, DAY);
        assertEquals("ABSENT", shortDay.status());
        assertEquals(450, shortDay.earlyMinutes());
    }

    @Test
    void breaksAreNotCountedAndPairsAddUp() {
        DayResult r = AttendanceRules.compute(List.of(in(9, 30), out(13, 30), in(14, 30), out(18, 30)), GENERAL, DAY);
        assertEquals(480, r.workedMinutes());
        assertEquals("PRESENT", r.status());
        assertEquals(DAY.atTime(9, 30), r.firstIn());
        assertEquals(DAY.atTime(18, 30), r.lastOut());
    }

    @Test
    void openPunchInCountsAsPresentAndDuplicatesAreIgnored() {
        DayResult r = AttendanceRules.compute(List.of(out(8, 0), in(9, 30), in(9, 40)), GENERAL, DAY);
        assertTrue(r.openIn());
        assertEquals("PRESENT", r.status());
        assertEquals(0, r.workedMinutes());
        assertNull(r.lastOut());
    }

    @Test
    void noPunchesIsAbsent() {
        DayResult r = AttendanceRules.compute(List.of(), GENERAL, DAY);
        assertEquals("ABSENT", r.status());
        assertNull(r.firstIn());
    }

    @Test
    void nightShiftEndsNextDay() {
        ShiftRule night = new ShiftRule(LocalTime.of(22, 0), LocalTime.of(6, 0), 10, 240, 420, Set.of());
        assertTrue(night.overnight());
        assertEquals(DAY.plusDays(1).atTime(6, 0), night.endOn(DAY));
        DayResult r = AttendanceRules.compute(List.of(new PunchTime("IN", DAY.atTime(22, 5)),
                new PunchTime("OUT", DAY.plusDays(1).atTime(6, 0))), night, DAY);
        assertEquals(475, r.workedMinutes());
        assertEquals("PRESENT", r.status());
        assertEquals(0, r.earlyMinutes());
    }

    @Test
    void weekOffCodes() {
        assertEquals(EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), AttendanceRules.weekOffs("SAT, SUN,XYZ"));
        assertTrue(AttendanceRules.weekOffs(null).isEmpty());
        assertEquals("MON", AttendanceRules.codeOf(DayOfWeek.MONDAY));
    }

    @Test
    void distanceInMetres() {
        // Two points about 111 m apart (0.001 degree of latitude).
        double d = AttendanceRules.distanceMetres(19.0760, 72.8777, 19.0770, 72.8777);
        assertEquals(111, d, 2);
        assertEquals(0, AttendanceRules.distanceMetres(19.0, 72.0, 19.0, 72.0), 0.001);
    }

    @Test
    void autoCloseTimeIsShiftEndPlusMinutes() {
        assertEquals(DAY.atTime(22, 30), AttendanceRules.autoCloseAt(GENERAL, DAY, 240));
    }

    @Test
    void holidayBranches() {
        assertTrue(AttendanceRules.coversBranch(null, 5L));
        assertTrue(AttendanceRules.coversBranch("3,5", 5L));
        assertFalse(AttendanceRules.coversBranch("3,4", 5L));
        assertFalse(AttendanceRules.coversBranch("3", null));
    }

    @Test
    void derivedStatusForDaysWithoutRows() {
        var s = new com.cargosetu.model.Staff();
        s.setJoiningDate(LocalDate.of(2026, 12, 1));
        LocalDate today = LocalDate.of(2026, 12, 16);
        assertNull(AttendanceService.derivedStatus(s, LocalDate.of(2026, 11, 30), null, false, GENERAL, today));
        assertEquals("HOLIDAY", AttendanceService.derivedStatus(s, LocalDate.of(2026, 12, 10), null, true, GENERAL, today));
        assertEquals("WEEK_OFF", AttendanceService.derivedStatus(s, LocalDate.of(2026, 12, 13), null, false, GENERAL, today));
        assertEquals("ABSENT", AttendanceService.derivedStatus(s, LocalDate.of(2026, 12, 15), null, false, GENERAL, today));
        assertEquals("NOT_MARKED", AttendanceService.derivedStatus(s, today, null, false, GENERAL, today));
        assertNull(AttendanceService.derivedStatus(s, LocalDate.of(2026, 12, 17), null, false, GENERAL, today));
        assertEquals("WEEK_OFF", AttendanceService.derivedStatus(s, LocalDate.of(2026, 12, 20), null, false, GENERAL, today));
    }

    @Test
    void approvedLeaveShowsInsteadOfAbsentAndWorkedDaysStay() {
        var s = new com.cargosetu.model.Staff();
        s.setJoiningDate(LocalDate.of(2026, 12, 1));
        LocalDate today = LocalDate.of(2026, 12, 16);
        var full = new LeaveDaySource.LeaveMark("ON_LEAVE", 1, 1, "Casual leave", "CL", null, 1L);
        var half = new LeaveDaySource.LeaveMark("HALF_LEAVE", 0.5, 0.5, "Casual leave", "CL", null, 2L);
        // past day, no punches: on leave (not absent); future day too
        assertEquals("ON_LEAVE", AttendanceService.derivedStatus(s, LocalDate.of(2026, 12, 15), null, false, GENERAL, today, full));
        assertEquals("ON_LEAVE", AttendanceService.derivedStatus(s, LocalDate.of(2026, 12, 18), null, false, GENERAL, today, full));
        // before joining nothing shows
        assertNull(AttendanceService.derivedStatus(s, LocalDate.of(2026, 11, 30), null, false, GENERAL, today, full));
        var worked = new AttendanceDay();
        worked.setStatus("PRESENT");
        assertEquals("PRESENT", AttendanceService.derivedStatus(s, LocalDate.of(2026, 12, 15), worked, false, GENERAL, today, full));
        assertEquals("HALF_LEAVE", AttendanceService.derivedStatus(s, LocalDate.of(2026, 12, 15), worked, false, GENERAL, today, half));
        var absent = new AttendanceDay();
        absent.setStatus("ABSENT");
        assertEquals("ON_LEAVE", AttendanceService.derivedStatus(s, LocalDate.of(2026, 12, 15), absent, false, GENERAL, today, full));
    }
}
