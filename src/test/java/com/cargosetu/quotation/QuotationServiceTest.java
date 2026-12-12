package com.cargosetu.quotation;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Charges;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.model.Company;
import com.cargosetu.quotation.dto.QuotationData;
import com.cargosetu.quotation.dto.QuotationLineData;
import com.cargosetu.quotation.entity.CompanyChargeHead;
import com.cargosetu.quotation.entity.Quotation;
import com.cargosetu.quotation.repository.CompanyChargeHeadRepository;
import com.cargosetu.quotation.repository.QuotationRepository;
import com.cargosetu.quotation.service.*;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.ShiftingRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.service.TestOptionLists;
import com.cargosetu.shifting.repository.ShiftInventoryItemRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class QuotationServiceTest {

    private final Map<Long, Quotation> store = new LinkedHashMap<>();
    private final List<CompanyChargeHead> heads = new ArrayList<>();
    private QuotationService service;
    private CompanyChargeHeadRepository headRepo;
    private Shifting shifting;
    private final LoggedInUser user = new LoggedInUser();
    private int numbers = 11;

    @BeforeEach
    void setUp() {
        OptionListService options = TestOptionLists.service();
        QuotationRepository repo = mock(QuotationRepository.class);
        when(repo.save(any())).thenAnswer(inv -> {
            Quotation q = inv.getArgument(0);
            if (q.getQuotationId() == null) q.setQuotationId((long) store.size() + 1);
            store.put(q.getQuotationId(), q);
            return q;
        });
        when(repo.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(0, Long.class))));
        when(repo.findByUuidAndIsDeleteFalse(anyString())).thenAnswer(inv -> store.values().stream()
                .filter(q -> q.getUuid().equals(inv.getArgument(0)) && !Boolean.TRUE.equals(q.getIsDelete())).findFirst());
        when(repo.findByRootQuotationIdAndIsDeleteFalseOrderByRevisionNoAsc(anyLong())).thenAnswer(inv -> store.values().stream()
                .filter(q -> inv.getArgument(0, Long.class).equals(q.getRootQuotationId())).toList());
        when(repo.findByShiftingIdAndIsDeleteFalseOrderByCreatedAtDesc(anyLong())).thenAnswer(inv -> store.values().stream()
                .filter(q -> inv.getArgument(0, Long.class).equals(q.getShiftingId())).toList());
        when(repo.maxRevision(anyLong())).thenAnswer(inv -> store.values().stream()
                .filter(q -> inv.getArgument(0, Long.class).equals(q.getRootQuotationId()))
                .mapToInt(Quotation::getRevisionNo).max().orElse(0));

        Company company = new Company();
        company.setCompanyId(5);
        company.setBusinessType("PACKERS_MOVERS");
        company.setGstRegType("REGULAR");
        company.setStateCode("27");
        company.setGstNumber("27ABCDE1234F1Z5");
        CompanyRepository companies = mock(CompanyRepository.class);
        when(companies.findById(5)).thenReturn(Optional.of(company));

        Customer customer = new Customer();
        customer.setCustomerId(9L);
        customer.setCompanyId(5);
        customer.setDisplayName("Ravi Kumar");
        customer.setMobileCountryCode("+91");
        customer.setMobileNo("9876543210");
        CustomerRepository customers = mock(CustomerRepository.class);
        when(customers.findById(9L)).thenReturn(Optional.of(customer));

        shifting = new Shifting();
        shifting.setShiftingId(3L);
        shifting.setCompanyId(5);
        shifting.setCustomer(customer);
        shifting.setShiftFromCity("Pune");
        shifting.setFromStateCode("27");
        shifting.setShiftToCity("Delhi");
        shifting.setToStateCode("07");
        Charges charges = new Charges();
        charges.setTransportCharge(12000d);
        charges.setPackingCharge(3000d);
        charges.setCarTransportCharge(4000d);
        shifting.setCharge(charges);
        ShiftingRepository shiftings = mock(ShiftingRepository.class);
        when(shiftings.findById(3L)).thenReturn(Optional.of(shifting));

        headRepo = mock(CompanyChargeHeadRepository.class);
        when(headRepo.findByCompanyIdOrderBySortOrderAsc(5)).thenAnswer(inv -> new ArrayList<>(heads));
        when(headRepo.save(any())).thenAnswer(inv -> {
            CompanyChargeHead h = inv.getArgument(0);
            if (!heads.contains(h)) heads.add(h);
            return h;
        });

        ShiftInventoryItemRepository inventory = mock(ShiftInventoryItemRepository.class);
        when(inventory.findByShifting_ShiftingIdOrderByIdAsc(anyLong())).thenReturn(List.of());

        DocumentNumberService numbersService = mock(DocumentNumberService.class);
        when(numbersService.nextNumber(eq(5), eq("QUOTATION"))).thenAnswer(inv -> "ACV-0" + (numbers++));

        service = new QuotationService(repo, companies, customers, shiftings, inventory, options,
                new QuotationTaxService(options), new ChargeHeadService(options, headRepo),
                new TruckSuggestionService(options), numbersService);
        user.setCompanyId(5);
        user.setStaffId(1L);
    }

    private QuotationData draft() {
        QuotationData d = service.prefill(user, 3L, null, null);
        return service.create(user, d);
    }

    @Test
    void listingChargeHeadsNeverWrites() {
        // Listing used to insert missing heads, and parallel requests deadlocked on the unique key.
        List<ChargeHeadService.ChargeHeadView> views = service.chargeHeads(user);
        assertFalse(views.isEmpty());
        service.prefill(user, 3L, null, null);
        verify(headRepo, never()).save(any());
        verify(headRepo, never()).insertIgnore(any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void updatingChargeHeadsSeedsMissingRowsWithInsertIgnore() {
        int options = service.chargeHeads(user).size();
        when(headRepo.findByCompanyIdAndChargeCode(eq(5), anyString())).thenAnswer(inv -> Optional.of(new CompanyChargeHead()));
        service.updateChargeHeads(user, List.of());
        verify(headRepo, times(options)).insertIgnore(eq(5), anyString(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void prefillUsesOldChargesAndRequiredHeads() {
        QuotationData d = service.prefill(user, 3L, null, null);
        assertEquals("MOVE", d.getQuoteType());
        assertEquals("Pune", d.getFromCity());
        Map<String, QuotationLineData> byCode = new HashMap<>();
        d.getLines().forEach(l -> byCode.put(l.getChargeCode(), l));
        assertEquals(0, new BigDecimal("12000").compareTo(byCode.get("TRANSPORT").getRate()));
        assertEquals(0, new BigDecimal("3000").compareTo(byCode.get("PACKING").getRate()));
        // optional head shows only because the old charges had it
        assertEquals(0, new BigDecimal("4000").compareTo(byCode.get("CAR_TRANSPORT").getRate()));
        assertFalse(byCode.containsKey("FREIGHT"));
        assertEquals("27", d.getPlaceOfSupply());
        assertEquals("INTRA", d.getTaxMode());
        assertNotNull(d.getValidTill());
    }

    @Test
    void numberIsGivenOnCreateAndSentQuotationIsLocked() {
        QuotationData d = draft();
        assertEquals("ACV-011", d.getQuotationNo());
        assertEquals("ACV-011", d.getDisplayNo()); // the draft PDF shows the real number
        QuotationData sent = service.send(user, d.getUuid());
        assertEquals("SENT", sent.getStatus());
        assertEquals("ACV-011", sent.getQuotationNo());
        assertEquals("ACV-011", service.send(user, d.getUuid()).getQuotationNo()); // sharing again
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> service.update(user, d.getUuid(), sent));
        assertTrue(e.getMessage().contains("sent"));
    }

    @Test
    void reviseKeepsTheNumberWithSuffixAndSupersedesOnSend() {
        QuotationData d = draft();
        service.send(user, d.getUuid());
        QuotationData r1 = service.revise(user, d.getUuid());
        assertEquals("ACV-011-R1", r1.getQuotationNo());
        assertEquals("DRAFT", r1.getStatus());
        assertThrows(IllegalArgumentException.class, () -> service.revise(user, d.getUuid()));
        service.send(user, r1.getUuid());
        assertEquals("SUPERSEDED", service.get(user, d.getUuid()).getStatus());
        QuotationData r2 = service.revise(user, r1.getUuid());
        assertEquals("ACV-011-R2", r2.getQuotationNo());
        assertEquals(3, service.get(user, r2.getUuid()).getRevisions().size());
    }

    @Test
    void acceptConfirmsTheShiftingAndBlocksASecondAcceptance() {
        QuotationData d = draft();
        d.setAdvanceAmount(new BigDecimal("5000"));
        service.update(user, d.getUuid(), d);
        service.send(user, d.getUuid());
        QuotationData other = draft();
        service.send(user, other.getUuid());

        QuotationData accepted = service.accept(user, d.getUuid());
        assertEquals("ACCEPTED", accepted.getStatus());
        assertEquals("CONFIRMED", shifting.getShiftStatus());
        assertEquals(5000d, shifting.getTokenMoney());
        assertEquals("SUPERSEDED", service.get(user, other.getUuid()).getStatus());
        assertThrows(IllegalArgumentException.class, () -> service.accept(user, other.getUuid()));
    }

    @Test
    void rejectNeedsAKnownReason() {
        QuotationData d = draft();
        service.send(user, d.getUuid());
        assertThrows(IllegalArgumentException.class, () -> service.reject(user, d.getUuid(), "NOPE", null));
        QuotationData r = service.reject(user, d.getUuid(), "PRICE_HIGH", "Too costly");
        assertEquals("REJECTED", r.getStatus());
        assertEquals("PRICE_HIGH", r.getRejectReason());
    }

    @Test
    void validationErrorsAreClear() {
        QuotationData d = service.prefill(user, 3L, null, null);
        d.getLines().get(0).setGstRate(new BigDecimal("12"));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> service.create(user, d));
        assertTrue(e.getMessage().contains("12%"));

        QuotationData freight = service.prefill(user, 3L, null, null);
        freight.setQuoteType("FREIGHT");
        assertThrows(IllegalArgumentException.class, () -> service.create(user, freight)); // P&M company has no freight module

        QuotationData big = service.prefill(user, 3L, null, null);
        big.setAdvanceAmount(new BigDecimal("999999"));
        assertThrows(IllegalArgumentException.class, () -> service.create(user, big));
    }

    @Test
    void otherCompanyCannotSeeTheQuotation() {
        QuotationData d = draft();
        LoggedInUser stranger = new LoggedInUser();
        stranger.setCompanyId(6);
        assertThrows(NoSuchElementException.class, () -> service.get(stranger, d.getUuid()));
    }

    @Test
    void templateVariablesKeepOldChargeNames() {
        QuotationData d = draft();
        Map<String, Object> vars = service.templateVariables(service.entity(user, d.getUuid()));
        @SuppressWarnings("unchecked")
        Map<String, Object> charges = (Map<String, Object>) vars.get("charges");
        assertEquals(12000d, charges.get("transportCharge"));
        assertNotNull(vars.get("lines"));
    }
}
