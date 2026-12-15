package com.cargosetu.template;

import com.cargosetu.model.OptionItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Styles made for one document: the letter-style quotation and the landscape LR. */
public class LetterAndLandscapeTemplatesTest {

    static OptionItem style(String code, String meta) {
        OptionItem o = new OptionItem();
        o.setListCode("TEMPLATE_STYLE");
        o.setCode(code);
        o.setLabel(code);
        o.setMetaJson(meta);
        return o;
    }

    static DocumentTemplateInstaller.Doc doc(String type) {
        return DocumentTemplateInstaller.DOCS.stream().filter(d -> d.type().equals(type)).findFirst().orElseThrow();
    }

    @Test
    void stylesWithDocsAreOnlyForThoseDocuments() {
        OptionItem letter = style("LETTERHEAD", "{\"docs\":{\"QUOTATION\":\"quotation-letter\"}}");
        assertEquals("templates/documents/quotation-letter.html", DocumentTemplateInstaller.fileFor(letter, doc("QUOTATION")));
        assertNull(DocumentTemplateInstaller.fileFor(letter, doc("LR")));
        assertNull(DocumentTemplateInstaller.fileFor(letter, doc("INVOICE")));

        OptionItem land = style("LANDSCAPE", "{\"docs\":{\"LR\":\"lr-landscape.html\"}}");
        assertEquals("templates/documents/lr-landscape.html", DocumentTemplateInstaller.fileFor(land, doc("LR")));
        assertNull(DocumentTemplateInstaller.fileFor(land, doc("QUOTATION")));

        // Shared styles cover every document with its own file.
        OptionItem classic = style("CLASSIC", null);
        assertEquals("templates/documents/lr.html", DocumentTemplateInstaller.fileFor(classic, doc("LR")));
        assertEquals("templates/documents/invoice.html", DocumentTemplateInstaller.fileFor(classic, doc("INVOICE")));
    }

    @Test
    void everyDocsFileExists() throws Exception {
        for (String f : List.of("quotation-letter", "lr-landscape")) {
            new org.springframework.core.io.ClassPathResource("templates/documents/" + f + ".html").getInputStream().close();
        }
    }

    /** Sample PDFs in $SAMPLES_OUT, English and Hindi (skipped when the variable is not set). */
    @Test
    @SuppressWarnings("unchecked")
    void writeSamplePdfs() throws Exception {
        if (System.getenv("SAMPLES_OUT") == null) return;
        Map<String, Object> q = new HashMap<>(BuiltInTemplatesRenderTest.quotationVars());
        q.put("branches", BuiltInTemplatesRenderTest.branches());
        List<Map<String, Object>> lines = (List<Map<String, Object>>) q.get("lines");
        lines.add(BuiltInTemplatesRenderTest.m("description", "Car transportation", "sacCode", "996791", "rate", BigDecimal.ZERO,
                "amount", BigDecimal.ZERO, "gstRate", "5%", "quantityText", "1 job", "percentOfDeclared", false, "gstApplicable", true,
                "reverseCharge", false));
        Map<String, Object> quote = new HashMap<>((Map<String, Object>) q.get("quotation"));
        quote.put("terms", "1. Please keep cash and jewellery in your custody.\n2. 80% of the charges in advance with the order and 20% at delivery.\n"
                + "3. Electrical and plumbing work is to be done at your end.\n4. Gas cylinders, arms, liquor and food items are not carried.\n"
                + "5. This quotation is valid for three months.");
        q.put("quotation", quote);
        G3TemplateDetailsTest.writeSamples("quotation-letter", "quotation", q, List.of("s-letterhead", "s-bright"));

        Map<String, Object> lr = BuiltInTemplatesRenderTest.lrVars();
        Map<String, Object> l = (Map<String, Object>) lr.get("lr");
        l.put("driverLicenseNo", "MH1220110012345");
        l.put("demurragePerDay", new BigDecimal("1500"));
        l.put("demurrageFreeDays", 2);
        l.put("barcodeBase64", com.cargosetu.utils.QrCodes.code128Base64("LR/26-27/0108", 360, 60));
        lr.put("copies", ((List<?>) lr.get("copies")).subList(0, 3));
        G3TemplateDetailsTest.writeSamples("lr-landscape", "lr", lr, List.of("s-landscape", "s-landscape_modern"));
    }
}
