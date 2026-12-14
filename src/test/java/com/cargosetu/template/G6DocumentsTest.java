package com.cargosetu.template;

import com.cargosetu.agreement.*;
import com.cargosetu.claims.*;
import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.fleetdocs.*;
import com.cargosetu.i18n.I18nService;
import com.cargosetu.i18n.PhraseBook;
import com.cargosetu.links.DocType;
import com.cargosetu.links.DocumentLinkService;
import com.cargosetu.lr.dto.PodData;
import com.cargosetu.lr.entity.DeliveryReceipt;
import com.cargosetu.lr.entity.DeliveryReceiptItem;
import com.cargosetu.lr.entity.LorryReceipt;
import com.cargosetu.lr.repository.DeliveryReceiptRepository;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.lr.service.LrService;
import com.cargosetu.model.Company;
import com.cargosetu.model.Driver;
import com.cargosetu.model.Vehicle;
import com.cargosetu.movedocs.GoodsDeclaration;
import com.cargosetu.movedocs.GoodsDeclarationRepository;
import com.cargosetu.movedocs.MoveDocSupport;
import com.cargosetu.quotation.entity.Quotation;
import com.cargosetu.quotation.entity.QuotationLine;
import com.cargosetu.quotation.repository.QuotationRepository;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.repo.VehicleRepository;
import com.cargosetu.runsheet.*;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.service.S3StorageService;
import com.cargosetu.service.TestOptionLists;
import com.cargosetu.shifting.entity.ShiftInventoryItem;
import com.cargosetu.shifting.repository.ShiftInventoryItemRepository;
import com.cargosetu.voucher.Voucher;
import com.cargosetu.voucher.VoucherData;
import com.cargosetu.voucher.VoucherRepository;
import com.cargosetu.voucher.VoucherService;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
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

/** Phase G6: run sheet, fleet expiry sheet, damage claim, transit insurance, service agreement, bill-for-claim pack. */
@SuppressWarnings("unchecked")
public class G6DocumentsTest {

    private static final List<String> STYLES = List.of("s-classic", "s-modern", "s-minimal");

    private final OptionListService options = TestOptionLists.service();
    private final LoggedInUser user = new LoggedInUser();
    private final Shifting shifting = new Shifting();
    private final Map<Long, LorryReceipt> lrById = new HashMap<>();
    private LorryReceiptRepository lrs;
    private DocumentLinkService links;
    private DocumentNumberService numbers;
    private MoveDocSupport moves;
    private int counter = 0;
    private String signature;

    @BeforeEach
    void setUp() throws Exception {
        user.setCompanyId(5);
        user.setStaffId(1L);
        Customer c = new Customer();
        c.setCustomerId(31L);
        c.setFirstName("Anita");
        c.setLastName("Deshmukh");
        c.setMobileNo("9876500011");
        c.setEmail("anita@example.com");
        shifting.setShiftingId(11L);
        shifting.setCompanyId(5);
        shifting.setCustomer(c);
        shifting.setShiftFromCity("Pune");
        shifting.setShiftToCity("Bengaluru");
        shifting.setFromAddress("Flat 402, Sai Heights, Baner");
        shifting.setToAddress("12, 5th Cross, Indiranagar");
        shifting.setShiftingStartDate(LocalDate.of(2026, 12, 20));
        shifting.setAcceptedQuotationId(77L);

        lrById.put(101L, lr(101L, "SM-LR-0101", "TO_PAY", "45000", "5000", "Kiran Traders", "Shop 4, MG Road", "Hubli"));
        lrById.put(102L, lr(102L, "SM-LR-0102", "PAID", "18000", "18000", "Ravi Steel", "Plot 9, MIDC", "Belagavi"));
        lrs = mock(LorryReceiptRepository.class);
        when(lrs.findByUuidAndIsDeleteFalse(anyString())).thenAnswer(a -> lrById.values().stream()
                .filter(l -> l.getUuid().equals(a.getArgument(0))).findFirst());
        when(lrs.findById(anyLong())).thenAnswer(a -> Optional.ofNullable(lrById.get((Long) a.getArgument(0))));
        when(lrs.findByLrIdIn(any())).thenAnswer(a -> ((Collection<Long>) a.getArgument(0)).stream().map(lrById::get).filter(Objects::nonNull).toList());
        links = mock(DocumentLinkService.class);
        numbers = mock(DocumentNumberService.class);
        when(numbers.nextNumber(eq(5), anyString())).thenAnswer(a -> "SM-" + a.getArgument(1) + "-" + String.format("%04d", ++counter));
        moves = mock(MoveDocSupport.class);
        when(moves.shifting(5, 11L)).thenReturn(shifting);
        when(moves.shifting(eq(5), argThat(id -> id != null && id != 11L))).thenThrow(new NoSuchElementException("Move not found"));
        when(moves.upload(any(), anyString(), anyString())).thenAnswer(a -> a.getArgument(1) + "sign.png");
        signature = signaturePng();
        when(moves.base64(anyString())).thenReturn(signature);
    }

    // ── Delivery run sheet ──────────────────────────────────────────

    private RunSheetService runSheets(RunSheetRepository repo, LrService lrService) {
        VehicleRepository vehicles = mock(VehicleRepository.class);
        Vehicle v = new Vehicle();
        v.setId(3L);
        v.setCompanyId(5);
        v.setRegistrationNumber("KA25AB1234");
        when(vehicles.findById(3L)).thenReturn(Optional.of(v));
        DriverRepository drivers = mock(DriverRepository.class);
        Driver d = new Driver();
        d.setId(4L);
        d.setCompanyId(5);
        d.setName("Mahesh");
        d.setPhoneNumber("9900011122");
        when(drivers.findById(4L)).thenReturn(Optional.of(d));
        ObjectProvider<LrService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(lrService);
        return new RunSheetService(repo, lrs, vehicles, drivers, options, numbers, links, provider);
    }

    private RunSheetRepository runSheetRepo() {
        RunSheetRepository repo = mock(RunSheetRepository.class);
        long[] stopIds = {500};
        when(repo.save(any())).thenAnswer(a -> {
            RunSheet r = a.getArgument(0);
            if (r.getRunSheetId() == null) r.setRunSheetId(900L);
            for (RunSheetStop s : r.getStops()) if (s.getStopId() == null) s.setStopId(++stopIds[0]);
            when(repo.findByUuid(r.getUuid())).thenReturn(Optional.of(r));
            return r;
        });
        when(repo.openLrIds(5)).thenReturn(List.of());
        return repo;
    }

    @Test
    void runSheetTakesBookedLrsAndWorksOutCashToCollect() {
        RunSheetRepository repo = runSheetRepo();
        RunSheetService svc = runSheets(repo, mock(LrService.class));
        RunSheetData in = new RunSheetData();
        in.setLrUuids(List.of("uuid-101", "uuid-102"));
        in.setVehicleId(3L);
        in.setDriverId(4L);
        in.setArea("Hubli city");
        in.setStartKm(10450);
        RunSheetData out = svc.create(user, in);
        assertEquals("SM-RUN_SHEET-0001", out.getRunSheetNo());
        assertEquals("KA25AB1234", out.getVehicleNo());
        assertEquals("Mahesh", out.getDriverName());
        assertEquals(2, out.getStops().size());
        money("40000", out.getStops().get(0).getToCollect());
        money("0", out.getStops().get(1).getToCollect());
        money("40000", out.getTotalToCollect());
        assertEquals(2, out.getPending());
        verify(links).link(5, DocType.LR, 101L, DocType.RUN_SHEET, 900L);

        when(repo.openLrIds(5)).thenReturn(List.of(101L));
        RunSheetData again = new RunSheetData();
        again.setLrUuids(List.of("uuid-101"));
        assertThrows(IllegalArgumentException.class, () -> svc.create(user, again), "already on an open sheet");
        lrById.get(102L).setStatus("DELIVERED");
        RunSheetData delivered = new RunSheetData();
        delivered.setLrUuids(List.of("uuid-102"));
        assertThrows(IllegalArgumentException.class, () -> svc.create(user, delivered));
    }

    @Test
    void closingARunSheetNeedsEveryStopAndRecordsDelivery() {
        RunSheetRepository repo = runSheetRepo();
        LrService lrService = mock(LrService.class);
        RunSheetService svc = runSheets(repo, lrService);
        RunSheetData in = new RunSheetData();
        in.setLrUuids(List.of("uuid-101", "uuid-102"));
        in.setStartKm(10450);
        RunSheetData sheet = svc.create(user, in);
        Long first = sheet.getStops().get(0).getStopId();
        Long second = sheet.getStops().get(1).getStopId();

        RunSheetData.StopReport ok = new RunSheetData.StopReport();
        ok.setStopId(first);
        ok.setResult("DELIVERED");
        ok.setCollected(new BigDecimal("40000"));
        ok.setReceivedBy("Kiran");
        svc.report(user, sheet.getUuid(), List.of(ok));
        assertThrows(IllegalArgumentException.class, () -> svc.close(user, sheet.getUuid(), null), "a stop is pending");

        RunSheetData.StopReport refused = new RunSheetData.StopReport();
        refused.setStopId(second);
        refused.setResult("REFUSED");
        assertThrows(IllegalArgumentException.class, () -> svc.report(user, sheet.getUuid(), List.of(refused)), "refused needs a note");
        refused.setNote("Shop closed, owner refused");
        RunSheetData mid = svc.report(user, sheet.getUuid(), List.of(refused));
        money("40000", mid.getTotalCollected());

        RunSheetData.CloseRequest close = new RunSheetData.CloseRequest();
        close.setEndKm(10400);
        assertThrows(IllegalArgumentException.class, () -> svc.close(user, sheet.getUuid(), close), "end km below start");
        close.setEndKm(null);
        RunSheetData closed = svc.close(user, sheet.getUuid(), close);
        assertEquals("CLOSED", closed.getStatus());
        assertEquals(1, closed.getDelivered());
        ArgumentCaptor<PodData> pod = ArgumentCaptor.forClass(PodData.class);
        verify(lrService, times(1)).recordPod(eq(user), eq("uuid-101"), pod.capture(), isNull(), isNull());
        assertEquals("Kiran", pod.getValue().getReceivedBy());
        assertEquals("OK", pod.getValue().getCondition());
    }

    @Test
    void runSheetPrintsInEveryStyle() throws Exception {
        RunSheetRepository repo = runSheetRepo();
        RunSheetService svc = runSheets(repo, mock(LrService.class));
        RunSheetData in = new RunSheetData();
        in.setLrUuids(List.of("uuid-101", "uuid-102"));
        in.setVehicleId(3L);
        in.setDriverId(4L);
        in.setArea("Hubli city, Vidyanagar");
        in.setStartKm(10450);
        RunSheetData sheet = svc.create(user, in);
        RunSheet r = repo.findByUuid(sheet.getUuid()).orElseThrow();
        Map<String, Object> vars = svc.templateVariables(r);
        for (String style : STYLES) {
            String html = BuiltInTemplatesRenderTest.render("run-sheet", style, new HashMap<>(vars), false);
            assertTrue(html.contains("DELIVERY RUN SHEET"));
            assertTrue(html.contains("Kiran Traders"));
            assertTrue(html.contains("40,000.00"));
        }
        G3TemplateDetailsTest.writeSamples("run-sheet", "run-sheet", vars);
    }

    // ── Fleet documents ─────────────────────────────────────────────

    @Test
    void expirySheetListsExpiredMissingAndDueSoonFirst() throws Exception {
        LocalDate today = LocalDate.now();
        VehicleRepository vehicles = mock(VehicleRepository.class);
        Vehicle v = new Vehicle();
        v.setId(3L);
        v.setCompanyId(5);
        v.setRegistrationNumber("KA25AB1234");
        v.setInsuranceExpiryDate(today.plusDays(10));
        v.setPollutionExpiryDate(today.plusDays(200));
        when(vehicles.findByCompanyIdOrderByIdDesc(5)).thenReturn(List.of(v));
        when(vehicles.findById(3L)).thenReturn(Optional.of(v));
        DriverRepository drivers = mock(DriverRepository.class);
        Driver d = new Driver();
        d.setId(4L);
        d.setName("Mahesh");
        d.setLicenseNumber("KA2520150001234");
        d.setLicenseExpiryDate(today.plusDays(20));
        when(drivers.findByCompanyIdOrderByIdDesc(5)).thenReturn(List.of(d));
        FleetDocumentRepository repo = mock(FleetDocumentRepository.class);
        FleetDocument rc = new FleetDocument();
        rc.setUuid("rc-1");
        rc.setCompanyId(5);
        rc.setVehicleId(3L);
        rc.setDocType("RC");
        rc.setDocNo("RC-778");
        rc.setValidTill(today.minusDays(3));
        when(repo.findByCompanyIdAndDeletedFalseOrderByValidTillAsc(5)).thenReturn(List.of(rc));
        when(repo.save(any())).thenAnswer(a -> a.getArgument(0));
        FleetDocumentService svc = new FleetDocumentService(repo, vehicles, drivers, options, mock(S3StorageService.class));

        FleetDocumentData.Sheet sheet = svc.expirySheet(user, null, null);
        List<String> order = sheet.getRows().stream().map(r -> r.getDocType() + ":" + r.getState()).toList();
        assertEquals("RC:EXPIRED", order.get(0));
        assertTrue(order.contains("PERMIT:MISSING"));
        assertTrue(order.contains("INSURANCE:DUE_SOON"), "insurance date from the vehicle form");
        assertTrue(order.contains("PUC:VALID"));
        assertTrue(order.contains("DRIVING_LICENCE:DUE_SOON"));
        assertFalse(order.stream().anyMatch(o -> o.startsWith("NATIONAL_PERMIT")), "optional and not added: not listed");
        assertEquals(1, sheet.getExpired());
        assertEquals(1, sheet.getMissing());
        assertEquals(-3L, sheet.getRows().get(0).getDaysLeft());

        FleetDocumentData.Sheet due = svc.expirySheet(user, 15, null);
        assertTrue(due.getRows().stream().noneMatch(r -> "PUC".equals(r.getDocType())));
        assertTrue(due.getRows().stream().noneMatch(r -> "DRIVING_LICENCE".equals(r.getDocType())), "20 days left is outside 15");

        FleetDocumentData bad = new FleetDocumentData();
        bad.setVehicleId(3L);
        bad.setDocType("PERMIT");
        assertThrows(IllegalArgumentException.class, () -> svc.create(user, bad, null), "valid till needed");
        bad.setDocType("DRIVING_LICENCE");
        bad.setValidTill(today.plusYears(1));
        assertThrows(IllegalArgumentException.class, () -> svc.create(user, bad, null), "licence comes from the driver form");
        bad.setDocType("PERMIT");
        FleetDocumentData saved = svc.create(user, bad, new MockMultipartFile("file", "p.txt", "text/plain", new byte[]{1}) {
            @Override
            public boolean isEmpty() {
                return true;
            }
        });
        assertEquals("VALID", saved.getState());

        Map<String, Object> vars = svc.templateVariables(sheet);
        for (String style : STYLES) {
            String html = BuiltInTemplatesRenderTest.render("fleet-expiry", style, new HashMap<>(vars), false);
            assertTrue(html.contains("FLEET DOCUMENT EXPIRY"));
            assertTrue(html.contains("KA25AB1234"));
            assertTrue(html.contains("Mahesh"));
        }
        G3TemplateDetailsTest.writeSamples("fleet-expiry", "fleet-expiry", vars);
    }

    // ── Transit insurance ───────────────────────────────────────────

    private TransitInsuranceService insurance(TransitInsuranceRepository repo) {
        GoodsDeclarationRepository decls = mock(GoodsDeclarationRepository.class);
        GoodsDeclaration g = new GoodsDeclaration();
        g.setStatus(GoodsDeclaration.ACTIVE);
        g.setTotalValue(new BigDecimal("640000"));
        when(decls.findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(5, 11L)).thenReturn(List.of(g));
        ShiftInventoryItemRepository inventory = mock(ShiftInventoryItemRepository.class);
        ShiftInventoryItem i = new ShiftInventoryItem();
        i.setQuantity(42);
        i.setDeclaredValue(1000.0);
        when(inventory.findByShifting_ShiftingIdOrderByIdAsc(11L)).thenReturn(List.of(i));
        return new TransitInsuranceService(repo, decls, mock(QuotationRepository.class), inventory, moves, options, numbers, links);
    }

    private TransitInsuranceRepository insuranceRepo() {
        TransitInsuranceRepository repo = mock(TransitInsuranceRepository.class);
        when(repo.save(any())).thenAnswer(a -> {
            TransitInsurance t = a.getArgument(0);
            if (t.getInsuranceId() == null) t.setInsuranceId(300L);
            when(repo.findByUuid(t.getUuid())).thenReturn(Optional.of(t));
            return t;
        });
        return repo;
    }

    @Test
    void transitInsuranceTakesTheDeclaredValueAndWorksOutThePremium() throws Exception {
        TransitInsuranceRepository repo = insuranceRepo();
        TransitInsuranceService svc = insurance(repo);
        TransitInsuranceData d = svc.draft(user, 11L);
        assertEquals("GOODS_DECLARATION", d.getValueSource());
        money("640000", d.getDeclaredValue());
        assertEquals("ALL_RISK", d.getCoverType());
        money("19200", d.getPremium());
        money("3456", d.getGstAmount());
        money("22656", d.getTotalPremium());
        assertEquals(42, d.getPackages());

        assertThrows(IllegalArgumentException.class, () -> svc.create(user, 11L, d), "insurer needed");
        d.setInsurerName("New India Assurance");
        d.setPolicyNo("NIA/MAR/2026/55120");
        d.setVehicleNo("mh 12 ab 9988");
        TransitInsuranceData saved = svc.create(user, 11L, d);
        assertEquals("SM-TRANSIT_INSURANCE-0001", saved.getCertificateNo());
        assertEquals("MH12AB9988", saved.getVehicleNo());
        verify(links).link(5, DocType.QUOTATION, 77L, DocType.TRANSIT_INSURANCE, 300L);

        TransitInsuranceData small = svc.draft(user, 11L);
        small.setCoverType("TOTAL_LOSS");
        small.setPremiumRate(null);
        small.setDeclaredValue(new BigDecimal("10000"));
        small.setGstRate(null);
        small.setInsurerName("X");
        small.setPolicyNo("Y");
        TransitInsuranceData minimum = svc.create(user, 11L, small);
        money("200", minimum.getPremium());

        Map<String, Object> vars = svc.templateVariables(repo.findByUuid(saved.getUuid()).orElseThrow());
        for (String style : STYLES) {
            String html = BuiltInTemplatesRenderTest.render("transit-insurance", style, new HashMap<>(vars), false);
            assertTrue(html.contains("TRANSIT INSURANCE CERTIFICATE"));
            assertTrue(html.contains("6,40,000.00"));
            assertTrue(html.contains("New India Assurance"));
        }
        G3TemplateDetailsTest.writeSamples("transit-insurance", "transit-insurance", vars);
    }

    // ── Damage claim ────────────────────────────────────────────────

    @Test
    void damageClaimFromAnLrIsSettledWithAVoucherAndPrintsALetter() throws Exception {
        LorryReceipt lr = lrById.get(101L);
        lr.setDeliveredAt(LocalDateTime.of(2026, 12, 12, 16, 30));
        DeliveryReceiptRepository receipts = mock(DeliveryReceiptRepository.class);
        DeliveryReceipt dr = new DeliveryReceipt();
        dr.setStatus(DeliveryReceipt.ACTIVE);
        DeliveryReceiptItem broken = new DeliveryReceiptItem();
        broken.setDescription("Glass top dining table");
        broken.setDamageType("DAMAGED");
        broken.setQuantity(1);
        broken.setRemark("Top cracked");
        dr.getItems().add(broken);
        when(receipts.findByCompanyIdAndLrIdOrderByCreatedAtDesc(5, 101L)).thenReturn(List.of(dr));
        DamageClaimRepository repo = mock(DamageClaimRepository.class);
        when(repo.save(any())).thenAnswer(a -> {
            DamageClaim c = a.getArgument(0);
            if (c.getClaimId() == null) c.setClaimId(400L);
            when(repo.findByUuid(c.getUuid())).thenReturn(Optional.of(c));
            return c;
        });
        VoucherService voucherService = mock(VoucherService.class);
        when(voucherService.create(any(), any())).thenAnswer(a -> {
            VoucherData v = new VoucherData();
            v.setUuid("v-1");
            return v;
        });
        ObjectProvider<VoucherService> vp = mock(ObjectProvider.class);
        when(vp.getObject()).thenReturn(voucherService);
        VoucherRepository vouchers = mock(VoucherRepository.class);
        Voucher saved = new Voucher();
        saved.setVoucherId(600L);
        saved.setUuid("v-1");
        saved.setVoucherNo("SM-V-0007");
        when(vouchers.findByUuid("v-1")).thenReturn(Optional.of(saved));
        when(vouchers.findById(600L)).thenReturn(Optional.of(saved));
        DamageClaimService svc = new DamageClaimService(repo, lrs, receipts, mock(TransitInsuranceRepository.class), vouchers, vp, moves,
                options, numbers, links);

        DamageClaimData d = svc.draft(user, "uuid-101", null);
        assertEquals("Kiran Traders", d.getClaimantName());
        assertEquals(1, d.getItems().size());
        assertEquals("Top cracked", d.getItems().get(0).getNote());
        assertEquals(LocalDate.of(2026, 12, 12), d.getIncidentDate());
        d.getItems().get(0).setClaimedAmount(new BigDecimal("12000"));
        DamageClaimData.Item missing = new DamageClaimData.Item();
        missing.setDescription("Carton 7 (kitchen)");
        missing.setDamageType("SHORT");
        missing.setClaimedAmount(new BigDecimal("3000"));
        d.getItems().add(missing);
        d.setDescription("Table top cracked and one carton missing at delivery.");
        DamageClaimData c = svc.create(user, d);
        assertEquals("FILED", c.getStatus());
        money("15000", c.getClaimedTotal());
        verify(links).link(5, DocType.LR, 101L, DocType.DAMAGE_CLAIM, 400L);

        DamageClaimData.Settlement s = new DamageClaimData.Settlement();
        s.setApprovedAmounts(List.of(new BigDecimal("9000")));
        s.setPaymentMode("CASH");
        s.setNote("Table repaired at our cost; carton paid in full.");
        DamageClaimData settled = svc.settle(user, c.getUuid(), s);
        assertEquals("SETTLED", settled.getStatus());
        money("12000", settled.getApprovedTotal());
        money("12000", settled.getSettledAmount());
        assertEquals("SM-V-0007", settled.getVoucherNo());
        ArgumentCaptor<VoucherData> v = ArgumentCaptor.forClass(VoucherData.class);
        verify(voucherService).create(eq(user), v.capture());
        assertEquals("CLAIM_SETTLEMENT", v.getValue().getVoucherType());
        assertEquals("uuid-101", v.getValue().getLrUuid());
        assertThrows(IllegalArgumentException.class, () -> svc.settle(user, c.getUuid(), s), "settled once");

        DamageClaim claim = repo.findByUuid(c.getUuid()).orElseThrow();
        Map<String, Object> vars = svc.templateVariables(claim);
        for (String style : STYLES) {
            String form = BuiltInTemplatesRenderTest.render("damage-claim", style, new HashMap<>(vars), false);
            assertTrue(form.contains("DAMAGE CLAIM"));
            assertTrue(form.contains("Glass top dining table"));
            String letter = BuiltInTemplatesRenderTest.render("claim-settlement", style, new HashMap<>(vars), false);
            assertTrue(letter.contains("full and final settlement"));
            assertTrue(letter.contains("12,000.00"));
            assertTrue(letter.contains("SM-V-0007"));
        }
        G3TemplateDetailsTest.writeSamples("damage-claim", "damage-claim", vars);
        G3TemplateDetailsTest.writeSamples("claim-settlement", "claim-settlement", vars);

        DamageClaimData other = svc.draft(user, null, 11L);
        assertEquals("Anita Deshmukh", other.getClaimantName());
        assertThrows(IllegalArgumentException.class, () -> svc.create(user, other), "needs items");
        DamageClaimData.Item it = new DamageClaimData.Item();
        it.setDescription("Mirror");
        it.setDamageType("OTHER");
        other.getItems().add(it);
        assertThrows(IllegalArgumentException.class, () -> svc.create(user, other), "OTHER needs a note");
        it.setNote("Frame bent");
        DamageClaimData made = svc.create(user, other);
        assertThrows(IllegalArgumentException.class, () -> svc.reject(user, made.getUuid(), " "));
        DamageClaimData rejected = svc.reject(user, made.getUuid(), "Item was packed by the customer.");
        Map<String, Object> rv = svc.templateVariables(repo.findByUuid(rejected.getUuid()).orElseThrow());
        String letter = BuiltInTemplatesRenderTest.render("claim-settlement", "s-modern", new HashMap<>(rv), false);
        assertTrue(letter.contains("we cannot accept it"));
        assertFalse(letter.contains("full and final settlement"));
    }

    // ── Service agreement ───────────────────────────────────────────

    private ServiceAgreementRepository agreementRepo() {
        ServiceAgreementRepository repo = mock(ServiceAgreementRepository.class);
        when(repo.save(any())).thenAnswer(a -> {
            ServiceAgreement x = a.getArgument(0);
            if (x.getAgreementId() == null) x.setAgreementId(700L);
            when(repo.findByUuid(x.getUuid())).thenReturn(Optional.of(x));
            if (x.getSignToken() != null) when(repo.findBySignToken(x.getSignToken())).thenReturn(Optional.of(x));
            return x;
        });
        return repo;
    }

    private ServiceAgreementService agreements(ServiceAgreementRepository repo) {
        QuotationRepository quotations = mock(QuotationRepository.class);
        Quotation q = new Quotation();
        q.setQuotationId(77L);
        q.setUuid("q-77");
        q.setCompanyId(5);
        q.setShiftingId(11L);
        q.setQuotationNo("SM-012");
        q.setGrandTotal(new BigDecimal("58500"));
        q.setAdvanceAmount(new BigDecimal("10000"));
        q.setMoveDate(LocalDate.of(2026, 12, 20));
        QuotationLine l1 = new QuotationLine();
        l1.setDescription("Packing with bubble wrap and cartons");
        l1.setAmount(new BigDecimal("12000"));
        QuotationLine l2 = new QuotationLine();
        l2.setDescription("Transport Pune to Bengaluru, 19 ft closed truck");
        l2.setAmount(new BigDecimal("38000"));
        q.replaceLines(List.of(l1, l2));
        when(quotations.findByUuidAndIsDeleteFalse("q-77")).thenReturn(Optional.of(q));
        when(quotations.findById(77L)).thenReturn(Optional.of(q));
        CustomerRepository customers = mock(CustomerRepository.class);
        when(customers.preferredLanguageOf(anyLong())).thenReturn(Optional.of("HI"));
        CompanyRepository companies = mock(CompanyRepository.class);
        Company co = new Company();
        co.setCompanyName("Shree Movers");
        co.setContactNo1(9822012345L);
        when(companies.findById(5)).thenReturn(Optional.of(co));
        I18nService i18n = mock(I18nService.class);
        PhraseBook book = new PhraseBook();
        book.put("Payment", "भुगतान");
        when(i18n.documentPhrases(any())).thenReturn(book);
        return new ServiceAgreementService(repo, quotations, customers, companies, moves, options, numbers, links, i18n);
    }

    @Test
    void agreementIsSignedOnTheLinkWithAFingerprint() throws Exception {
        ServiceAgreementRepository repo = agreementRepo();
        ServiceAgreementService svc = agreements(repo);
        ServiceAgreementData d = svc.draft(user, "q-77", null);
        assertEquals("Anita Deshmukh", d.getCustomerName());
        assertEquals(2, d.getScope().size());
        assertEquals(2, d.getClauses().size());
        money("58500", d.getTotalAmount());
        d.setPaymentTerms("Advance Rs 10,000 at booking, balance before unloading.");
        ServiceAgreementData made = svc.create(user, d);
        assertEquals("PENDING", made.getStatus());
        assertNull(made.getSignUrl());
        assertEquals("HI", made.getCustomerLanguage());
        verify(links).link(5, DocType.QUOTATION, 77L, DocType.SERVICE_AGREEMENT, 700L);

        assertThrows(IllegalArgumentException.class, () -> svc.sendLink(user, made.getUuid(), 45));
        ServiceAgreementData linked = svc.sendLink(user, made.getUuid(), 7);
        assertTrue(linked.getSignUrl().contains("/public/agreement/"));
        String token = linked.getSignUrl().substring(linked.getSignUrl().lastIndexOf('/') + 1);

        ServiceAgreementData.PublicView view = svc.publicView(token, "HI");
        assertEquals("OPEN", view.getState());
        assertEquals("Shree Movers", view.getCompanyName());
        assertEquals("भुगतान", view.getClauses().get(0).getTitle(), "unchanged clauses show in the page language");

        ServiceAgreementData.PublicSign sign = new ServiceAgreementData.PublicSign();
        sign.setName("Anita Deshmukh");
        sign.setSignature("data:image/png;base64," + signature);
        assertThrows(IllegalArgumentException.class, () -> svc.publicSign(token, sign, "1.2.3.4", "test"), "must agree");
        sign.setAgree(true);
        sign.setSignature("data:image/png;base64,AAAA");
        assertThrows(IllegalArgumentException.class, () -> svc.publicSign(token, sign, "1.2.3.4", "test"), "not a PNG");
        sign.setSignature("data:image/png;base64," + signature);
        svc.publicSign(token, sign, "1.2.3.4", "Mozilla/5.0");
        ServiceAgreement a = repo.findByUuid(made.getUuid()).orElseThrow();
        assertEquals("SIGNED", a.getStatus());
        assertEquals("LINK", a.getSignMethod());
        assertEquals("1.2.3.4", a.getSignerIp());
        assertNull(a.getSignToken(), "link stops working once signed");
        assertEquals(64, a.getContentHash().length());
        String before = a.getContentHash();
        a.setTotalAmount(new BigDecimal("1"));
        assertNotEquals(before, ServiceAgreementServiceHash.of(a), "changing the price changes the fingerprint");

        a.setTotalAmount(new BigDecimal("58500"));
        Map<String, Object> vars = svc.templateVariables(a);
        for (String style : STYLES) {
            String html = BuiltInTemplatesRenderTest.render("service-agreement", style, new HashMap<>(vars), false);
            assertTrue(html.contains("SERVICE AGREEMENT"));
            assertTrue(html.contains("Signed electronically"));
            assertTrue(html.contains(before));
            assertTrue(html.contains("58,500.00"));
        }
        G3TemplateDetailsTest.writeSamples("service-agreement", "service-agreement", vars);
    }

    @Test
    void agreementCanBeSignedInPersonAndExpiredLinksRefuse() {
        ServiceAgreementRepository repo = agreementRepo();
        ServiceAgreementService svc = agreements(repo);
        ServiceAgreementData made = svc.create(user, svc.draft(user, null, 11L));
        ServiceAgreementData linked = svc.sendLink(user, made.getUuid(), 1);
        String token = linked.getSignUrl().substring(linked.getSignUrl().lastIndexOf('/') + 1);
        repo.findByUuid(made.getUuid()).orElseThrow().setTokenExpiresAt(LocalDateTime.now().minusMinutes(1));
        assertEquals("EXPIRED", svc.publicView(token, "EN").getState());
        ServiceAgreementData.PublicSign sign = new ServiceAgreementData.PublicSign();
        sign.setName("A");
        sign.setAgree(true);
        sign.setSignature(signature);
        assertThrows(IllegalArgumentException.class, () -> svc.publicSign(token, sign, null, null));

        assertThrows(IllegalArgumentException.class, () -> svc.signInPerson(user, made.getUuid(), null, null));
        ServiceAgreementData signed = svc.signInPerson(user, made.getUuid(), null,
                new MockMultipartFile("signature", "s.png", "image/png", Base64.getDecoder().decode(signature)));
        assertTrue(signed.isSigned());
        assertEquals("IN_PERSON", signed.getSignMethod());
        assertEquals("Anita Deshmukh", signed.getSignerName());
        assertThrows(IllegalArgumentException.class, () -> svc.sendLink(user, made.getUuid(), 3), "already signed");
    }

    // ── Bill-for-claim pack ─────────────────────────────────────────

    @Test
    void claimPackCoverListsPagesAndPdfsMerge() throws Exception {
        Map<String, Object> pack = new HashMap<>();
        pack.put("customerName", "Anita Deshmukh");
        pack.put("fromCity", "Pune");
        pack.put("toCity", "Bengaluru");
        pack.put("moveDate", "20 Dec 2026");
        pack.put("date", "28 Dec 2026");
        pack.put("billed", new BigDecimal("58500"));
        pack.put("paid", new BigDecimal("58500"));
        pack.put("balance", BigDecimal.ZERO);
        pack.put("totalPages", 9);
        List<Map<String, Object>> parts = new ArrayList<>();
        Object[][] rows = {{"Service agreement", "SM-SA-0001", "14 Dec 2026", "58500", 2}, {"Quotation", "SM-012", "10 Dec 2026", "58500", 4},
                {"Packing list", null, null, null, 5}, {"LR / Bilty", "SM-LR-0101", "20 Dec 2026", null, 6},
                {"Invoice", "SM/26-27/0042", "26 Dec 2026", "58500", 7}, {"Money receipt", "SM-R-0019", "26 Dec 2026", "48500", 9}};
        int n = 0;
        for (Object[] r : rows) {
            Map<String, Object> x = new HashMap<>();
            x.put("serial", ++n);
            x.put("type", r[0]);
            x.put("number", r[1]);
            x.put("date", r[2]);
            x.put("amount", r[3] == null ? null : new BigDecimal((String) r[3]));
            x.put("page", r[4]);
            parts.add(x);
        }
        pack.put("parts", parts);
        Map<String, Object> vars = Map.of("pack", pack);
        for (String style : STYLES) {
            String html = BuiltInTemplatesRenderTest.render("claim-pack-cover", style, new HashMap<>(vars), false);
            assertTrue(html.contains("BILL FOR CLAIM"));
            assertTrue(html.contains("SM/26-27/0042"));
        }
        G3TemplateDetailsTest.writeSamples("claim-pack-cover", "claim-pack-cover", vars);

        var pdf = new com.cargosetu.utils.utillity.PdfGenerator();
        String cover = BuiltInTemplatesRenderTest.render("claim-pack-cover", "s-modern", new HashMap<>(vars), false);
        byte[] one = pdf.generateDocumentPdf(cover, com.cargosetu.utils.utillity.PdfGenerator.FOOTER_EN);
        byte[] merged = ClaimPackServiceAccess.merge(List.of(one, one, one));
        try (PDDocument d = PDDocument.load(merged)) {
            assertEquals(3 * ClaimPackServiceAccess.pages(one), d.getNumberOfPages());
        }
    }

    // ── Helpers ─────────────────────────────────────────────────────

    private static LorryReceipt lr(Long id, String no, String term, String freight, String advance, String consignee, String address, String city) {
        LorryReceipt l = new LorryReceipt();
        l.setLrId(id);
        l.setUuid("uuid-" + id);
        l.setCompanyId(5);
        l.setLrNo(no);
        l.setLrDate(LocalDate.of(2026, 12, 10));
        l.setStatus("IN_TRANSIT");
        l.setPaymentTerm(term);
        l.setFreightTotal(new BigDecimal(freight));
        l.setAdvanceReceived(new BigDecimal(advance));
        l.setFromCity("Pune");
        l.setToCity(city);
        l.setVehicleNo("KA25AB1234");
        l.setTotalPackages(id == 101L ? 24 : 6);
        l.getConsignee().setName(consignee);
        l.getConsignee().setAddress(address);
        l.getConsignee().setCity(city);
        l.getConsignee().setPhone("98450" + id + "00");
        return l;
    }

    private static void money(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " but was " + actual);
    }

    private static String signaturePng() throws Exception {
        BufferedImage img = new BufferedImage(240, 80, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(11, 31, 58));
        g.setStroke(new BasicStroke(3));
        g.drawPolyline(new int[]{10, 40, 70, 95, 130, 160, 200, 230}, new int[]{60, 20, 55, 25, 60, 30, 50, 35}, 8);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }
}
