package com.cargosetu.template;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.cargosetu.template.BuiltInTemplatesRenderTest.d;
import static com.cargosetu.template.BuiltInTemplatesRenderTest.m;
import static org.junit.jupiter.api.Assertions.*;

/** Phase G3: summary box, charge badges, rate card, LR driver and demurrage, room groups, box labels, header extras. */
public class G3TemplateDetailsTest {

    private static final List<String> STYLES = List.of("s-classic", "s-modern", "s-minimal");

    @Test
    @SuppressWarnings("unchecked")
    void quotationShowsSummaryBadgesAndRateCard() throws Exception {
        Map<String, Object> vars = BuiltInTemplatesRenderTest.quotationVars();
        List<Map<String, Object>> lines = (List<Map<String, Object>>) vars.get("lines");
        lines.add(m("description", "Storage", "sacCode", "996729", "rate", d("1500"), "amount", d("1500"), "gstRate", "18%", "quantityText", "1 month",
                "percentOfDeclared", false, "gstApplicable", true, "reverseCharge", false, "counted", false,
                "treatment", m("label", "Optional", "color", "#1d4ed8", "atActuals", false, "hideAmount", false)));
        lines.add(m("description", "Toll and parking", "sacCode", null, "rate", d("0"), "amount", d("0"), "gstRate", "18%", "quantityText", "1",
                "percentOfDeclared", false, "gstApplicable", true, "reverseCharge", false, "counted", false,
                "treatment", m("label", "Extra at actuals", "color", "#b45309", "atActuals", true, "hideAmount", false)));
        vars.put("hasUncounted", true);
        vars.put("rateCard", List.of(m("description", "Pune to Bengaluru", "rate", d("38000"), "basis", "Per trip"),
                m("description", "Extra km", "rate", d("45"), "basis", "Per km")));
        vars.put("badges", List.of(m("label", "IBA approved", "short", "IBA", "color", "#15803d", "image", null, "certificateNo", "IBA/2026/118")));
        vars.put("watermark", m("text", "COPY", "logo", null));
        for (String style : STYLES) {
            String html = BuiltInTemplatesRenderTest.render("quotation", style, vars);
            assertTrue(html.contains("class=\"sumbox\""), "summary box");
            assertTrue(html.contains("Pune → Bengaluru"));
            assertTrue(html.contains(">Optional<") && html.contains(">At actuals<"), "treatment badge and amount");
            assertTrue(html.contains("Charges marked optional"));
            assertTrue(html.contains("Rate card") && html.contains("38,000.00") && html.contains("Per km"));
            assertTrue(html.contains("IBA approved") && html.contains("IBA/2026/118"), "badge");
            assertTrue(html.contains("class=\"wm\""), "watermark");
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void lrShowsDriverBarcodeAndDemurrage() throws Exception {
        Map<String, Object> vars = BuiltInTemplatesRenderTest.lrVars();
        Map<String, Object> lr = (Map<String, Object>) vars.get("lr");
        lr.put("driverLicenseNo", "MH1220110012345");
        lr.put("demurragePerDay", d("1500"));
        lr.put("demurrageFreeDays", 2);
        lr.put("barcodeBase64", com.cargosetu.utils.QrCodes.code128Base64("LR/26-27/0108", 360, 60));
        assertNotNull(lr.get("barcodeBase64"));
        String html = BuiltInTemplatesRenderTest.render("lr", "s-classic", vars);
        assertTrue(html.contains("MH1220110012345"));
        assertTrue(html.contains("Demurrage: Rs 1,500.00 per day after 2 free days from arrival."));
        assertTrue(html.contains("class=\"bc\""));
    }

    @Test
    void packingListGroupsByRoomWithCft() throws Exception {
        Map<String, Object> vars = BuiltInTemplatesRenderTest.packingVars();
        String html = BuiltInTemplatesRenderTest.render("packing-list", "s-modern", vars);
        assertTrue(html.contains("class=\"room\""));
        assertTrue(html.indexOf(">Kitchen<") > html.indexOf(">Living room<"));
    }

    @Test
    void boxLabelsRenderOneStickerPerLabel() throws Exception {
        List<Map<String, Object>> labels = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            labels.add(m("boxNo", "PL-006-" + i, "part", i + "/3", "itemName", "Books", "room", "Living room", "fragile", i == 1,
                    "barcodeBase64", com.cargosetu.utils.QrCodes.code128Base64("PL-006-" + i, 240, 44)));
        }
        Map<String, Object> vars = m("labels", labels,
                "labelInfo", m("customerName", "Rahul Deshmukh", "fromCity", "Pune", "toCity", "Bengaluru", "lrNo", "LR/26-27/0108"));
        String html = BuiltInTemplatesRenderTest.render("box-labels", "s-classic", vars);
        assertEquals(3, html.split("class=\"lbl\"", -1).length - 1);
        assertTrue(html.contains("PL-006-2") && html.contains("FRAGILE · HANDLE WITH CARE"));
    }

    /** Header badges used by the sample PDFs. */
    static List<Map<String, Object>> sampleBadges() {
        return List.of(m("label", "MSME registered", "short", "MSME", "color", "#1d4ed8", "image", null, "certificateNo", "UDYAM-MH-26-0012345"),
                m("label", "IBA approved", "short", "IBA", "color", "#15803d", "image", null, "certificateNo", null));
    }

    /**
     * Writes sample PDFs of a document in every style, in English and Hindi, to $SAMPLES_OUT
     * (skipped when the variable is not set). Used for review before release.
     */
    public static void writeSamples(String file, String name, Map<String, Object> vars) throws Exception {
        writeSamples(file, name, vars, STYLES);
    }

    public static void writeSamples(String file, String name, Map<String, Object> vars, List<String> styles) throws Exception {
        String out = System.getenv("SAMPLES_OUT");
        if (out == null) return;
        java.nio.file.Files.createDirectories(java.nio.file.Path.of(out));
        var pdf = new com.cargosetu.utils.utillity.PdfGenerator();
        var hindi = com.cargosetu.i18n.PhraseBook.load(com.cargosetu.i18n.I18nService.PHRASES_HI);
        Map<String, Object> withHeader = new java.util.HashMap<>(vars);
        withHeader.putIfAbsent("badges", sampleBadges());
        for (String style : styles) {
            String html = BuiltInTemplatesRenderTest.render(file, style, new java.util.HashMap<>(withHeader));
            for (String lang : List.of("EN", "HI")) {
                String localized = com.cargosetu.i18n.DocumentLocalizer.localize(html, hindi, lang);
                java.nio.file.Files.write(java.nio.file.Path.of(out, name + "-" + style.substring(2) + "-" + lang.toLowerCase() + ".pdf"),
                        pdf.generateDocumentPdf(localized, "EN".equals(lang)
                                ? com.cargosetu.utils.utillity.PdfGenerator.FOOTER_EN : com.cargosetu.utils.utillity.PdfGenerator.FOOTER_NUMBERS));
            }
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void writeSamplePdfs() throws Exception {
        if (System.getenv("SAMPLES_OUT") == null) return;
        Map<String, Object> q = BuiltInTemplatesRenderTest.quotationVars();
        List<Map<String, Object>> lines = (List<Map<String, Object>>) q.get("lines");
        lines.add(m("description", "Storage at destination", "sacCode", "996729", "rate", d("1500"), "amount", d("1500"), "gstRate", "18%",
                "quantityText", "1 month", "percentOfDeclared", false, "gstApplicable", true, "reverseCharge", false, "counted", false,
                "treatment", m("label", "Optional", "color", "#1d4ed8", "atActuals", false, "hideAmount", false)));
        lines.add(m("description", "Toll and parking", "sacCode", null, "rate", d("0"), "amount", d("0"), "gstRate", "18%",
                "quantityText", "1", "percentOfDeclared", false, "gstApplicable", true, "reverseCharge", false, "counted", false,
                "treatment", m("label", "Extra at actuals", "color", "#b45309", "atActuals", true, "hideAmount", false)));
        q.put("hasUncounted", true);
        writeSamples("quotation", "quotation", q);

        Map<String, Object> freight = BuiltInTemplatesRenderTest.quotationVars();
        ((Map<String, Object>) freight.get("quotation")).put("quoteType", "FREIGHT");
        freight.put("rateCard", List.of(m("description", "Pune to Delhi, 32 ft MXL", "rate", d("68000"), "basis", "Per trip"),
                m("description", "Part load", "rate", d("2800"), "basis", "Per ton"),
                m("description", "Detour beyond route", "rate", d("55"), "basis", "Per km")));
        writeSamples("quotation", "quotation-freight", freight);

        Map<String, Object> lr = BuiltInTemplatesRenderTest.lrVars();
        Map<String, Object> l = (Map<String, Object>) lr.get("lr");
        l.put("driverLicenseNo", "MH1220110012345");
        l.put("demurragePerDay", d("1500"));
        l.put("demurrageFreeDays", 2);
        l.put("barcodeBase64", com.cargosetu.utils.QrCodes.code128Base64("LR/26-27/0108", 360, 60));
        lr.put("copies", ((List<?>) lr.get("copies")).subList(0, 2));
        writeSamples("lr", "lr", lr);

        Map<String, Object> pl = BuiltInTemplatesRenderTest.packingVars();
        ((Map<String, Object>) pl.get("packingList")).put("totalCft", 412.5);
        for (Map<String, Object> it : (List<Map<String, Object>>) pl.get("items")) {
            it.put("cft", 12.5);
            it.putIfAbsent("photo", null);
        }
        writeSamples("packing-list", "packing-list", pl);

        List<Map<String, Object>> labels = new ArrayList<>();
        String[][] boxes = {{"PL-001-1", "Sofa set 3+1+1", "Living room", "1/3"}, {"PL-001-2", "Sofa set 3+1+1", "Living room", "2/3"},
                {"PL-004", "LED TV 55 inch", "Living room", null}, {"PL-011-1", "Utensils and crockery", "Kitchen", "1/6"},
                {"PL-018-1", "Queen bed, dismantled", "Bedroom 1", "1/4"}, {"PL-022-1", "Clothes", "Bedroom 2", "1/8"}};
        for (String[] b : boxes) {
            labels.add(m("boxNo", b[0], "part", b[3], "itemName", b[1], "room", b[2],
                    "fragile", b[1].contains("TV") || b[1].contains("crockery"),
                    "barcodeBase64", com.cargosetu.utils.QrCodes.code128Base64(b[0], 240, 44)));
        }
        writeSamples("box-labels", "box-labels", m("labels", labels,
                "labelInfo", m("customerName", "Rahul Deshmukh", "fromCity", "Pune", "toCity", "Bengaluru", "lrNo", "LR/26-27/0108")));
    }

    @Test
    void code128EncodesLrNumbers() {
        assertNotNull(com.cargosetu.utils.QrCodes.code128Base64("LR/26-27/0108", 360, 60));
        assertNull(com.cargosetu.utils.QrCodes.code128Base64(" ", 360, 60));
    }
}
