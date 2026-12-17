package com.cargosetu.attendance;

import java.time.LocalDate;
import java.util.Map;

/**
 * Approved leave by day, so attendance can show "On leave" instead of "Absent". The leave module
 * provides it; attendance works without it (no leave shown).
 */
public interface LeaveDaySource {

    /**
     * @param status   ATTENDANCE_STATUS code to show: ON_LEAVE, COMP_OFF, UNPAID_LEAVE or HALF_LEAVE
     * @param fraction 1 for a full day, 0.5 for half a day
     * @param paid     paid part of the leave (0 to fraction)
     */
    record LeaveMark(String status, double fraction, double paid, String typeName, String shortName,
                     String color, Long requestId) {}

    Map<LocalDate, LeaveMark> forStaff(Long staffId, LocalDate from, LocalDate to, String lang);

    /** Leave on one date for everyone in the company, by staff id. */
    Map<Long, LeaveMark> forCompany(Integer companyId, LocalDate date, String lang);
}
