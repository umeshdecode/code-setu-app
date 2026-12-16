package com.cargosetu.hr;

import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Role codes used to be unique across all companies, so two companies could not both have a
 * "SUPERVISOR" role. This drops any unique index on tblm_roles.code alone (its name differs between
 * databases made by Liquibase and by Hibernate) and adds a unique index on (company_id, code).
 * Runs at every start and does nothing once done.
 */
@Component
@Slf4j
@Order(5)
public class RoleCodeIndexFix implements ApplicationRunner {

    static final String NEW_INDEX = "uk_roles_company_code";

    private final JdbcTemplate jdbc;

    public RoleCodeIndexFix(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            List<String> codeOnly = jdbc.queryForList(
                    "SELECT INDEX_NAME FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                            + "AND TABLE_NAME = 'tblm_roles' AND NON_UNIQUE = 0 AND INDEX_NAME <> 'PRIMARY' "
                            + "GROUP BY INDEX_NAME HAVING COUNT(*) = 1 AND MAX(COLUMN_NAME) = 'code'", String.class);
            for (String index : codeOnly) {
                jdbc.execute("ALTER TABLE tblm_roles DROP INDEX `" + index.replace("`", "") + "`");
                log.info("Dropped unique index {} on tblm_roles.code (codes are now unique per company)", index);
            }
            Integer has = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                            + "AND TABLE_NAME = 'tblm_roles' AND INDEX_NAME = ?", Integer.class, NEW_INDEX);
            if (has == null || has == 0) {
                jdbc.execute("CREATE UNIQUE INDEX " + NEW_INDEX + " ON tblm_roles (company_id, code)");
                log.info("Added unique index {} on tblm_roles (company_id, code)", NEW_INDEX);
            }
        } catch (Exception e) {
            // Never block startup. Duplicate (company_id, code) rows would stop the new index; fix the data and restart.
            log.error("Could not update the role code index: {}", e.getMessage());
        }
    }
}
