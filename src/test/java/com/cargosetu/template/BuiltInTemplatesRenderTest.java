package com.cargosetu.template;

import com.cargosetu.dto.CompanyDTO;
import com.cargosetu.utils.IndianMoney;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.StringTemplateResolver;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Renders every built-in document template in every style with sample data, so a wrong variable
 * name fails here instead of on a customer's PDF. Set the TEMPLATES_OUT environment variable to a folder to write the HTML out.
 */
public class BuiltInTemplatesRenderTest {

    public static final List<String> STYLES = List.of("s-classic", "s-modern", "s-minimal");

    @Test
    void quotationRendersInEveryStyle() throws Exception {
        for (String style : STYLES) {
            String html = render("quotation", style, quotationVars());
            assertTrue(html.contains("QTN/26-27/0042-R1"));
            assertTrue(html.contains("1,02,325.00"));
            assertTrue(html.contains("class=\"" + style + "\""));
        }
    }

    @Test
    void lrRendersOnePagePerCopy() throws Exception {
        for (String style : STYLES) {
            String html = render("lr", style, lrVars());
            assertTrue(html.contains("Consignee copy"));
            assertTrue(html.contains("8,920 kg"));
            assertTrue(html.split("class=\"page\"", -1).length - 1 == 4, "four copies");
        }
    }

    @Test
    void packingListRendersInEveryStyle() throws Exception {
        for (String style : STYLES) {
            String html = render("packing-list", style, packingVars());
            assertTrue(html.contains("PL-004"));
            assertTrue(html.contains("SC Minor scratch"));
            assertTrue(html.contains("2,69,500"));
        }
    }

    @Test
    void letterQuotationRendersInBothStyles() throws Exception {
        for (String style : List.of("s-letterhead", "s-bright")) {
            Map<String, Object> vars = new HashMap<>(quotationVars());
            vars.put("branches", branches());
            String html = render("quotation-letter", style, vars);
            assertTrue(html.contains("QTN/26-27/0042-R1"));
            assertTrue(html.contains("1,02,325.00"));
            assertTrue(html.contains("class=\"" + style + "\""));
            assertTrue(html.contains("Dear Sir / Madam"));
            assertTrue(html.contains(">Rates hold for the items and floors listed.<"), "terms numbered without the typed 1.");
            assertTrue(html.contains("B.O. :"), "branch office line");
            assertTrue(html.contains("BENGALURU"), "branch phones at the foot");
            assertTrue(html.contains("TOKEN"));
        }
        // No branches, no terms: still renders.
        Map<String, Object> vars = new HashMap<>(quotationVars());
        @SuppressWarnings("unchecked") Map<String, Object> q = new HashMap<>((Map<String, Object>) vars.get("quotation"));
        q.put("terms", null);
        vars.put("quotation", q);
        vars.put("branches", List.of());
        assertTrue(render("quotation-letter", "s-letterhead", vars).contains("Sub: Quotation for packing and moving"));
    }

    @Test
    void landscapeLrRendersOnePagePerCopy() throws Exception {
        for (String style : List.of("s-landscape", "s-landscape_modern")) {
            String html = render("lr-landscape", style, lrVars());
            assertTrue(html.contains("size: A4 landscape"));
            assertTrue(html.contains("Consignee copy"));
            assertTrue(html.contains("8,920 kg"));
            assertTrue(html.split("class=\"page\"", -1).length - 1 == 4, "four copies");
        }
    }

    static List<Map<String, Object>> branches() {
        return List.of(
                m("name", "Head office", "city", "Pune", "phone", "9876543210", "headOffice", true, "address", "Plot 14, Hadapsar, Pune - 411013"),
                m("name", "Bengaluru", "city", "Bengaluru", "phone", "9379516333", "headOffice", false, "address", "12 Outer Ring Road, Marathahalli, Bengaluru - 560037"),
                m("name", "Mumbai", "city", "Mumbai", "phone", "9911447716", "headOffice", false, "address", null));
    }

    public static String render(String file, String style, Map<String, Object> vars) throws Exception {
        return render(file, style, vars, true);
    }

    /** With fillMissing false the variables are used as given, as the real service builds them. */
    public static String render(String file, String style, Map<String, Object> vars, boolean fillMissing) throws Exception {
        String src = new String(new ClassPathResource("templates/documents/" + file + ".html").getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        StringTemplateResolver resolver = new StringTemplateResolver();
        resolver.setTemplateMode(TemplateMode.HTML);
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        Context ctx = new Context();
        ctx.setVariable("inr", new IndianMoney());
        ctx.setVariable("company", company());
        ctx.setVariable("docStyle", style);
        // Real variables are DTOs converted to maps, so every field is a key (null when empty).
        // The samples here only set some; add the others the template reads as null.
        // (A separate check compares template keys against the DTO fields.)
        for (Map.Entry<String, Object> e : vars.entrySet()) {
            if (fillMissing && e.getValue() instanceof Map<?, ?> map) fillKeys(src, e.getKey(), map);
        }
        if (fillMissing && vars.get("lr") instanceof Map<?, ?> lr) {
            for (String party : List.of("consignor", "consignee", "payer")) {
                if (lr.get(party) instanceof Map<?, ?> pm) fillKeys(src, "lr." + party, pm);
            }
        }
        vars.forEach(ctx::setVariable);
        String html = engine.process(src, ctx);
        String out = System.getenv("TEMPLATES_OUT");
        if (out != null) {
            Files.createDirectories(Path.of(out));
            Files.writeString(Path.of(out, file + "-" + style.substring(2) + ".html"), html);
        }
        return html;
    }

    @SuppressWarnings("unchecked")
    static void fillKeys(String src, String name, Map<?, ?> map) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b" + java.util.regex.Pattern.quote(name) + "\\.(\\w+)").matcher(src);
        while (m.find()) ((Map<String, Object>) map).putIfAbsent(m.group(1), null);
    }

    static CompanyDTO company() {
        CompanyDTO c = new CompanyDTO();
        c.setCompanyName("Setu Movers & Logistics");
        c.setLegalName("Setu Movers and Logistics Pvt Ltd");
        c.setAddress("Plot 14, Hadapsar Industrial Estate");
        c.setCity("Pune");
        c.setState("Maharashtra");
        c.setPincode("411013");
        c.setGstNumber("27ABCDE1234F1Z5");
        c.setPanNumber("ABCDE1234F");
        c.setContactNo1(9876543210L);
        c.setCompanyEmail("bookings@setumovers.in");
        c.setBrandColor("#1240e0");
        c.setBankName("HDFC Bank");
        c.setBankBranch("Hadapsar, Pune");
        c.setAccountNo("50200012345678");
        c.setIfscCode("HDFC0000123");
        c.setUpiId("setumovers@hdfcbank");
        c.setSignatoryName("Umesh Sharma");
        c.setSignatoryDesignation("Proprietor");
        c.setTagline("Trusted household movers since 2005");
        return c;
    }

    static Map<String, Object> m(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    static BigDecimal d(String v) { return new BigDecimal(v); }

    static Map<String, Object> quotationVars() {
        Map<String, Object> q = m("displayNo", "QTN/26-27/0042-R1", "quoteDate", "08 Dec 2026", "validTill", "15 Dec 2026",
                "moveDate", "20 Dec 2026", "placeOfSupplyName", "Maharashtra (27)", "quoteType", "HOUSEHOLD",
                "fromAddress", "Flat 702, Kumar Classic, Baner", "fromCity", "Pune", "toAddress", "Villa 18, Prestige Lakeside, Whitefield",
                "toCity", "Bengaluru", "itemCount", 86, "roomCount", 5, "totalCft", d("410"), "suggestedTruckLabel", "17 ft closed container",
                "truckTrips", 1, "declaredValue", d("400000"), "taxMode", "INTRA", "subtotal", d("92500"), "discountAmount", d("0"),
                "taxableTotal", d("92500"), "cgst", d("4912.50"), "sgst", d("4912.50"), "roundOff", d("0"), "grandTotal", d("102325"),
                "advanceAmount", d("25000"), "notes", "Packing on 19 Dec, loading on 20 Dec morning.",
                "terms", "1. Rates hold for the items and floors listed.\n2. Goods move at owner's risk unless insured.\n3. Cash, jewellery and documents are not carried.");
        List<Map<String, Object>> lines = new ArrayList<>();
        Object[][] rows = {{"Packing materials and labour", "998540", "18000", "18%"}, {"Loading at origin", "996719", "3500", "18%"},
                {"Transportation Pune to Bengaluru", "996791", "38000", "5%"}, {"Unloading and unpacking", "996719", "4000", "18%"},
                {"Car transport", "996791", "14500", "5%"}, {"Furniture dismantle and re-assembly", "998729", "2500", "18%"}};
        for (Object[] r : rows) {
            lines.add(m("description", r[0], "sacCode", r[1], "rate", d((String) r[2]), "amount", d((String) r[2]), "gstRate", r[3],
                    "quantityText", "1 job", "percentOfDeclared", false, "gstApplicable", true, "reverseCharge", false));
        }
        lines.add(m("description", "Transit insurance", "sacCode", "997136", "rate", d("3"), "amount", d("12000"), "gstRate", "18%",
                "quantityText", "on declared value", "percentOfDeclared", true, "gstApplicable", true, "reverseCharge", false));
        Map<String, Object> customer = m("displayName", "Rahul Deshmukh", "billingAddress", "Flat 702, Kumar Classic, Baner, Pune, Maharashtra 411045",
                "mobile", "+91 98220 11223", "customerCode", "SM-R0012");
        return m("quotation", q, "lines", lines, "customer", customer);
    }

    static Map<String, Object> lrVars() {
        Map<String, Object> consignor = m("name", "Acme Steels Pvt Ltd", "address", "Plot D-17, MIDC Bhosari", "city", "Pune", "stateName", "Maharashtra",
                "pincode", "411026", "gstin", "27AACCA1234F1Z5", "phone", "+91 98220 12345");
        Map<String, Object> consignee = m("name", "Delhi Traders", "address", "Shop 12, Karol Bagh", "city", "New Delhi", "stateName", "Delhi",
                "pincode", "110005", "gstin", "07AAAFD1234E1Z2", "phone", "+91 98111 22233");
        Map<String, Object> lr = m("displayNo", "LR/26-27/0108", "lrDate", "08 Dec 2026", "fromCity", "Pune", "fromStateName", "Maharashtra",
                "toCity", "New Delhi", "toStateName", "Delhi", "vehicleNo", "MH 12 QW 4521", "consignor", consignor, "consignee", consignee,
                "payer", consignor, "paymentTermLabel", "To be billed", "gstPayerLabel", "Consignor", "riskTypeLabel", "At owner's risk",
                "ewayBillNo", "341012345678", "ewayBillValidTill", "12 Dec 2026", "goodsInvoiceNo", "INV-889", "goodsInvoiceDate", "07 Dec 2026",
                "goodsValue", d("485000"), "totalPackages", 58, "totalActualWeight", d("8920.00"), "totalChargedWeight", d("9800.00"),
                "freightTotal", d("30140"), "advanceReceived", d("5000"), "balanceDue", d("25140"), "remarks", "Handle with care.",
                "terms", "1. Goods are carried at owner's risk.\n2. Contents as declared by the consignor.", "driverName", "Suresh Patil",
                "driverPhone", "+91 94140 11111", "cancelled", false, "delivered", false);
        List<Map<String, Object>> packages = List.of(
                m("packageCount", 40, "packingType", "Bundle", "description", "MS steel pipes", "hsnCode", "7306", "actualWeight", d("8200"), "chargedWeight", d("9000")),
                m("packageCount", 12, "packingType", "Box", "description", "Pipe fittings", "hsnCode", "7307", "actualWeight", d("300"), "chargedWeight", d("300")),
                m("packageCount", 6, "packingType", "Crate", "description", "Gate valves", "hsnCode", "8481", "actualWeight", d("420"), "chargedWeight", d("500")));
        List<Map<String, Object>> charges = List.of(
                m("description", "Freight", "amount", d("27440"), "quantityText", "9.8 t x Rs 2,800"),
                m("description", "Hamali", "amount", d("1200"), "quantityText", ""),
                m("description", "Door collection", "amount", d("600"), "quantityText", ""),
                m("description", "Door delivery", "amount", d("800"), "quantityText", ""),
                m("description", "LR charge", "amount", d("100"), "quantityText", ""));
        List<Map<String, Object>> copies = List.of(
                m("label", "Consignor copy", "paper", "#ffffff", "hideFreight", false),
                m("label", "Consignee copy", "paper", "#fbe4eb", "hideFreight", false),
                m("label", "Driver copy", "paper", "#fff5c8", "hideFreight", true),
                m("label", "Office copy", "paper", "#e2f4e5", "hideFreight", false));
        return m("lr", lr, "packages", packages, "charges", charges, "copies", copies);
    }

    static Map<String, Object> packingVars() {
        Object[][] rows = {{"PL-001", "Living room", "Sofa set 3+1+1", "Bubble wrap + Corrugated sheet", 3, "G", "Good", "", 45000},
                {"PL-004", "Living room", "LED TV 55 inch", "TV carton", 1, "SC", "Minor scratch", "Scratch on bezel", 52000},
                {"PL-005", "Living room", "Centre table, glass top", "Wooden crate", 1, "G", "Good", "", 9000},
                {"PL-006", "Living room", "Books", "5 ply carton", 4, "G", "Good", "", 4000},
                {"PL-010", "Kitchen", "Refrigerator 300 L", "Bubble wrap + Stretch film", 1, "D", "Minor dent", "Dent on right door", 28000},
                {"PL-011", "Kitchen", "Utensils and crockery", "5 ply carton", 6, "FR", "Fragile", "", 12000},
                {"PL-017", "Kitchen", "Microwave oven", "Original box", 1, "G", "Good", "", 8000},
                {"PL-018", "Bedroom 1", "Queen bed, dismantled", "Bubble wrap + Corrugated sheet", 4, "G", "Good", "4 parts", 30000},
                {"PL-020", "Bedroom 1", "Wardrobe 3 door", "Corrugated sheet", 1, "W", "Worn", "Worn edges", 22000},
                {"PL-021", "Bedroom 1", "Mattress", "Mattress cover", 1, "G", "Good", "", 12000},
                {"PL-022", "Bedroom 2", "Clothes", "Wardrobe carton", 8, "G", "Good", "", 16000},
                {"PL-030", "Utility", "Washing machine 7 kg", "Bubble wrap + Stretch film", 1, "G", "Good", "Drum locked", 21000},
                {"PL-031", "Utility", "Bicycle", "Bubble wrap", 1, "SC", "Minor scratch", "", 9000},
                {"PL-032", "Balcony", "Potted plants", "Open crate", 3, "PBO", "Packed by owner", "Owner's risk", 1500}};
        List<Map<String, Object>> items = new ArrayList<>();
        for (Object[] r : rows) {
            items.add(m("tagNo", r[0], "room", r[1], "itemName", r[2], "packing", r[3], "quantity", r[4], "conditionCode", r[5],
                    "conditionLabel", r[6], "remarks", r[7], "value", (double) (int) r[8], "unloaded", false));
        }
        List<Map<String, Object>> conditions = new ArrayList<>();
        String[][] cs = {{"G", "Good"}, {"N", "New"}, {"SC", "Minor scratch"}, {"D", "Minor dent"}, {"CH", "Chipped"}, {"W", "Worn"},
                {"ST", "Stained"}, {"BR", "Damaged"}, {"FR", "Fragile"}, {"PBO", "Packed by owner"}};
        for (String[] c : cs) conditions.add(m("code", c[0], "label", c[1]));
        Map<String, Object> list = m("listNo", "PKL-118", "quotationNo", "QTN/26-27/0042-R1", "lrNo", "LR/26-27/0109",
                "moveDate", "20 Dec 2026", "vehicleNo", "MH 12 RT 7781", "customerName", "Rahul Deshmukh", "customerMobile", "+91 98220 11223",
                "fromAddress", "Flat 702, Kumar Classic, Baner, Pune, 411045", "fromFloor", "3rd floor, lift",
                "toAddress", "Villa 18, Prestige Lakeside, Whitefield, Bengaluru, 560066", "toFloor", "2nd floor, lift",
                "itemCount", items.size(), "packageCount", 36, "roomCount", 6, "declaredValue", d("269500"));
        // Grouped by room, as TemplateService.packingListVariables builds it.
        Map<String, Map<String, Object>> groups = new java.util.LinkedHashMap<>();
        int serial = 0;
        for (Map<String, Object> it : items) {
            it.put("serial", ++serial);
            String room = String.valueOf(it.get("room"));
            Map<String, Object> g = groups.computeIfAbsent(room, k -> new java.util.HashMap<>(Map.of("name", k, "items", new ArrayList<Map<String, Object>>(), "packages", 0, "cft", 0d)));
            @SuppressWarnings("unchecked") List<Map<String, Object>> gi = (List<Map<String, Object>>) g.get("items");
            gi.add(it);
            g.put("packages", (Integer) g.get("packages") + ((Number) it.get("quantity")).intValue());
        }
        return m("packingList", list, "items", items, "conditions", conditions, "roomGroups", new ArrayList<>(groups.values()));
    }
}
