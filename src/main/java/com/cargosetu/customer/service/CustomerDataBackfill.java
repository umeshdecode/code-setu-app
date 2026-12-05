package com.cargosetu.customer.service;

import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.PhoneNumberService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * One-time clean-up of customers created before Phase B, run at startup and a no-op
 * once done:
 * <ul>
 *   <li>splits phones into dial code + national number ("+919876543210" from the web and
 *       "9876543210" from the app both become +91 / 9876543210);</li>
 *   <li>gives every customer a code, oldest first, so codes follow creation order.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CustomerDataBackfill {

    private final CustomerRepository customerRepository;
    private final DocumentNumberService documentNumberService;
    private final PhoneNumberService phoneNumberService;
    private final TransactionTemplate transactionTemplate;

    @EventListener(ApplicationReadyEvent.class)
    public void backfill() {
        splitPhones();
        assignCodes();
    }

    void splitPhones() {
        try {
            List<Customer> pending = customerRepository.findByMobileCountryCodeIsNullAndMobileNoIsNotNullOrderByCustomerIdAsc();
            if (pending.isEmpty()) return;
            log.info("Splitting country code out of {} customer phone number(s)", pending.size());
            for (Customer c : pending) {
                transactionTemplate.executeWithoutResult(status -> {
                    Customer fresh = customerRepository.findById(c.getCustomerId()).orElse(null);
                    if (fresh == null || fresh.getMobileCountryCode() != null) return;
                    applySplit(fresh);
                    customerRepository.save(fresh);
                });
            }
        } catch (Exception e) {
            log.error("Customer phone backfill failed; it will retry on next start", e);
        }
    }

    /** Lenient split of both phones; a blank mobile gets the default code so it is not picked up again. */
    void applySplit(Customer c) {
        PhoneNumberService.Phone mobile = phoneNumberService.split(null, c.getMobileNo());
        c.setMobileCountryCode(mobile != null ? mobile.countryCode() : phoneNumberService.defaultCode());
        c.setMobileNo(mobile != null ? mobile.number() : null);
        if (c.getAlternateMobileCountryCode() == null) {
            PhoneNumberService.Phone alt = phoneNumberService.split(null, c.getAlternateMobileNo());
            c.setAlternateMobileCountryCode(alt != null ? alt.countryCode() : null);
            c.setAlternateMobileNo(alt != null ? alt.number() : null);
        }
    }

    void assignCodes() {
        try {
            List<Customer> pending = customerRepository.findByCustomerCodeIsNullAndCompanyIdIsNotNullOrderByCustomerIdAsc();
            if (pending.isEmpty()) return;
            log.info("Assigning customer codes to {} existing customer(s)", pending.size());
            for (Customer c : pending) {
                transactionTemplate.executeWithoutResult(status -> {
                    Customer fresh = customerRepository.findById(c.getCustomerId()).orElse(null);
                    if (fresh == null || fresh.getCustomerCode() != null) return;
                    fresh.setCustomerCode(documentNumberService.nextCustomerCode(
                            fresh.getCompanyId(), CustomerService.nameOf(fresh)));
                    customerRepository.save(fresh);
                });
            }
        } catch (Exception e) {
            log.error("Customer code backfill failed; it will retry on next start", e);
        }
    }
}
