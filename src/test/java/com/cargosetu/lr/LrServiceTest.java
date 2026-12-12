package com.cargosetu.lr;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.dto.S3UploadResult;
import com.cargosetu.lr.dto.*;
import com.cargosetu.lr.entity.Challan;
import com.cargosetu.lr.entity.LorryReceipt;
import com.cargosetu.lr.entity.LrParty;
import com.cargosetu.lr.repository.ChallanRepository;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.lr.service.ChallanService;
import com.cargosetu.lr.service.LrService;
import com.cargosetu.model.Company;
import com.cargosetu.model.Vehicle;
import com.cargosetu.quotation.entity.Quotation;
import com.cargosetu.quotation.entity.QuotationLine;
import com.cargosetu.quotation.repository.QuotationRepository;
import com.cargosetu.repo.*;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.service.S3StorageService;
import com.cargosetu.service.TestOptionLists;
import com.cargosetu.shifting.entity.ShiftInventoryItem;
import com.cargosetu.shifting.repository.ShiftInventoryItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LrServiceTest {

    private final Map<Long, LorryReceipt> lrs = new LinkedHashMap<>();
    private final Map<Long, Challan> challans = new LinkedHashMap<>();
    private final LoggedInUser user = new LoggedInUser();
    private LrService service;
    private ChallanService challanService;
    private Quotation quotation;
    private int lrNumbers = 1;

    @BeforeEach
    void setUp() throws Exception {
        OptionListService options = TestOptionLists.service();

        LorryReceiptRepository repo = mock(LorryReceiptRepository.class);
        when(repo.save(any())).thenAnswer(inv -> {
            LorryReceipt lr = inv.getArgument(0);
            if (lr.getLrId() == null) lr.setLrId((long) lrs.size() + 1);
            lrs.put(lr.getLrId(), lr);
            return lr;
        });
        when(repo.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(lrs.get(inv.getArgument(0, Long.class))));
        when(repo.findByUuidAndIsDeleteFalse(anyString())).thenAnswer(inv -> lrs.values().stream()
                .filter(l -> l.getUuid().equals(inv.getArgument(0)) && !Boolean.TRUE.equals(l.getIsDelete())).findFirst());
        when(repo.findByLrIdIn(any())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return lrs.values().stream().filter(l -> ids.contains(l.getLrId())).toList();
        });

        ChallanRepository challanRepo = mock(ChallanRepository.class);
        when(challanRepo.save(any())).thenAnswer(inv -> {
            Challan c = inv.getArgument(0);
            if (c.getChallanId() == null) c.setChallanId((long) challans.size() + 1);
            challans.put(c.getChallanId(), c);
            return c;
        });
        when(challanRepo.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(challans.get(inv.getArgument(0, Long.class))));
        when(challanRepo.findByUuidAndIsDeleteFalse(anyString())).thenAnswer(inv -> challans.values().stream()
                .filter(c -> c.getUuid().equals(inv.getArgument(0)) && !Boolean.TRUE.equals(c.getIsDelete())).findFirst());

        Company company = new Company();
        company.setCompanyId(5);
        company.setBusinessType("BOTH");
        company.setCompanyName("Setu Movers");
        company.setCity("Pune");
        company.setStateCode("27");
        CompanyRepository companies = mock(CompanyRepository.class);
        when(companies.findById(5)).thenReturn(Optional.of(company));

        Customer customer = new Customer();
        customer.setCustomerId(9L);
        customer.setCompanyId(5);
        customer.setDisplayName("Ravi Kumar");
        customer.setMobileCountryCode("+91");
        customer.setMobileNo("9876543210");
        customer.setBillingAddress("12 MG Road");
        customer.setBillingCity("Pune");
        customer.setStateCode("27");
        CustomerRepository customers = mock(CustomerRepository.class);
        when(customers.findById(9L)).thenReturn(Optional.of(customer));

        Shifting shifting = new Shifting();
        shifting.setShiftingId(3L);
        shifting.setCompanyId(5);
        shifting.setCustomer(customer);
        shifting.setShiftFromCity("Pune");
        shifting.setFromStateCode("27");
        shifting.setFromAddress("Flat 4, Baner");
        shifting.setShiftToCity("Delhi");
        shifting.setToStateCode("07");
        shifting.setToAddress("Sector 9, Dwarka");
        ShiftingRepository shiftings = mock(ShiftingRepository.class);
        when(shiftings.findById(3L)).thenReturn(Optional.of(shifting));

        ShiftInventoryItem sofa = new ShiftInventoryItem();
        sofa.setQuantity(1);
        sofa.setDeclaredValue(20000d);
        ShiftInventoryItem cartons = new ShiftInventoryItem();
        cartons.setQuantity(20);
        cartons.setDeclaredValue(500d);
        ShiftInventoryItemRepository inventory = mock(ShiftInventoryItemRepository.class);
        when(inventory.findByShifting_ShiftingIdOrderByIdAsc(3L)).thenReturn(List.of(sofa, cartons));

        quotation = new Quotation();
        quotation.setQuotationId(40L);
        quotation.setUuid("q-1");
        quotation.setCompanyId(5);
        quotation.setCustomerId(9L);
        quotation.setShiftingId(3L);
        quotation.setQuoteType("MOVE");
        quotation.setStatus("ACCEPTED");
        quotation.setQuotationNo("QTN/26-27/0012");
        quotation.setFromCity("Pune");
        quotation.setFromStateCode("27");
        quotation.setFromAddress("Flat 4, Baner");
        quotation.setToCity("Delhi");
        quotation.setToStateCode("07");
        quotation.setToAddress("Sector 9, Dwarka");
        QuotationLine transport = new QuotationLine();
        transport.setChargeCode("TRANSPORT");
        transport.setDescription("Transportation");
        transport.setRateBasis("LUMP_SUM");
        transport.setQuantity(BigDecimal.ONE);
        transport.setRate(new BigDecimal("12000"));
        transport.setTaxableValue(new BigDecimal("12000"));
        QuotationLine packing = new QuotationLine();
        packing.setChargeCode("PACKING");
        packing.setDescription("Packing");
        packing.setRateBasis("LUMP_SUM");
        packing.setQuantity(BigDecimal.ONE);
        packing.setRate(new BigDecimal("3000"));
        packing.setTaxableValue(new BigDecimal("3000"));
        quotation.replaceLines(new ArrayList<>(List.of(transport, packing)));
        QuotationRepository quotations = mock(QuotationRepository.class);
        when(quotations.findByUuidAndIsDeleteFalse("q-1")).thenReturn(Optional.of(quotation));
        when(quotations.findById(40L)).thenReturn(Optional.of(quotation));

        Vehicle truck = new Vehicle();
        truck.setId(7L);
        truck.setCompanyId(5);
        truck.setRegistrationNumber("MH12AB1234");
        VehicleRepository vehicles = mock(VehicleRepository.class);
        when(vehicles.findById(7L)).thenReturn(Optional.of(truck));

        DocumentNumberService numbers = mock(DocumentNumberService.class);
        when(numbers.nextNumber(eq(5), eq("LR"))).thenAnswer(inv -> "LR/26-27/000" + (lrNumbers++));
        when(numbers.nextNumber(eq(5), eq("CHALLAN"))).thenReturn("CH/26-27/0001");

        S3StorageService storage = mock(S3StorageService.class);
        when(storage.uploadFile(any(), eq("TRIP_DOCUMENTS"), anyString()))
                .thenAnswer(inv -> new S3UploadResult("pod/" + inv.getArgument(0, org.springframework.web.multipart.MultipartFile.class).getName(), null, 1));

        service = new LrService(repo, challanRepo, companies, customers, shiftings, inventory, quotations, vehicles,
                mock(DriverRepository.class), mock(TripRepository.class), options, numbers, storage);
        challanService = new ChallanService(challanRepo, repo, service, companies, vehicles,
                mock(DriverRepository.class), options, numbers);
        user.setCompanyId(5);
        user.setStaffId(1L);
    }

    private LrData freightLr() {
        LrData d = new LrData();
        LrParty consignor = new LrParty();
        consignor.setName("Acme Steels");
        consignor.setGstin("27abcde1234f1z5");
        LrParty consignee = new LrParty();
        consignee.setName("Delhi Traders");
        consignee.setCity("Delhi");
        d.setConsignor(consignor);
        d.setConsignee(consignee);
        d.setFromCity("Pune");
        d.setToCity("Delhi");
        LrPackageData p = new LrPackageData();
        p.setPackageCount(10);
        p.setDescription("Steel pipes");
        p.setActualWeight(new BigDecimal("950"));
        LrPackageData p2 = new LrPackageData();
        p2.setPackageCount(5);
        p2.setPackingType("CARTON");
        p2.setActualWeight(new BigDecimal("100"));
        p2.setChargedWeight(new BigDecimal("150"));
        d.setPackages(List.of(p, p2));
        LrChargeData freight = new LrChargeData();
        freight.setChargeCode("FREIGHT");
        freight.setRateBasis("PER_TRIP");
        freight.setQuantity(new BigDecimal("2"));
        freight.setRate(new BigDecimal("15000"));
        LrChargeData hamali = new LrChargeData();
        hamali.setChargeCode("HAMALI");
        hamali.setRate(new BigDecimal("500"));
        d.setCharges(List.of(freight, hamali));
        return d;
    }

    @Test
    void createWorksOutTotalsAndDefaults() {
        LrData saved = service.create(user, freightLr());
        assertEquals("DRAFT", saved.getStatus());
        assertEquals("Draft", saved.getDisplayNo());
        assertEquals(15, saved.getTotalPackages());
        assertEquals(new BigDecimal("1050.00"), saved.getTotalActualWeight());
        assertEquals(new BigDecimal("1100.00"), saved.getTotalChargedWeight(), "charged weight defaults to actual");
        assertEquals(new BigDecimal("30500.00"), saved.getFreightTotal());
        assertEquals("27ABCDE1234F1Z5", saved.getConsignor().getGstin());
        assertEquals("27", saved.getConsignor().getStateCode(), "state from GSTIN");
        assertEquals("TBB", saved.getPaymentTerm());
        assertEquals("TRANSPORTER", saved.getGstPayer());
        assertEquals("HAMALI", saved.getCharges().get(1).getDescription(), "description defaults to the charge label");
        assertEquals("Owner's risk.", saved.getTerms());
    }

    @Test
    void rejectsBadInput() {
        LrData d = freightLr();
        d.getConsignor().setGstin("12345");
        assertThrows(IllegalArgumentException.class, () -> service.create(user, d));

        LrData e = freightLr();
        e.setEwayBillNo("1234");
        assertThrows(IllegalArgumentException.class, () -> service.create(user, e));

        LrData f = freightLr();
        f.setAdvanceReceived(new BigDecimal("99999"));
        assertThrows(IllegalArgumentException.class, () -> service.create(user, f));

        LrData g = freightLr();
        g.setPaymentTerm("CASH_ON_MOON");
        assertThrows(IllegalArgumentException.class, () -> service.create(user, g));
    }

    @Test
    void bookAllocatesNumberOnceAndNeedsParties() {
        LrData empty = new LrData();
        LrData draft = service.create(user, empty);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> service.book(user, draft.getUuid()));
        assertTrue(e.getMessage().contains("consignor"));

        LrData lr = service.create(user, freightLr());
        LrData booked = service.book(user, lr.getUuid());
        assertEquals("BOOKED", booked.getStatus());
        assertEquals("LR/26-27/0001", booked.getLrNo());
        assertEquals("LR/26-27/0001", service.book(user, lr.getUuid()).getLrNo(), "booking again keeps the number");

        // A booked LR can still be edited and keeps its number.
        LrData edit = freightLr();
        edit.setVehicleNo("mh 12 xy 9999");
        LrData edited = service.update(user, lr.getUuid(), edit);
        assertEquals("LR/26-27/0001", edited.getLrNo());
        assertEquals("MH 12 XY 9999", edited.getVehicleNo());
    }

    @Test
    void prefillFromAcceptedMoveQuotation() {
        LrData d = service.prefill(user, "q-1", null);
        assertEquals(40L, d.getQuotationId());
        assertEquals(3L, d.getShiftingId());
        assertEquals("Ravi Kumar", d.getConsignor().getName());
        assertEquals("Flat 4, Baner", d.getConsignor().getAddress());
        assertEquals("Sector 9, Dwarka", d.getConsignee().getAddress());
        assertEquals("Delhi", d.getToCity());
        assertEquals(2, d.getCharges().size());
        assertEquals("FREIGHT", d.getCharges().get(0).getChargeCode(), "transport becomes freight");
        assertEquals(new BigDecimal("15000.00"), d.getFreightTotal());
        assertEquals(21, d.getTotalPackages(), "package count from the inventory");
        assertEquals("HOUSEHOLD", d.getPackages().get(0).getPackingType());
        assertEquals(new BigDecimal("30000.00"), d.getDeclaredValue());

        quotation.setStatus("SENT");
        assertThrows(IllegalArgumentException.class, () -> service.prefill(user, "q-1", null));
    }

    @Test
    void cancelAndDeleteRules() {
        LrData draft = service.create(user, freightLr());
        assertThrows(IllegalArgumentException.class, () -> service.cancel(user, draft.getUuid(), null, null));
        service.delete(user, draft.getUuid());
        assertThrows(NoSuchElementException.class, () -> service.get(user, draft.getUuid()));

        LrData lr = service.book(user, service.create(user, freightLr()).getUuid());
        LrData cancelled = service.cancel(user, lr.getUuid(), null, "Wrong truck");
        assertEquals("CANCELLED", cancelled.getStatus());
        assertEquals("OTHER", cancelled.getCancelReason());
        assertThrows(IllegalArgumentException.class, () -> service.update(user, lr.getUuid(), freightLr()));
    }

    @Test
    void podMarksDelivered() {
        LrData lr = service.book(user, service.create(user, freightLr()).getUuid());
        PodData pod = new PodData();
        assertThrows(IllegalArgumentException.class, () -> service.recordPod(user, lr.getUuid(), pod, null, null));
        pod.setReceivedBy("Sunil");
        pod.setCondition("DAMAGED");
        assertThrows(IllegalArgumentException.class, () -> service.recordPod(user, lr.getUuid(), pod, null, null),
                "damage needs remarks");
        pod.setRemarks("One carton wet");
        MockMultipartFile sign = new MockMultipartFile("signature", "sign.png", "image/png", new byte[]{1, 2});
        LrData done = service.recordPod(user, lr.getUuid(), pod, null, sign);
        assertEquals("DELIVERED", done.getStatus());
        assertTrue(done.getHasPodSignature());
        assertFalse(done.getHasPodPhoto());
        assertNotNull(done.getDeliveredAt());

        MockMultipartFile pdf = new MockMultipartFile("photo", "x.pdf", "application/pdf", new byte[]{1});
        assertThrows(IllegalArgumentException.class, () -> service.recordPod(user, lr.getUuid(), pod, pdf, null));
    }

    @Test
    void challanDispatchAndArrival() {
        LrData draft = service.create(user, freightLr());
        LrData a = service.book(user, service.create(user, freightLr()).getUuid());
        LrData b = service.book(user, service.create(user, freightLr()).getUuid());

        ChallanData c = new ChallanData();
        c.setVehicleSource("HIRED");
        c.setVehicleNo("rj14 gb 4321");
        c.setOwnerName("Mohan Transport");
        c.setHireAmount(new BigDecimal("40000"));
        c.setAdvanceAmount(new BigDecimal("10000"));
        c.setLrUuids(List.of(draft.getUuid()));
        assertThrows(IllegalArgumentException.class, () -> challanService.create(user, c), "drafts can't go on a challan");

        c.setLrUuids(List.of(a.getUuid(), b.getUuid()));
        ChallanData saved = challanService.create(user, c);
        assertEquals(new BigDecimal("30000"), saved.getBalanceAmount());
        assertEquals(2, saved.getLrs().size());
        assertEquals(30, saved.getTotalPackages());
        assertEquals("Pune", saved.getFromCity());
        assertThrows(IllegalArgumentException.class, () -> service.dispatch(user, a.getUuid()),
                "an LR on a challan is dispatched with the challan");

        ChallanData other = new ChallanData();
        other.setVehicleNo("MH01");
        other.setLrUuids(List.of(a.getUuid()));
        assertThrows(IllegalArgumentException.class, () -> challanService.create(user, other), "LR already on a challan");

        ChallanData dispatched = challanService.dispatch(user, saved.getUuid());
        assertEquals("DISPATCHED", dispatched.getStatus());
        assertEquals("CH/26-27/0001", dispatched.getChallanNo());
        LrData onRoad = service.get(user, a.getUuid());
        assertEquals("IN_TRANSIT", onRoad.getStatus());
        assertEquals("RJ14 GB 4321", onRoad.getVehicleNo());
        assertEquals("CH/26-27/0001", onRoad.getChallanNo());
        assertThrows(IllegalArgumentException.class, () -> service.update(user, a.getUuid(), freightLr()));

        PodData pod = new PodData();
        pod.setReceivedBy("Sunil");
        service.recordPod(user, a.getUuid(), pod, null, null);
        assertEquals("DISPATCHED", challanService.get(user, saved.getUuid()).getStatus());
        service.recordPod(user, b.getUuid(), pod, null, null);
        assertEquals("ARRIVED", challanService.get(user, saved.getUuid()).getStatus(), "arrives when every LR is delivered");
    }

    @Test
    void deletingDraftChallanReleasesLrs() {
        LrData a = service.book(user, service.create(user, freightLr()).getUuid());
        ChallanData c = new ChallanData();
        c.setVehicleId(7L);
        c.setLrUuids(List.of(a.getUuid()));
        ChallanData saved = challanService.create(user, c);
        assertEquals("MH12AB1234", saved.getVehicleNo());
        assertNull(saved.getHireAmount(), "own vehicles have no hire");
        challanService.delete(user, saved.getUuid());
        assertNull(service.get(user, a.getUuid()).getChallanId());
        assertEquals("IN_TRANSIT", service.dispatch(user, a.getUuid()).getStatus());
    }

    @Test
    void pdfVariablesPrintDefaultCopies() {
        LrData lr = service.book(user, service.create(user, freightLr()).getUuid());
        LorryReceipt e = service.entity(user, lr.getUuid());
        Map<String, Object> vars = service.templateVariables(e, List.of());
        assertEquals(2, ((List<?>) vars.get("copies")).size());
        assertEquals(1, ((List<?>) service.templateVariables(e, List.of("DRIVER")).get("copies")).size());
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) vars.get("lr");
        assertEquals("TBB", m.get("paymentTermLabel"));
        assertEquals(new BigDecimal("30500.00"), m.get("freightTotal"));
    }
}
