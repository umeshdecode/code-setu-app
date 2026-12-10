package com.cargosetu.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.util.*;
import java.util.function.Function;

/**
 * Fills tblm_staff.mobile_e164 and tblmcompany.contact_e164 at startup and resolves numbers
 * held by more than one user (or company): the row that already holds the number keeps it,
 * else the most recently updated one; the others get mobile_needs_update / contact_needs_update
 * and must enter a new number. Their stored mobile text is never changed.
 * Idempotent, so it runs on every start; it also logs numbers a user shares with another company.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class MobileKeyBackfill {

    private final JdbcTemplate jdbc;
    private final MobileOwnershipService ownership;

    /** One row of tblm_staff or tblmcompany as needed here. */
    record Row(long id, String targetKey, String currentKey, Integer companyId, Timestamp changedAt) {
    }

    @EventListener(ApplicationReadyEvent.class)
    public void backfill() {
        try {
            List<Row> staff = jdbc.query(
                    "SELECT staff_id, mobile_code, mobile_number, mobile_e164, company_id, updated_at, created_at "
                            + "FROM tblm_staff WHERE COALESCE(is_deleted, 0) = 0 AND COALESCE(mobile_needs_update, 0) = 0",
                    (rs, i) -> new Row(rs.getLong("staff_id"),
                            ownership.key(rs.getString("mobile_code"), rs.getString("mobile_number")),
                            rs.getString("mobile_e164"),
                            (Integer) rs.getObject("company_id", Integer.class),
                            latest(rs.getTimestamp("updated_at"), rs.getTimestamp("created_at"))));
            sync("user", staff, "tblm_staff", "staff_id", "mobile_e164", "mobile_needs_update");

            List<Row> companies = jdbc.query(
                    "SELECT company_id, contact_no_1, contact_e164, updated_at, created_at "
                            + "FROM tblmcompany WHERE COALESCE(is_deleted, 0) = 0 AND COALESCE(contact_needs_update, 0) = 0",
                    (rs, i) -> new Row(rs.getLong("company_id"),
                            ownership.companyKey((Long) rs.getObject("contact_no_1", Long.class)),
                            rs.getString("contact_e164"),
                            rs.getInt("company_id"),
                            latest(rs.getTimestamp("updated_at"), rs.getTimestamp("created_at"))));
            sync("company", companies, "tblmcompany", "company_id", "contact_e164", "contact_needs_update");

            jdbc.update("UPDATE tblm_staff SET mobile_e164 = NULL WHERE mobile_e164 IS NOT NULL "
                    + "AND (COALESCE(is_deleted, 0) = 1 OR COALESCE(mobile_needs_update, 0) = 1)");
            jdbc.update("UPDATE tblmcompany SET contact_e164 = NULL WHERE contact_e164 IS NOT NULL "
                    + "AND (COALESCE(is_deleted, 0) = 1 OR COALESCE(contact_needs_update, 0) = 1)");

            reportCrossCompany();
        } catch (Exception e) {
            log.error("Mobile number backfill failed; it will retry on next start", e);
        }
    }

    /**
     * Decides which row keeps each number, then writes: first clears keys that move or go,
     * then sets the new ones, so the unique index never sees two rows with one number.
     */
    void sync(String label, List<Row> rows, String table, String idCol, String keyCol, String flagCol) {
        Plan plan = plan(rows);
        for (Row loser : plan.losers()) {
            jdbc.update("UPDATE " + table + " SET " + keyCol + " = NULL, " + flagCol + " = 1 WHERE " + idCol + " = ?",
                    loser.id());
        }
        for (Map.Entry<Long, String> e : plan.keys().entrySet()) {
            Row r = plan.byId().get(e.getKey());
            if (r.currentKey() != null && !Objects.equals(r.currentKey(), e.getValue())) {
                jdbc.update("UPDATE " + table + " SET " + keyCol + " = NULL WHERE " + idCol + " = ?", r.id());
            }
        }
        int set = 0;
        for (Map.Entry<Long, String> e : plan.keys().entrySet()) {
            Row r = plan.byId().get(e.getKey());
            if (e.getValue() != null && !Objects.equals(r.currentKey(), e.getValue())) {
                jdbc.update("UPDATE " + table + " SET " + keyCol + " = ? WHERE " + idCol + " = ?", e.getValue(), r.id());
                set++;
            }
        }
        if (set > 0) log.info("Mobile keys set for {} {} row(s)", set, label);
        for (Row loser : plan.losers()) {
            log.warn("Duplicate mobile {}: {} {} keeps it, {} {} must enter a new number",
                    mask(loser.targetKey()), label, plan.winnerOf().get(loser.targetKey()), label, loser.id());
        }
    }

    /** Which row keeps each number and which rows lose it. */
    record Plan(Map<Long, String> keys, List<Row> losers, Map<String, Long> winnerOf, Map<Long, Row> byId) {
    }

    static Plan plan(List<Row> rows) {
        Map<Long, Row> byId = new LinkedHashMap<>();
        Map<String, List<Row>> groups = new LinkedHashMap<>();
        for (Row r : rows) {
            byId.put(r.id(), r);
            if (r.targetKey() != null) groups.computeIfAbsent(r.targetKey(), k -> new ArrayList<>()).add(r);
        }
        Map<Long, String> keys = new LinkedHashMap<>();
        for (Row r : rows) keys.put(r.id(), r.targetKey());
        List<Row> losers = new ArrayList<>();
        Map<String, Long> winnerOf = new HashMap<>();
        Comparator<Row> newestFirst = Comparator
                .comparing((Function<Row, Boolean>) r -> !Objects.equals(r.currentKey(), r.targetKey()))
                .thenComparing(Row::changedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Row::id, Comparator.reverseOrder());
        for (Map.Entry<String, List<Row>> g : groups.entrySet()) {
            List<Row> members = new ArrayList<>(g.getValue());
            members.sort(newestFirst);
            winnerOf.put(g.getKey(), members.get(0).id());
            for (Row loser : members.subList(1, members.size())) {
                keys.remove(loser.id());
                losers.add(loser);
            }
        }
        return new Plan(keys, losers, winnerOf, byId);
    }

    /** Logs users whose mobile is another company's mobile; these are left for a person to fix. */
    private void reportCrossCompany() {
        jdbc.query("SELECT s.staff_id, s.company_id, c.company_id AS other_company, s.mobile_e164 "
                        + "FROM tblm_staff s JOIN tblmcompany c ON c.contact_e164 = s.mobile_e164 "
                        + "WHERE COALESCE(s.company_id, -1) <> c.company_id "
                        + "AND NOT (s.company_id IS NULL AND s.staff_id = COALESCE(c.created_by_id, -1))",
                rs -> {
                    log.warn("Mobile {} of user {} (company {}) is also the mobile of company {}",
                            mask(rs.getString("mobile_e164")), rs.getLong("staff_id"),
                            rs.getObject("company_id"), rs.getInt("other_company"));
                });
    }

    private static Timestamp latest(Timestamp a, Timestamp b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.after(b) ? a : b;
    }

    /** Last 4 digits only, so logs don't hold full phone numbers. */
    static String mask(String key) {
        return key == null || key.length() < 4 ? "?" : "******" + key.substring(key.length() - 4);
    }
}
