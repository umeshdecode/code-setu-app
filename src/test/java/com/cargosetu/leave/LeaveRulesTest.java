package com.cargosetu.leave;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class LeaveRulesTest {

    private static final LeaveRules.Policy CASUAL = new LeaveRules.Policy(LeaveRules.MONTHLY, 12, null, 0);
    private static final LeaveRules.Policy SICK = new LeaveRules.Policy(LeaveRules.YEARLY, 7, null, 0);
    private static final LeaveRules.Policy EARNED = new LeaveRules.Policy(LeaveRules.PER_DAYS_WORKED, 0, 20, 30);
    private static final LocalDate OLD_JOINER = LocalDate.of(2020, 4, 1);

    @Test
    void monthlyCreditsUpToTheMonthAskedFor() {
        assertEquals(12, LeaveRules.accrued(CASUAL, 2026, OLD_JOINER, LocalDate.of(2026, 12, 17), 0));
        assertEquals(3, LeaveRules.accrued(CASUAL, 2026, OLD_JOINER, LocalDate.of(2026, 3, 1), 0));
        // joined in October: Oct, Nov, Dec
        assertEquals(3, LeaveRules.accrued(CASUAL, 2026, LocalDate.of(2026, 10, 20), LocalDate.of(2026, 12, 17), 0));
        // a past year is complete, a later year has nothing yet
        assertEquals(12, LeaveRules.accrued(CASUAL, 2025, OLD_JOINER, LocalDate.of(2026, 12, 17), 0));
        assertEquals(0, LeaveRules.accrued(CASUAL, 2027, OLD_JOINER, LocalDate.of(2026, 12, 17), 0));
        // leave asked for January next year counts January's credit
        assertEquals(1, LeaveRules.accrued(CASUAL, 2027, OLD_JOINER, LocalDate.of(2027, 1, 5), 0));
    }

    @Test
    void yearlyIsProRataForNewJoinersRoundedDownToHalfDays() {
        assertEquals(7, LeaveRules.accrued(SICK, 2026, OLD_JOINER, LocalDate.of(2026, 1, 1), 0));
        // joined July: 6 months -> 3.5
        assertEquals(3.5, LeaveRules.accrued(SICK, 2026, LocalDate.of(2026, 7, 15), LocalDate.of(2026, 7, 15), 0));
        // joined November: 2 months -> 1.16 -> 1
        assertEquals(1, LeaveRules.accrued(SICK, 2026, LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 2), 0));
        assertEquals(0, LeaveRules.accrued(SICK, 2025, LocalDate.of(2026, 11, 2), LocalDate.of(2026, 11, 2), 0));
    }

    @Test
    void earnedLeaveIsOneForEveryTwentyDaysWorked() {
        assertEquals(0, LeaveRules.accrued(EARNED, 2026, OLD_JOINER, null, 19.5));
        assertEquals(1, LeaveRules.accrued(EARNED, 2026, OLD_JOINER, null, 20));
        assertEquals(12, LeaveRules.accrued(EARNED, 2026, OLD_JOINER, null, 251));
    }

    @Test
    void carryForwardIsCappedAndNeverNegative() {
        assertEquals(30, LeaveRules.carryForward(42, 30));
        assertEquals(7.5, LeaveRules.carryForward(7.5, 30));
        assertEquals(0, LeaveRules.carryForward(-2, 30));
        assertEquals(0, LeaveRules.carryForward(10, 0));
    }

    @Test
    void leaveDaysSkipOffDaysUnlessTheTypeCountsThem() {
        LocalDate fri = LocalDate.of(2026, 12, 18);
        LocalDate mon = LocalDate.of(2026, 12, 21);
        Set<LocalDate> off = Set.of(LocalDate.of(2026, 12, 20)); // Sunday
        List<LeaveRules.DayShare> days = LeaveRules.leaveDays(fri, mon, LeaveRules.FULL, off, false, null, null);
        assertEquals(3, days.size());
        assertEquals(3, LeaveRules.total(days));
        assertEquals(4, LeaveRules.leaveDays(fri, mon, LeaveRules.FULL, off, true, null, null).size());
        List<LeaveRules.DayShare> half = LeaveRules.leaveDays(fri, fri, LeaveRules.FIRST_HALF, off, false, null, null);
        assertEquals(0.5, LeaveRules.total(half));
        // after the exit date nothing counts
        assertEquals(1, LeaveRules.leaveDays(fri, mon, LeaveRules.FULL, off, false, null, fri).size());
    }

    @Test
    void paidSplitUsesBalanceInDateOrder() {
        LocalDate d = LocalDate.of(2026, 12, 21);
        List<LeaveRules.DayShare> three = List.of(new LeaveRules.DayShare(d, 1), new LeaveRules.DayShare(d.plusDays(1), 1),
                new LeaveRules.DayShare(d.plusDays(2), 1));
        assertArrayEquals(new double[]{1, 0.5, 0}, LeaveRules.splitPaid(three, 1.5, true, false));
        assertArrayEquals(new double[]{0, 0, 0}, LeaveRules.splitPaid(three, 5, false, false));
        assertArrayEquals(new double[]{1, 1, 1}, LeaveRules.splitPaid(three, 0, true, true));
        // 1.7 left is used as 1.5
        assertArrayEquals(new double[]{1, 0.5, 0}, LeaveRules.splitPaid(three, 1.7, true, false));
    }

    @Test
    void compOffUsesTheOldestCreditAndLapsesTheRest() {
        LocalDate d1 = LocalDate.of(2026, 10, 1);
        LocalDate d2 = LocalDate.of(2026, 11, 1);
        List<LeaveRules.CompOffMove> moves = List.of(
                new LeaveRules.CompOffMove(d1, 1, d1.plusDays(60)),
                new LeaveRules.CompOffMove(d2, 1, d2.plusDays(60)),
                new LeaveRules.CompOffMove(LocalDate.of(2026, 11, 10), -1, null));
        LeaveRules.CompOffBalance b = LeaveRules.compOff(moves, LocalDate.of(2026, 12, 17));
        // the October credit was used, the November one is still valid
        assertEquals(1, b.available());
        assertEquals(0, b.expired());
        assertEquals(d2.plusDays(60), b.nextExpiry());

        List<LeaveRules.CompOffMove> unused = List.of(new LeaveRules.CompOffMove(d1, 1, d1.plusDays(60)),
                new LeaveRules.CompOffMove(d2, 0.5, d2.plusDays(60)));
        LeaveRules.CompOffBalance lapsed = LeaveRules.compOff(unused, LocalDate.of(2026, 12, 17));
        assertEquals(0.5, lapsed.available());
        assertEquals(1, lapsed.expired());
        assertEquals(1.5, lapsed.earned());
    }

    @Test
    void compOffUseCannotTakeAnAlreadyExpiredCredit() {
        LocalDate d1 = LocalDate.of(2026, 1, 1);
        List<LeaveRules.CompOffMove> moves = List.of(
                new LeaveRules.CompOffMove(d1, 1, d1.plusDays(60)),
                new LeaveRules.CompOffMove(LocalDate.of(2026, 6, 1), 1, LocalDate.of(2026, 7, 31)),
                new LeaveRules.CompOffMove(LocalDate.of(2026, 6, 10), -1, null));
        LeaveRules.CompOffBalance b = LeaveRules.compOff(moves, LocalDate.of(2026, 6, 20));
        assertEquals(0, b.available());
        assertEquals(1, b.expired());
    }

    @Test
    void halfDownRounds() {
        assertEquals(1.5, LeaveRules.halfDown(1.99));
        assertEquals(2, LeaveRules.halfDown(2));
        assertEquals(0, LeaveRules.halfDown(-1));
    }
}
