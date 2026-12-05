package com.cargosetu.customer.service;

import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.service.DocumentNumberService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * Gives a customer code to every customer created before codes existed, oldest first,
 * so codes follow creation order. Runs at startup and does nothing once all have codes.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CustomerCodeBackfill {

    private final CustomerRepository customerRepository;
    private final DocumentNumberService documentNumberService;
    private final TransactionTemplate transactionTemplate;

    @EventListener(ApplicationReadyEvent.class)
    public void backfill() {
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
