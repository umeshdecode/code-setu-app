package com.cargosetu.leave;

import com.cargosetu.model.Company;
import com.cargosetu.repo.CompanyRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** At every start, gives each company the default leave types it is missing (later starts add nothing). */
@Component
@Slf4j
@Order(41)
public class LeaveBackfill implements ApplicationRunner {

    private final CompanyRepository companies;
    private final LeaveSetupService setup;

    public LeaveBackfill(CompanyRepository companies, LeaveSetupService setup) {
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
                log.error("Leave setup failed for company {}", c.getCompanyId(), e);
            }
        }
        log.debug("Leave types checked for {} companies", done);
    }
}
