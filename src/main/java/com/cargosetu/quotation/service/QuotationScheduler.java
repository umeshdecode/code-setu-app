package com.cargosetu.quotation.service;

import com.cargosetu.model.Template;
import com.cargosetu.repo.TemplateRepository;
import com.cargosetu.service.TemplateService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** Expires overdue quotations every night and installs the built-in quotation template. */
@Slf4j
@Component
public class QuotationScheduler {

    private final QuotationService quotationService;
    private final TemplateRepository templateRepository;

    public QuotationScheduler(QuotationService quotationService, TemplateRepository templateRepository) {
        this.quotationService = quotationService;
        this.templateRepository = templateRepository;
    }

    @Scheduled(cron = "0 15 0 * * *", zone = "Asia/Kolkata")
    public void expireOverdue() {
        int n = quotationService.expireOverdue();
        if (n > 0) log.info("Marked {} quotations as expired", n);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void installStandardTemplate() {
        try {
            if (templateRepository.findFirstByTypeAndNameAndCompanyIdIsNull("QUOTATION",
                    TemplateService.STANDARD_QUOTATION_TEMPLATE).isPresent()) {
                return;
            }
            String html = new String(new ClassPathResource("templates/documents/quotation-standard.html")
                    .getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            Template t = new Template();
            t.setName(TemplateService.STANDARD_QUOTATION_TEMPLATE);
            t.setType("QUOTATION");
            t.setHtmlContent(html);
            t.setIsActive(true);
            templateRepository.save(t);
            log.info("Installed the built-in quotation template");
        } catch (Exception e) {
            log.warn("Could not install the built-in quotation template: {}", e.getMessage());
        }
    }
}
