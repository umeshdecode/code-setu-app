package com.cargosetu.quotation.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Expires overdue quotations every night. Built-in templates: see DocumentTemplateInstaller. */
@Slf4j
@Component
public class QuotationScheduler {

    private final QuotationService quotationService;

    public QuotationScheduler(QuotationService quotationService) {
        this.quotationService = quotationService;
    }

    @Scheduled(cron = "0 15 0 * * *", zone = "Asia/Kolkata")
    public void expireOverdue() {
        int n = quotationService.expireOverdue();
        if (n > 0) log.info("Marked {} quotations as expired", n);
    }
}
