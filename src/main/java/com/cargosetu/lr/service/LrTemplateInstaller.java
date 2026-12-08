package com.cargosetu.lr.service;

import com.cargosetu.model.Template;
import com.cargosetu.repo.TemplateRepository;
import com.cargosetu.service.TemplateService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** Installs the built-in LR and challan templates, and refreshes them when the files in the app change. */
@Slf4j
@Component
public class LrTemplateInstaller {

    private final TemplateRepository templateRepository;

    public LrTemplateInstaller(TemplateRepository templateRepository) {
        this.templateRepository = templateRepository;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void install() {
        install("LR", TemplateService.STANDARD_LR_TEMPLATE, "templates/documents/lr-standard.html");
        install("CHALLAN", TemplateService.STANDARD_CHALLAN_TEMPLATE, "templates/documents/challan-standard.html");
    }

    void install(String type, String name, String path) {
        try {
            String html = new String(new ClassPathResource(path).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            Template t = templateRepository.findFirstByTypeAndNameAndCompanyIdIsNull(type, name).orElse(null);
            if (t != null && html.equals(t.getHtmlContent())) return;
            boolean update = t != null;
            if (t == null) {
                t = new Template();
                t.setName(name);
                t.setType(type);
                t.setIsActive(true);
            }
            t.setHtmlContent(html);
            templateRepository.save(t);
            log.info(update ? "Updated the built-in {} template" : "Installed the built-in {} template", type);
        } catch (Exception e) {
            log.warn("Could not install the built-in {} template: {}", type, e.getMessage());
        }
    }
}
