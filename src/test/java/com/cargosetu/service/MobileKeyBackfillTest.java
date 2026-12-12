package com.cargosetu.service;

import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MobileKeyBackfillTest {

    private static MobileKeyBackfill.Row row(long id, String target, String current, String changedAt) {
        return new MobileKeyBackfill.Row(id, target, current, 1,
                changedAt == null ? null : Timestamp.valueOf(changedAt + " 00:00:00"));
    }

    @Test
    void newestUpdatedRowKeepsDuplicateNumber() {
        var plan = MobileKeyBackfill.plan(List.of(
                row(1, "+919876543210", null, "2026-01-01"),
                row(2, "+919876543210", null, "2026-06-01"),
                row(3, "+919876500000", null, null)));
        assertEquals(2L, plan.winnerOf().get("+919876543210"));
        assertEquals(List.of(1L), plan.losers().stream().map(MobileKeyBackfill.Row::id).toList());
        assertFalse(plan.keys().containsKey(1L));
        assertEquals("+919876500000", plan.keys().get(3L));
    }

    @Test
    void rowAlreadyHoldingNumberKeepsIt() {
        var plan = MobileKeyBackfill.plan(List.of(
                row(1, "+919876543210", "+919876543210", "2026-01-01"),
                row(2, "+919876543210", null, "2026-06-01")));
        assertEquals(1L, plan.winnerOf().get("+919876543210"));
        assertEquals(2L, plan.losers().get(0).id());
    }

    @Test
    void sameDateFallsBackToNewestId() {
        var plan = MobileKeyBackfill.plan(List.of(
                row(4, "+919876543210", null, null),
                row(9, "+919876543210", null, null)));
        assertEquals(9L, plan.winnerOf().get("+919876543210"));
    }

    @Test
    void masksAllButLastFourDigits() {
        assertEquals("******3210", MobileKeyBackfill.mask("+919876543210"));
    }
}
