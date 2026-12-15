package com.cargosetu.template;

import com.cargosetu.model.Template;
import com.cargosetu.model.OptionItem;
import com.cargosetu.service.OptionListService;
import com.cargosetu.repo.TemplateRepository;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * Installs the built-in document templates: one row per document type and TEMPLATE_STYLE option
 * (Classic, Modern, Minimal...). All styles of a document share one HTML file; the row's style
 * code picks the look when it is rendered. Rows are refreshed when the file in the app changes.
 */
@Slf4j
@Component
public class DocumentTemplateInstaller {

    /** A document with built-in templates: its template type, HTML file and name used in the gallery. */
    record Doc(String type, String file, String title, String legacyName) {}

    static final List<Doc> DOCS = List.of(
            new Doc("QUOTATION", "templates/documents/quotation.html", "quotation", "Standard quotation (GST)"),
            new Doc("LR", "templates/documents/lr.html", "LR", "Standard LR"),
            new Doc("PACKING_LIST", "templates/documents/packing-list.html", "packing list", null),
            new Doc("INVOICE", "templates/documents/invoice.html", "invoice", null),
            new Doc("RECEIPT", "templates/documents/receipt.html", "money receipt", null),
            new Doc("BOX_LABELS", "templates/documents/box-labels.html", "box labels", null),
            new Doc("DELIVERY_RECEIPT", "templates/documents/delivery-receipt.html", "delivery receipt", null),
            new Doc("VOUCHER", "templates/documents/voucher.html", "payment voucher", null),
            new Doc("FREIGHT_BILL", "templates/documents/freight-bill.html", "freight bill", null),
            new Doc("HIRE_SLIP", "templates/documents/hire-slip.html", "hire slip", null),
            new Doc("TRIP_SHEET", "templates/documents/trip-sheet.html", "trip sheet", null),
            new Doc("GOODS_DECLARATION", "templates/documents/goods-declaration.html", "goods declaration", null),
            new Doc("VEHICLE_CONDITION", "templates/documents/vehicle-condition.html", "vehicle condition report", null),
            new Doc("RUN_SHEET", "templates/documents/run-sheet.html", "delivery run sheet", null),
            new Doc("FLEET_EXPIRY", "templates/documents/fleet-expiry.html", "fleet expiry sheet", null),
            new Doc("DAMAGE_CLAIM", "templates/documents/damage-claim.html", "damage claim", null),
            new Doc("CLAIM_SETTLEMENT", "templates/documents/claim-settlement.html", "claim settlement letter", null),
            new Doc("TRANSIT_INSURANCE", "templates/documents/transit-insurance.html", "transit insurance certificate", null),
            new Doc("SERVICE_AGREEMENT", "templates/documents/service-agreement.html", "service agreement", null),
            new Doc("CLAIM_PACK", "templates/documents/claim-pack-cover.html", "bill-for-claim cover", null));

    private final TemplateRepository templateRepository;
    private final OptionListService options;

    public DocumentTemplateInstaller(TemplateRepository templateRepository, OptionListService options) {
        this.templateRepository = templateRepository;
        this.options = options;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void install() {
        List<OptionItem> styles = options.list(OptionLists.TEMPLATE_STYLE);
        if (styles.isEmpty()) {
            log.warn("No TEMPLATE_STYLE options, built-in document templates not installed");
            return;
        }
        String defaultStyle = options.defaultCode(OptionLists.TEMPLATE_STYLE);
        for (Doc doc : DOCS) {
            String html;
            try {
                html = new String(new ClassPathResource(doc.file()).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            } catch (Exception e) {
                log.warn("Could not read the built-in {} template: {}", doc.type(), e.getMessage());
                continue;
            }
            for (OptionItem style : styles) {
                String file = fileFor(style, doc);
                if (file == null) continue;
                try {
                    String styleHtml = file.equals(doc.file()) ? html : read(file);
                    install(doc, style, styleHtml, style.getCode().equals(defaultStyle));
                } catch (Exception e) {
                    log.warn("Could not install the {} {} template: {}", style.getCode(), doc.type(), e.getMessage());
                }
            }
        }
    }

    /**
     * The HTML file of a document in a style. A style whose meta has {@code docs} (document type to file
     * name under templates/documents) is only for those documents and uses its own file, like the
     * letter-style quotation or the landscape LR. Other styles cover every document with its shared file.
     */
    static String fileFor(OptionItem style, Doc doc) {
        JsonNode docs = OptionListService.parseMeta(style).path("docs");
        if (!docs.isObject() || docs.isEmpty()) return doc.file();
        JsonNode f = docs.get(doc.type());
        if (f == null || !f.isTextual() || f.asText().isBlank()) return null;
        String name = f.asText().trim();
        return name.startsWith("templates/") ? name : "templates/documents/" + name + (name.endsWith(".html") ? "" : ".html");
    }

    private static String read(String file) throws java.io.IOException {
        return new String(new ClassPathResource(file).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }

    void install(Doc doc, OptionItem style, String html, boolean isDefault) {
        String name = style.getLabel() + " " + doc.title();
        Template t = templateRepository.findFirstByTypeAndStyleCodeAndCompanyIdIsNull(doc.type(), style.getCode()).orElse(null);
        if (t == null && isDefault && doc.legacyName() != null) {
            // The old single built-in template becomes the default style, so companies that picked it keep it.
            t = templateRepository.findFirstByTypeAndNameAndCompanyIdIsNull(doc.type(), doc.legacyName()).orElse(null);
        }
        if (t != null && html.equals(t.getHtmlContent()) && name.equals(t.getName()) && style.getCode().equals(t.getStyleCode())
                && !Boolean.FALSE.equals(t.getIsActive())) {
            return;
        }
        boolean update = t != null;
        if (t == null) {
            t = new Template();
            t.setType(doc.type());
        }
        t.setName(name);
        t.setStyleCode(style.getCode());
        t.setIsActive(true);
        t.setFilePath(null);
        t.setHtmlContent(html);
        templateRepository.save(t);
        log.info("{} the {} {} template", update ? "Updated" : "Installed", style.getCode().toLowerCase(Locale.ROOT), doc.type());
    }
}
