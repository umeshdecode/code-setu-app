package com.cargosetu.hr;

import com.cargosetu.model.Driver;
import com.cargosetu.model.Staff;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.DriverProvisioningService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Comparator;

/**
 * Brings staff made before S1 up to date at every start (does nothing once done):
 * employee codes for staff of a company, and an app login for drivers that have a phone
 * but no linked staff row.
 */
@Component
@Slf4j
@Order(30)
public class StaffBackfill implements ApplicationRunner {

    private final StaffRepository staffRepository;
    private final DriverRepository driverRepository;
    private final DocumentNumberService documentNumbers;
    private final DriverProvisioningService provisioning;
    private final TransactionTemplate tx;

    public StaffBackfill(StaffRepository staffRepository, DriverRepository driverRepository,
                         DocumentNumberService documentNumbers, DriverProvisioningService provisioning,
                         PlatformTransactionManager transactionManager) {
        this.staffRepository = staffRepository;
        this.driverRepository = driverRepository;
        this.documentNumbers = documentNumbers;
        this.provisioning = provisioning;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            int codes = 0;
            for (Staff s : staffRepository.findAllByEmployeeCodeIsNullAndCompanyIdIsNotNullAndIsDeletedFalse().stream()
                    .sorted(Comparator.comparing(Staff::getStaffId)).toList()) {
                tx.executeWithoutResult(status -> {
                    Staff fresh = staffRepository.findById(s.getStaffId()).orElse(null);
                    if (fresh == null || fresh.getEmployeeCode() != null) return;
                    fresh.setEmployeeCode(documentNumbers.nextNumber(fresh.getCompanyId(), StaffJobService.EMPLOYEE_DOC_TYPE));
                    staffRepository.save(fresh);
                });
                codes++;
            }
            if (codes > 0) log.info("Gave employee codes to {} staff", codes);
        } catch (Exception e) {
            log.error("Could not give employee codes: {}", e.getMessage());
        }
        int logins = 0;
        for (Driver d : driverRepository.findAllByLoginStaffIdIsNullAndPhoneNumberIsNotNullAndCompanyIdIsNotNull()) {
            try {
                var r = provisioning.provisionLogin(d.getId());
                if (r != null && r.getResponseCode() != null && r.getResponseCode() == 200) logins++;
                else if (r != null) log.warn("Driver {} has no app login: {}", d.getId(), r.getResponseMessege());
            } catch (Exception e) {
                log.warn("Driver {} has no app login: {}", d.getId(), e.getMessage());
            }
        }
        if (logins > 0) log.info("Gave app logins to {} drivers", logins);
    }
}
