package com.cargosetu.attendance;

import com.cargosetu.model.Company;
import com.cargosetu.repo.CompanyRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * At every start, gives companies made before S2 their attendance settings, a default shift and
 * this and next year's national holidays (only what is missing, so later starts do nothing).
 */
@Component
@Slf4j
@Order(40)
public class AttendanceBackfill implements ApplicationRunner {

    private final CompanyRepository companies;
    private final AttendanceSetupService setup;

    public AttendanceBackfill(CompanyRepository companies, AttendanceSetupService setup) {
        this.companies = companies;
        this.setup = setup;
    }

    @Override
    public void run(ApplicationArguments args) {
        int done = 0;
        for (Company c : companies.findAll()) {
            if (Boolean.TRUE.equals(c.getIsDeleted())) continue;
            try {
                setup.seedCompany(c.getCompanyId());
                done++;
            } catch (Exception e) {
                log.error("Attendance setup failed for company {}", c.getCompanyId(), e);
            }
        }
        log.debug("Attendance setup checked for {} companies", done);
    }
}
