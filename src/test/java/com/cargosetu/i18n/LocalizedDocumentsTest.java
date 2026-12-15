package com.cargosetu.i18n;

import com.cargosetu.template.BuiltInTemplatesRenderTest;
import com.cargosetu.utils.QrCodes;
import com.cargosetu.utils.utillity.PdfGenerator;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Hindi and bilingual PDFs, and the guard that every built-in label has a Hindi phrase. */
public class LocalizedDocumentsTest {

    private static final PhraseBook HI = PhraseBook.load(I18nService.PHRASES_HI);

    @Test
    void phraseBookMatchesExactAndPatterns() {
        assertEquals("तारीख", HI.translate("Date"));
        assertEquals("तारीख", HI.translate("  date "));
        assertEquals("Pune न्यायक्षेत्र के अधीन", HI.translate("Subject to Pune jurisdiction"));
        assertEquals("रु. 1,02,325.00", HI.translate("Rs 1,02,325.00"));
        assertEquals("कोटेशन सेव हो गया", HI.translate("Quotation saved"));
        assertEquals("ड्राफ्ट हटाया गया", HI.translate("Draft deleted"));
        assertNull(HI.translate("Flat 702, Kumar Classic, Baner"));
    }

    @Test
    void quotationPrintsInHindiAndBilingual() throws Exception {
        String html = BuiltInTemplatesRenderTest.render("quotation", "s-modern", quotationVars(false));
        String hindi = DocumentLocalizer.localize(html, HI, "HI");
        assertTrue(hindi.contains("कोटेशन नं."), "label in Hindi");
        assertTrue(hindi.contains("Baner"), "what people typed stays as written");
        assertTrue(hindi.contains("CS Devanagari"), "Hindi font embedded");
        assertTrue(hindi.contains("जाँच के लिए स्कैन करें"), "verify QR caption");
        String both = DocumentLocalizer.localize(html, HI, "BILINGUAL");
        assertTrue(both.contains("Date / तारीख"));
        assertEquals(html, DocumentLocalizer.localize(html, HI, "EN"), "English is untouched");
    }

    @Test
    void unregisteredCompanyPrintsAnEstimateWithoutGstFields() throws Exception {
        String html = BuiltInTemplatesRenderTest.render("quotation", "s-classic", quotationVars(true));
        assertTrue(html.contains(">ESTIMATE<"));
        assertTrue(html.contains("Estimate no."));
        assertFalse(html.contains(">SAC<"));
        assertTrue(html.contains("not registered under GST"));
    }

    /** Fails when a built-in template gains an English label without a Hindi phrase. */
    @Test
    void everyBuiltInLabelHasHindi() throws Exception {
        Set<String> skip = Set.of("S", "#", "GSTIN", "CGST", "SGST", "IGST", "SAC", "HSN", "GST", "PAN", "IFSC", "UPI", "IRN",
                "GSTIN:", "· IFSC", "· PAN", "Company", "Item");
        Pattern text = Pattern.compile(">([^<>]+)<");
        List<String> missing = new ArrayList<>();
        for (String file : List.of("quotation", "invoice", "receipt", "lr", "packing-list", "delivery-receipt", "voucher", "freight-bill", "hire-slip", "trip-sheet",
                "goods-declaration", "vehicle-condition", "run-sheet", "fleet-expiry", "damage-claim", "claim-settlement", "transit-insurance",
                "service-agreement", "claim-pack-cover", "quotation-letter", "lr-landscape")) {
            String src = new String(new ClassPathResource("templates/documents/" + file + ".html").getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8).replaceAll("(?s)<style.*?</style>", "");
            Matcher m = text.matcher(src);
            while (m.find()) {
                String s = DocumentLocalizer.unescape(m.group(1)).replaceAll("\\s+", " ").trim();
                if (s.isEmpty() || !s.matches(".*[A-Za-z]{2}.*") || skip.contains(s)) continue;
                if (HI.translate(s) == null) missing.add(file + ": " + s);
            }
        }
        assertTrue(missing.isEmpty(), "Add these to i18n/phrases_hi.tsv: " + missing);
    }

    /** Writes sample PDFs to $PDF_OUT for a look (skipped when the variable is not set). */
    @Test
    void writeSamplePdfs() throws Exception {
        String out = System.getenv("PDF_OUT");
        if (out == null) return;
        Files.createDirectories(Path.of(out));
        PdfGenerator pdf = new PdfGenerator();
        for (String lang : List.of("EN", "HI", "BILINGUAL")) {
            String html = BuiltInTemplatesRenderTest.render("quotation", "s-modern", quotationVars(false));
            html = DocumentLocalizer.localize(html, HI, lang);
            Files.write(Path.of(out, "quotation-" + lang + ".pdf"), pdf.generateDocumentPdf(html,
                    "EN".equals(lang) ? PdfGenerator.FOOTER_EN : PdfGenerator.FOOTER_NUMBERS));
        }
        String est = BuiltInTemplatesRenderTest.render("quotation", "s-classic", quotationVars(true));
        Files.write(Path.of(out, "estimate-unregistered.pdf"), pdf.generateDocumentPdf(est, PdfGenerator.FOOTER_EN));
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> quotationVars(boolean unregistered) throws Exception {
        java.lang.reflect.Method m = BuiltInTemplatesRenderTest.class.getDeclaredMethod("quotationVars");
        m.setAccessible(true);
        Map<String, Object> vars = new HashMap<>((Map<String, Object>) m.invoke(null));
        Map<String, Object> q = new HashMap<>((Map<String, Object>) vars.get("quotation"));
        q.put("title", unregistered ? "ESTIMATE" : "QUOTATION");
        q.put("estimate", unregistered);
        if (unregistered) q.put("taxMode", "NONE");
        vars.put("quotation", q);
        vars.put("unregistered", unregistered);
        vars.put("gstDeclaration", unregistered ? "We are not registered under GST, so no GST is charged." : null);
        vars.put("stamp", new HashMap<>(Map.of("label", "ACCEPTED", "color", "rgba(0,140,60,.16)")));
        vars.put("verifyQrBase64", QrCodes.pngBase64("https://example.in/public/verify/q-123", 200));
        vars.put("upiQrBase64", QrCodes.pngBase64("upi://pay?pa=setu@hdfc&am=10000.00&cu=INR", 240));
        return vars;
    }
}
