package com.cargosetu.leave;

import java.time.LocalDate;
import java.util.*;

/**
 * Pure leave arithmetic, free of Spring and the database so it is easy to test: credits by
 * accrual, carry forward, which dates a request covers, the paid / unpaid split and comp off
 * expiry (oldest credit used first).
 */
public final class LeaveRules {

    private LeaveRules() {}

    public static final String YEARLY = "YEARLY";
    public static final String MONTHLY = "MONTHLY";
    public static final String PER_DAYS_WORKED = "PER_DAYS_WORKED";
    public static final String NONE = "NONE";

    public static final String FULL = "FULL";
    public static final String FIRST_HALF = "FIRST_HALF";
    public static final String SECOND_HALF = "SECOND_HALF";

    /** The parts of a leave type's policy the arithmetic needs. */
    public record Policy(String accrual, double quotaPerYear, Integer daysWorkedPerLeave, double carryForwardMax) {
        static Policy of(LeaveType t) {
            return new Policy(t.getAccrual() == null ? NONE : t.getAccrual(), nz(t.getQuotaPerYear()),
                    t.getDaysWorkedPerLeave(), nz(t.getCarryForwardMax()));
        }
    }

    static double nz(Double v) {
        return v == null ? 0 : v;
    }

    /** Rounds down to the nearest half day. */
    public static double halfDown(double v) {
        if (v <= 0) return 0;
        return Math.floor(v * 2 + 1e-9) / 2.0;
    }

    /** Rounds to 2 decimals so sums of halves never show 0.49999. */
    public static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    /**
     * Days credited by the policy for {@code year}, as of {@code asOf}.
     * YEARLY: whole quota (months left in the year when joined during it). MONTHLY: quota / 12 for
     * every month from the joining month to asOf's month. PER_DAYS_WORKED: 1 for every N days worked.
     */
    public static double accrued(Policy p, int year, LocalDate joining, LocalDate asOf, double daysWorked) {
        if (joining != null && joining.getYear() > year) return 0;
        int firstMonth = joining != null && joining.getYear() == year ? joining.getMonthValue() : 1;
        switch (p.accrual()) {
            case YEARLY -> {
                int months = 13 - firstMonth;
                return halfDown(p.quotaPerYear() * months / 12.0);
            }
            case MONTHLY -> {
                int lastMonth;
                if (asOf == null || asOf.getYear() > year) lastMonth = 12;
                else if (asOf.getYear() < year) return 0;
                else lastMonth = asOf.getMonthValue();
                int months = Math.max(0, lastMonth - firstMonth + 1);
                return halfDown(p.quotaPerYear() * months / 12.0);
            }
            case PER_DAYS_WORKED -> {
                int n = p.daysWorkedPerLeave() == null || p.daysWorkedPerLeave() < 1 ? 20 : p.daysWorkedPerLeave();
                return Math.floor(daysWorked / n + 1e-9);
            }
            default -> {
                return 0;
            }
        }
    }

    /** What moves into the next year: the closing balance, never below 0, capped by the policy. */
    public static double carryForward(double closing, double max) {
        if (max <= 0 || closing <= 0) return 0;
        return halfDown(Math.min(closing, max));
    }

    /** A date a request covers and how much of it (1 or 0.5). */
    public record DayShare(LocalDate date, double fraction) {}

    /**
     * Dates between from and to that count as leave: off days (holidays, week offs) are left out
     * unless the type counts them; days before joining or after exit are left out too.
     */
    public static List<DayShare> leaveDays(LocalDate from, LocalDate to, String dayPart, Set<LocalDate> offDays,
                                           boolean countOffDays, LocalDate joining, LocalDate exit) {
        List<DayShare> out = new ArrayList<>();
        double fraction = FULL.equals(dayPart) || dayPart == null ? 1 : 0.5;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            if (joining != null && d.isBefore(joining)) continue;
            if (exit != null && d.isAfter(exit)) continue;
            if (!countOffDays && offDays.contains(d)) continue;
            out.add(new DayShare(d, fraction));
        }
        return out;
    }

    /**
     * How much of each day is paid when {@code available} days of balance are left: days are paid
     * in date order until the balance runs out (a day can be half paid). Unpaid types pay nothing;
     * unlimited paid types pay everything.
     */
    public static double[] splitPaid(List<DayShare> days, double available, boolean paidType, boolean unlimited) {
        double[] paid = new double[days.size()];
        if (!paidType) return paid;
        double left = unlimited ? Double.MAX_VALUE : halfDown(available);
        for (int i = 0; i < days.size(); i++) {
            double f = days.get(i).fraction();
            double p = Math.min(f, left);
            paid[i] = p;
            left -= p;
        }
        return paid;
    }

    public static double total(List<DayShare> days) {
        double t = 0;
        for (DayShare d : days) t += d.fraction();
        return t;
    }

    // ── Comp off ────────────────────────────────────────────────────

    /** A comp off credit (positive) or use (negative) on a date; credits carry their expiry. */
    public record CompOffMove(LocalDate date, double days, LocalDate expiresOn) {}

    /** Result of replaying comp off moves: what is left, what lapsed and the next expiry. */
    public record CompOffBalance(double available, double expired, double used, double earned,
                                 LocalDate nextExpiry, double nextExpiryDays) {}

    /**
     * Replays credits and uses in date order. A use takes from the credits still valid on its date
     * that expire first; whatever is left of a credit after its expiry date has lapsed.
     */
    public static CompOffBalance compOff(List<CompOffMove> moves, LocalDate asOf) {
        List<CompOffMove> sorted = new ArrayList<>(moves);
        // credits before uses on the same date
        sorted.sort(Comparator.comparing(CompOffMove::date).thenComparing(m -> m.days() < 0));
        List<double[]> lotLeft = new ArrayList<>();
        List<LocalDate> lotExpiry = new ArrayList<>();
        double earned = 0;
        double used = 0;
        double overdraw = 0;
        for (CompOffMove m : sorted) {
            if (m.days() > 0) {
                lotLeft.add(new double[]{m.days()});
                lotExpiry.add(m.expiresOn());
                earned += m.days();
                continue;
            }
            double need = -m.days();
            used += need;
            // valid lots, earliest expiry first
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < lotLeft.size(); i++) {
                LocalDate exp = lotExpiry.get(i);
                if (lotLeft.get(i)[0] > 0 && (exp == null || !exp.isBefore(m.date()))) order.add(i);
            }
            order.sort(Comparator.comparing(i -> lotExpiry.get(i) == null ? LocalDate.MAX : lotExpiry.get(i)));
            for (int i : order) {
                if (need <= 0) break;
                double take = Math.min(need, lotLeft.get(i)[0]);
                lotLeft.get(i)[0] -= take;
                need -= take;
            }
            overdraw += need;
        }
        double available = 0;
        double expired = 0;
        LocalDate next = null;
        double nextDays = 0;
        for (int i = 0; i < lotLeft.size(); i++) {
            double left = lotLeft.get(i)[0];
            if (left <= 0) continue;
            LocalDate exp = lotExpiry.get(i);
            if (exp != null && exp.isBefore(asOf)) {
                expired += left;
                continue;
            }
            available += left;
            if (exp != null) {
                if (next == null || exp.isBefore(next)) {
                    next = exp;
                    nextDays = left;
                } else if (exp.equals(next)) {
                    nextDays += left;
                }
            }
        }
        return new CompOffBalance(round2(available - overdraw), round2(expired), round2(used), round2(earned), next, round2(nextDays));
    }
}
