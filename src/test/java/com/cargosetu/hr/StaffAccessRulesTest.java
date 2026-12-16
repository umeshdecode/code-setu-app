package com.cargosetu.hr;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Pure rules behind staff roles and scopes (no database). */
class StaffAccessRulesTest {

    @Test
    void scopesOrderFromNarrowToWide() {
        assertEquals(AccessScope.COMPANY, AccessScope.wider(AccessScope.OWN, AccessScope.COMPANY));
        assertEquals(AccessScope.TEAM, AccessScope.wider(AccessScope.TEAM, AccessScope.OWN));
        assertEquals(AccessScope.BRANCH, AccessScope.wider(null, AccessScope.BRANCH));
        assertTrue(AccessScope.BRANCH.covers(AccessScope.TEAM));
        assertFalse(AccessScope.OWN.covers(AccessScope.TEAM));
        assertEquals(AccessScope.COMPANY, AccessScope.parse(null));
        assertEquals(AccessScope.COMPANY, AccessScope.parse("nonsense"));
        assertEquals(AccessScope.TEAM, AccessScope.parse("team"));
    }

    @Test
    void oldPermissionSpellingsStillCount() {
        Set<String> update = PermissionCodes.satisfying("STAFF_UPDATE");
        assertTrue(update.contains("STAFF_UPDATE"));
        assertTrue(update.contains("STAFF_UPDATE_DELETE"));
        assertTrue(update.contains("STAFF_ALL"));
        assertTrue(PermissionCodes.satisfying("PERM_CUSTOMER_READ").contains("CUSTOMER_VIEW"));
        assertTrue(PermissionCodes.satisfying("CUSTOMER_VIEW").contains("CUSTOMER_READ"));
        assertFalse(PermissionCodes.satisfying("STAFF_CREATE").contains("STAFF_UPDATE_DELETE"));
        assertEquals(Set.of("ROLE_UPDATE_DELETE"), PermissionCodes.satisfying("ROLE_UPDATE_DELETE"));
    }

    @Test
    void templatePatternsMatchByPrefixButNeverDriverSelfService() {
        assertTrue(PermissionCodes.matches("TRIP_*", "TRIP_EXPENSE_READ"));
        assertTrue(PermissionCodes.matches("LR_VIEW", "LR_VIEW"));
        assertFalse(PermissionCodes.matches("LR_VIEW", "LR_VIEWER"));
        assertFalse(PermissionCodes.matches("DRIVER_*", "DRIVER_SELF_READ"));
        assertTrue(PermissionCodes.matches("DRIVER_*", "DRIVER_READ"));
    }

    @Test
    void teamIsEveryoneBelowInTheReportingTree() {
        // 1 manages 2 and 3; 3 manages 4; 5 is elsewhere; a bad loop 4 -> 1 must not hang.
        Map<Long, List<Long>> reports = Map.of(1L, List.of(2L, 3L), 3L, List.of(4L), 4L, List.of(1L), 6L, List.of(5L));
        assertEquals(Set.of(1L, 2L, 3L, 4L), AccessScopeService.reportingTree(1L, reports));
        assertEquals(Set.of(3L, 4L, 1L, 2L), AccessScopeService.reportingTree(3L, reports));
        assertEquals(Set.of(2L), AccessScopeService.reportingTree(2L, reports));
    }

    @Test
    void permissionsJoinTheGroupWithTheLongestPrefix() {
        Map<String, List<String>> groups = new java.util.LinkedHashMap<>();
        groups.put("SHIFTING", List.of("SHIFT", "SHIFT_INVENTORY"));
        groups.put("MARKETPLACE", List.of("MARKETPLACE"));
        groups.put("PLATFORM", List.of("MARKETPLACE_ADMIN", "SYSTEMCONFIG"));
        assertEquals("SHIFTING", PermissionCatalogService.groupOf("SHIFT_INVENTORY_READ", groups));
        assertEquals("PLATFORM", PermissionCatalogService.groupOf("MARKETPLACE_ADMIN_CONFIG", groups));
        assertEquals("MARKETPLACE", PermissionCatalogService.groupOf("MARKETPLACE_TRUCK_CREATE", groups));
        assertEquals("OTHER", PermissionCatalogService.groupOf("SHIFTLY_X", groups));
    }

    @Test
    void templatesFollowBusinessType() {
        RoleTemplate fleet = new RoleTemplate();
        fleet.setBusinessTypes("TRANSPORT,BOTH");
        assertTrue(fleet.appliesTo("TRANSPORT"));
        assertTrue(fleet.appliesTo("BOTH"));
        assertFalse(fleet.appliesTo("PACKERS_MOVERS"));
        RoleTemplate all = new RoleTemplate();
        all.setBusinessTypes("ALL");
        assertTrue(all.appliesTo("PACKERS_MOVERS"));
    }

    @Test
    void roleCodesComeFromNames() {
        assertEquals("BRANCH_MANAGER_PUNE", RoleViewService.codeFromName(" Branch manager (Pune) "));
        assertEquals("ROLE", RoleViewService.codeFromName("!!"));
    }
}
