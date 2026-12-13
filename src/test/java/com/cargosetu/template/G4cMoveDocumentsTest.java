package com.cargosetu.template;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.i18n.I18nService;
import com.cargosetu.links.DocType;
import com.cargosetu.links.DocumentLinkService;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.model.Company;
import com.cargosetu.movedocs.*;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.ShiftingRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.service.TestOptionLists;
import com.cargosetu.shifting.entity.ShiftInventoryItem;
import com.cargosetu.shifting.repository.ShiftInventoryItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Phase G4c: household goods declaration, vehicle condition report, customer survey link. */
public class G4cMoveDocumentsTest {

    private static final List<String> STYLES = List.of("s-classic", "s-modern", "s-minimal");

    private final OptionListService options = TestOptionLists.service();
    private final LoggedInUser user = new LoggedInUser();
    private final Shifting shifting = new Shifting();
    private final List<ShiftInventoryItem> inventoryRows = new ArrayList<>();
    private final Map<String, SurveyLink> links = new HashMap<>();
    private MoveDocSupport support;
    private DocumentLinkService docLinks;
    private ShiftInventoryItemRepository inventory;
    private GoodsDeclarationService declarations;
    private VehicleConditionService vehicles;
    private SurveyLinkService surveys;
    private int numbers = 0;

    @BeforeEach
    void setUp() throws Exception {
        user.setCompanyId(5);
        user.setStaffId(1L);
        user.setFirstName("Ravi");
        user.setLastName("Patil");
        Customer c = new Customer();
        c.setFirstName("Anita");
        c.setLastName("Deshmukh");
        c.setMobileNo("9876500011");
        shifting.setShiftingId(11L);
        shifting.setCompanyId(5);
        shifting.setCustomer(c);
        shifting.setShiftFromCity("Pune");
        shifting.setShiftToCity("Bengaluru");
        shifting.setFromAddress("Flat 402, Sai Heights, Baner");
        shifting.setToAddress("12, 5th Cross, Indiranagar");
        shifting.setShiftingStartDate(LocalDate.of(2026, 12, 20));
        shifting.setAcceptedQuotationId(77L);
        inventoryRows.add(item("Living room", "Sofa (3 seater)", 1, 25000.0, "GOOD"));
        inventoryRows.add(item("Living room", "LED TV 55\"", 1, 45000.0, "MINOR_SCRATCH"));
        inventoryRows.add(item("Bedroom 1", "Double bed", 1, 30000.0, "GOOD"));
        inventoryRows.add(item("Kitchen", "Carton (medium)", 12, 500.0, "GOOD"));

        ShiftingRepository shiftings = mock(ShiftingRepository.class);
        when(shiftings.findById(11L)).thenReturn(Optional.of(shifting));
        support = mock(MoveDocSupport.class);
        when(support.shifting(5, 11L)).thenReturn(shifting);
        when(support.shifting(eq(5), argThat(id -> id != null && id != 11L))).thenThrow(new NoSuchElementException("Move not found"));
        when(support.upload(any(), anyString(), anyString())).thenAnswer(a -> {
            org.springframework.web.multipart.MultipartFile f = a.getArgument(0);
            return f == null || f.isEmpty() ? null : a.getArgument(1) + f.getName();
        });
        String sign = signaturePng();
        when(support.base64(anyString())).thenAnswer(a -> ((String) a.getArgument(0)).contains("photos") ? null : sign);
        inventory = mock(ShiftInventoryItemRepository.class);
        when(inventory.findByShifting_ShiftingIdOrderByIdAsc(11L)).thenAnswer(a -> inventoryRows);
        DocumentNumberService numberService = mock(DocumentNumberService.class);
        when(numberService.nextNumber(eq(5), anyString())).thenAnswer(a ->
                ("GOODS_DECLARATION".equals(a.getArgument(1)) ? "SM-GD-" : "SM-VC-") + String.format("%04d", ++numbers));
        docLinks = mock(DocumentLinkService.class);

        GoodsDeclarationRepository gdRepo = mock(GoodsDeclarationRepository.class);
        when(gdRepo.save(any())).thenAnswer(a -> {
            GoodsDeclaration g = a.getArgument(0);
            if (g.getDeclarationId() == null) g.setDeclarationId(100L + numbers);
            return g;
        });
        declarations = new GoodsDeclarationService(gdRepo, inventory, support, options, numberService, docLinks);

        VehicleConditionRepository vcRepo = mock(VehicleConditionRepository.class);
        when(vcRepo.save(any())).thenAnswer(a -> {
            VehicleCondition v = a.getArgument(0);
            if (v.getReportId() == null) v.setReportId(200L + numbers);
            return v;
        });
        vehicles = new VehicleConditionService(vcRepo, mock(LorryReceiptRepository.class), support, options, numberService, docLinks);

        SurveyLinkRepository slRepo = mock(SurveyLinkRepository.class);
        when(slRepo.save(any())).thenAnswer(a -> {
            SurveyLink l = a.getArgument(0);
            links.put(l.getToken(), l);
            return l;
        });
        when(slRepo.findByToken(anyString())).thenAnswer(a -> Optional.ofNullable(links.get((String) a.getArgument(0))));
        when(slRepo.findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(5, 11L)).thenAnswer(a -> new ArrayList<>(links.values()));
        CompanyRepository companies = mock(CompanyRepository.class);
        Company co = new Company();
        co.setCompanyName("Shree Movers");
        when(companies.findById(5)).thenReturn(Optional.of(co));
        I18nService i18n = mock(I18nService.class);
        when(i18n.optionLabel(any(), any())).thenAnswer(a -> ((com.cargosetu.model.OptionItem) a.getArgument(0)).getLabel());
        surveys = new SurveyLinkService(slRepo, shiftings, inventory, companies, support, options, i18n);
    }

    // ── Goods declaration ───────────────────────────────────────────

    @Test
    void declarationDraftComesFromThePackingList() {
        GoodsDeclarationData d = declarations.draft(user, 11L);
        assertEquals("Anita Deshmukh", d.getCustomerName());
        assertEquals("OWNER", d.getRiskType());
        assertEquals(4, d.getItems().size());
        assertEquals(15, d.getTotalPieces());
        money("106000", d.getTotalValue());
        assertEquals("Minor scratch", d.getItems().get(1).getConditionLabel());
    }

    @Test
    void declarationIsNumberedSignedAndLinkedToTheQuotation() {
        GoodsDeclarationData d = declarations.draft(user, 11L);
        d.getItems().get(3).setQuantity(10);
        GoodsDeclarationData saved = declarations.create(user, 11L, d, png("signature"));
        assertEquals("SM-GD-0001", saved.getDeclarationNo());
        assertTrue(saved.isSigned());
        assertNotNull(saved.getSignedAt());
        assertEquals(13, saved.getTotalPieces());
        money("105000", saved.getTotalValue());
        verify(docLinks).link(eq(5), eq(DocType.QUOTATION), eq(77L), eq(DocType.GOODS_DECLARATION), anyLong());
    }

    @Test
    void declarationNeedsItemsAndAValidRisk() {
        GoodsDeclarationData empty = new GoodsDeclarationData();
        assertThrows(IllegalArgumentException.class, () -> declarations.create(user, 11L, empty, null));
        GoodsDeclarationData d = declarations.draft(user, 11L);
        d.setRiskType("NONE");
        assertThrows(IllegalArgumentException.class, () -> declarations.create(user, 11L, d, null));
        GoodsDeclarationData neg = declarations.draft(user, 11L);
        neg.getItems().get(0).setDeclaredValue(new BigDecimal("-1"));
        assertThrows(IllegalArgumentException.class, () -> declarations.create(user, 11L, neg, null));
        assertThrows(NoSuchElementException.class, () -> declarations.draft(user, 99L));
    }

    @Test
    void declarationPrintsInEveryStyle() throws Exception {
        GoodsDeclarationData d = declarations.draft(user, 11L);
        d.setSignedPlace("Pune");
        declarations.create(user, 11L, d, png("signature"));
        GoodsDeclaration g = captureDeclaration();
        Map<String, Object> vars = declarations.templateVariables(g, shifting);
        for (String style : STYLES) {
            String html = BuiltInTemplatesRenderTest.render("goods-declaration", style, new HashMap<>(vars), false);
            assertTrue(html.contains("GOODS DECLARATION"));
            assertTrue(html.contains("I, Anita Deshmukh, declare that"));
            assertTrue(html.contains("owner&#39;s risk") || html.contains("owner's risk"));
            assertTrue(html.contains("1,06,000.00"));
            assertTrue(html.contains("LED TV 55"));
        }
        G3TemplateDetailsTest.writeSamples("goods-declaration", "goods-declaration", vars);
    }

    // ── Vehicle condition report ────────────────────────────────────

    @Test
    void vehicleReportKeepsChecksMarksAndSignatures() {
        VehicleConditionData saved = vehicles.create(user, carReport(), List.of(png("photos"), png("photos")),
                png("customerSignature"), png("staffSignature"));
        assertEquals("SM-VC-0001", saved.getReportNo());
        assertEquals("MH12AB1234", saved.getRegistrationNo());
        assertEquals("PICKUP", saved.getStage());
        assertEquals("CAR", saved.getDiagram());
        assertEquals(3, saved.getChecks().size());
        assertEquals(2, saved.getMarks().size());
        assertEquals(2, saved.getPhotoCount());
        assertTrue(saved.isCustomerSigned());
        assertTrue(saved.isStaffSigned());
        assertEquals("Anita Deshmukh", saved.getCustomerName());
        assertEquals("Ravi Patil", saved.getStaffName());
        verify(docLinks).link(eq(5), eq(DocType.QUOTATION), eq(77L), eq(DocType.VEHICLE_CONDITION), anyLong());
    }

    @Test
    void vehicleReportChecksItsInput() {
        VehicleConditionData noNote = carReport();
        noNote.getChecks().get(1).setNote(null);
        assertThrows(IllegalArgumentException.class, () -> vehicles.create(user, noNote, null, null, null));
        VehicleConditionData outside = carReport();
        outside.getMarks().get(0).setX(new BigDecimal("1.2"));
        assertThrows(IllegalArgumentException.class, () -> vehicles.create(user, outside, null, null, null));
        VehicleConditionData noReg = carReport();
        noReg.setRegistrationNo(" ");
        assertThrows(IllegalArgumentException.class, () -> vehicles.create(user, noReg, null, null, null));
        VehicleConditionData noMove = carReport();
        noMove.setShiftingId(null);
        assertThrows(IllegalArgumentException.class, () -> vehicles.create(user, noMove, null, null, null));
    }

    @Test
    void vehicleReportPrintsCarAndBike() throws Exception {
        vehicles.create(user, carReport(), null, png("customerSignature"), png("staffSignature"));
        VehicleCondition car = captureVehicle(1);
        Map<String, Object> carVars = vehicles.templateVariables(car);
        vehicles.addMove(carVars, shifting);
        VehicleConditionData bike = carReport();
        bike.setVehicleType("BIKE");
        bike.setRegistrationNo("mh12xy9876");
        bike.setMakeModel("Royal Enfield Classic 350");
        bike.getChecks().remove(2);
        vehicles.create(user, bike, null, png("customerSignature"), null);
        VehicleCondition b = captureVehicle(2);
        Map<String, Object> bikeVars = vehicles.templateVariables(b);
        for (String style : STYLES) {
            String html = BuiltInTemplatesRenderTest.render("vehicle-condition", style, new HashMap<>(carVars), false);
            assertTrue(html.contains("VEHICLE CONDITION REPORT"));
            assertTrue(html.contains("MH12AB1234"));
            assertTrue(html.contains("left:30%;top:20%"));
            assertTrue(html.contains("Pune → Bengaluru"));
            assertTrue(html.contains("Scratch on rear bumper"));
            assertTrue(html.contains("45,210 km"));
            String bh = BuiltInTemplatesRenderTest.render("vehicle-condition", style, new HashMap<>(bikeVars), false);
            assertTrue(bh.contains("MH12XY9876"));
            assertTrue(bh.contains("<circle cx=\"158\""));
        }
        G3TemplateDetailsTest.writeSamples("vehicle-condition", "vehicle-condition", carVars);
        G3TemplateDetailsTest.writeSamples("vehicle-condition", "vehicle-condition-bike", bikeVars);
    }

    // ── Survey link ─────────────────────────────────────────────────

    @Test
    void surveyLinkFillsThePackingListOnce() {
        SurveyLinkData.Link link = surveys.create(user, 11L, null);
        assertEquals(24, link.getToken().length());
        assertEquals("ACTIVE", link.getState());
        assertTrue(link.getUrl().endsWith("/public/survey/" + link.getToken()));

        SurveyLinkData.Form form = surveys.form(link.getToken(), "EN");
        assertEquals("Shree Movers", form.getCompanyName());
        assertEquals("Anita", form.getCustomerName());
        assertEquals("ACTIVE", form.getState());
        assertFalse(form.getItems().isEmpty());

        SurveyLinkData.Submission sub = new SurveyLinkData.Submission();
        sub.getItems().add(surveyItem("LIVING", "SOFA_3", null, 1, "20000"));
        sub.getItems().add(surveyItem("KITCHEN", null, "Microwave", 1, null));
        sub.getItems().add(surveyItem("Garage", null, "Bicycle", 2, "5000"));
        sub.getItems().add(surveyItem("KITCHEN", null, " ", 1, null));
        sub.setNote("Lift available at both ends");
        assertEquals(3, surveys.submit(link.getToken(), sub));
        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<ShiftInventoryItem>> rows = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(inventory).saveAll(rows.capture());
        assertEquals("Living room", rows.getValue().get(0).getRoomName());
        assertEquals("SOFA_3", rows.getValue().get(0).getItemName());
        assertEquals("SOFA_3", rows.getValue().get(0).getItemType());
        assertEquals("Garage", rows.getValue().get(2).getRoomName());
        assertEquals("GOOD", rows.getValue().get(0).getConditionStatus());
        assertSame(shifting, rows.getValue().get(1).getShifting());

        assertEquals("SUBMITTED", surveys.form(link.getToken(), "EN").getState());
        assertThrows(IllegalArgumentException.class, () -> surveys.submit(link.getToken(), sub));
        assertThrows(NoSuchElementException.class, () -> surveys.form("nope", "EN"));
    }

    @Test
    void expiredOrStoppedLinksTakeNothing() {
        SurveyLinkData.Link a = surveys.create(user, 11L, null);
        links.get(a.getToken()).setExpiresAt(LocalDateTime.now().minusMinutes(1));
        SurveyLinkData.Submission sub = new SurveyLinkData.Submission();
        sub.getItems().add(surveyItem("LIVING", null, "Chair", 4, null));
        assertThrows(IllegalArgumentException.class, () -> surveys.submit(a.getToken(), sub));
        SurveyLinkData.Link b = surveys.create(user, 11L, null);
        assertEquals("REVOKED", surveys.revoke(user, b.getToken()).getState());
        assertThrows(IllegalArgumentException.class, () -> surveys.submit(b.getToken(), sub));
        SurveyLinkData.CreateRequest tooLong = new SurveyLinkData.CreateRequest();
        tooLong.setValidDays(60);
        assertThrows(IllegalArgumentException.class, () -> surveys.create(user, 11L, tooLong));
        verify(inventory, never()).saveAll(any());
    }

    // ── Helpers ─────────────────────────────────────────────────────

    private VehicleConditionData carReport() {
        VehicleConditionData d = new VehicleConditionData();
        d.setShiftingId(11L);
        d.setVehicleType("CAR");
        d.setMakeModel("Maruti Suzuki Baleno");
        d.setRegistrationNo("mh12ab1234");
        d.setColour("Pearl white");
        d.setOdometerKm(45210);
        d.setFuelLevel("HALF");
        d.setKeysCount(2);
        d.setPlace("Baner, Pune");
        d.getChecks().add(check("HEADLIGHTS", "OK", null));
        d.getChecks().add(check("MIRRORS", "DAMAGED", "Left mirror cracked"));
        d.getChecks().add(check("SPARE_TYRE", "MISSING", null));
        d.getMarks().add(mark("0.3", "0.2", "SCRATCH", "Scratch on rear bumper"));
        d.getMarks().add(mark("0.82", "0.7", "DENT", null));
        d.setRemarks("Customer removed the music system before handover.");
        return d;
    }

    private static VehicleConditionData.Check check(String item, String result, String note) {
        VehicleConditionData.Check c = new VehicleConditionData.Check();
        c.setItem(item);
        c.setResult(result);
        c.setNote(note);
        return c;
    }

    private static VehicleConditionData.Mark mark(String x, String y, String type, String note) {
        VehicleConditionData.Mark m = new VehicleConditionData.Mark();
        m.setX(new BigDecimal(x));
        m.setY(new BigDecimal(y));
        m.setDamageType(type);
        m.setNote(note);
        return m;
    }

    private static SurveyLinkData.Item surveyItem(String room, String type, String name, int qty, String value) {
        SurveyLinkData.Item i = new SurveyLinkData.Item();
        i.setRoom(room);
        i.setItemType(type);
        i.setItemName(name);
        i.setQuantity(qty);
        i.setDeclaredValue(value == null ? null : new BigDecimal(value));
        return i;
    }

    private ShiftInventoryItem item(String room, String name, int qty, Double value, String condition) {
        ShiftInventoryItem i = new ShiftInventoryItem();
        i.setRoomName(room);
        i.setItemName(name);
        i.setQuantity(qty);
        i.setDeclaredValue(value);
        i.setConditionStatus(condition);
        return i;
    }

    private GoodsDeclaration captureDeclaration() {
        GoodsDeclarationRepository repo = (GoodsDeclarationRepository) field(declarations, "repository");
        org.mockito.ArgumentCaptor<GoodsDeclaration> c = org.mockito.ArgumentCaptor.forClass(GoodsDeclaration.class);
        verify(repo, atLeastOnce()).save(c.capture());
        return c.getValue();
    }

    private VehicleCondition captureVehicle(int count) {
        VehicleConditionRepository repo = (VehicleConditionRepository) field(vehicles, "repository");
        org.mockito.ArgumentCaptor<VehicleCondition> c = org.mockito.ArgumentCaptor.forClass(VehicleCondition.class);
        verify(repo, times(count)).save(c.capture());
        return c.getValue();
    }

    private static Object field(Object o, String name) {
        try {
            java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void money(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    private static MockMultipartFile png(String name) {
        return new MockMultipartFile(name, name + ".png", "image/png", new byte[]{1, 2, 3});
    }

    /** A hand-drawn looking signature for the sample PDFs. */
    private static String signaturePng() throws Exception {
        BufferedImage img = new BufferedImage(300, 90, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(20, 40, 120));
        g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        int px = 15, py = 60;
        for (int x = 15; x < 280; x += 6) {
            int y = (int) (50 + 25 * Math.sin(x / 13.0) * Math.cos(x / 41.0));
            g.drawLine(px, py, x, y);
            px = x;
            py = y;
        }
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }
}
