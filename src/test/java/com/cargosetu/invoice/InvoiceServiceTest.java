package com.cargosetu.invoice;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.invoice.dto.InvoiceData;
import com.cargosetu.invoice.dto.InvoiceLineData;
import com.cargosetu.invoice.dto.PaymentData;
import com.cargosetu.invoice.entity.Invoice;
import com.cargosetu.invoice.entity.Payment;
import com.cargosetu.invoice.repository.InvoiceRepository;
import com.cargosetu.invoice.repository.PaymentRepository;
import com.cargosetu.invoice.service.InvoiceService;
import com.cargosetu.invoice.service.InvoicePaymentService;
import com.cargosetu.lr.entity.LorryReceipt;
import com.cargosetu.lr.entity.LrCharge;
import com.cargosetu.lr.entity.LrParty;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.model.Company;
import com.cargosetu.quotation.entity.Quotation;
import com.cargosetu.quotation.entity.QuotationLine;
import com.cargosetu.quotation.repository.CompanyChargeHeadRepository;
import com.cargosetu.quotation.repository.QuotationRepository;
import com.cargosetu.quotation.service.ChargeHeadService;
import com.cargosetu.quotation.service.QuotationTaxService;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.ShiftingRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.service.TestOptionLists;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import com.cargosetu.template.BuiltInTemplatesRenderTest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InvoiceServiceTest {

    private final Map<Long, Invoice> invoices = new LinkedHashMap<>();
    private final Map<Long, Payment> payments = new LinkedHashMap<>();
    private final Map<Long, LorryReceipt> lrs = new LinkedHashMap<>();
    private final LoggedInUser user = new LoggedInUser();
    private InvoiceService service;
    private InvoicePaymentService paymentService;
    private Company company;
    private Customer business;
    private Customer person;
    private int invoiceNumbers = 1;
    private int receiptNumbers = 1;

    @BeforeEach
    void setUp() {
        OptionListService options = TestOptionLists.service();

        InvoiceRepository repo = mock(InvoiceRepository.class);
        when(repo.save(any())).thenAnswer(inv -> {
            Invoice i = inv.getArgument(0);
            if (i.getInvoiceId() == null) i.setInvoiceId((long) invoices.size() + 1);
            invoices.put(i.getInvoiceId(), i);
            return i;
        });
        when(repo.findByUuidAndIsDeleteFalse(anyString())).thenAnswer(inv -> invoices.values().stream()
                .filter(i -> i.getUuid().equals(inv.getArgument(0)) && !Boolean.TRUE.equals(i.getIsDelete())).findFirst());
        when(repo.findActiveByLrIds(any())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return invoices.values().stream().filter(i -> !"CANCELLED".equals(i.getStatus()) && !i.isProformaInvoice()
                    && i.getLrIds().stream().anyMatch(ids::contains)).toList();
        });
        when(repo.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(invoices.get(inv.getArgument(0, Long.class))));
        when(repo.findOpenForCustomer(anyInt(), anyLong())).thenAnswer(inv -> invoices.values().stream()
                .filter(i -> i.getCustomerId() != null && i.getCustomerId().equals(inv.getArgument(1))
                        && ("ISSUED".equals(i.getStatus()) || "PARTLY_PAID".equals(i.getStatus())))
                .sorted(Comparator.comparing(Invoice::getInvoiceDate).thenComparing(Invoice::getInvoiceId)).toList());
        when(repo.findByInvoiceIdIn(any())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return invoices.values().stream().filter(i -> ids.contains(i.getInvoiceId())).toList();
        });
        when(repo.findAll(any(Specification.class))).thenReturn(List.of());
        doAnswer(inv -> invoices.remove(inv.getArgument(0, Invoice.class).getInvoiceId())).when(repo).delete(any(Invoice.class));

        PaymentRepository payRepo = mock(PaymentRepository.class);
        when(payRepo.save(any())).thenAnswer(inv -> savePayment(inv.getArgument(0)));
        when(payRepo.saveAndFlush(any())).thenAnswer(inv -> savePayment(inv.getArgument(0)));
        when(payRepo.findByUuid(anyString())).thenAnswer(inv -> payments.values().stream()
                .filter(p -> p.getUuid().equals(inv.getArgument(0))).findFirst());
        when(payRepo.findByInvoiceId(anyLong())).thenAnswer(inv -> payments.values().stream()
                .filter(p -> p.getAllocations().stream().anyMatch(a -> a.getInvoiceId().equals(inv.getArgument(0)))).toList());
        when(payRepo.findReceivedForCustomer(anyInt(), anyLong())).thenAnswer(inv -> payments.values().stream()
                .filter(p -> "RECEIVED".equals(p.getStatus()) && inv.getArgument(1).equals(p.getCustomerId())).toList());

        LorryReceiptRepository lrRepo = mock(LorryReceiptRepository.class);
        when(lrRepo.findByUuidAndIsDeleteFalse(anyString())).thenAnswer(inv -> lrs.values().stream()
                .filter(l -> l.getUuid().equals(inv.getArgument(0))).findFirst());
        when(lrRepo.findByLrIdIn(any())).thenAnswer(inv -> {
            Collection<Long> ids = inv.getArgument(0);
            return new ArrayList<>(lrs.values().stream().filter(l -> ids.contains(l.getLrId())).toList());
        });
        when(lrRepo.findById(anyLong())).thenAnswer(inv -> Optional.ofNullable(lrs.get(inv.getArgument(0, Long.class))));

        company = new Company();
        company.setCompanyId(5);
        company.setBusinessType("BOTH");
        company.setCompanyName("Setu Movers");
        company.setCity("Pune");
        company.setStateCode("27");
        company.setAddress("Plot 14, Hadapsar");
        company.setGstRegType("REGULAR");
        company.setGstNumber("27ABCDE1234F1Z5");
        company.setGtaTaxMode("RCM");
        company.setUpiId("setu@hdfc");
        CompanyRepository companies = mock(CompanyRepository.class);
        when(companies.findById(5)).thenReturn(Optional.of(company));

        business = new Customer();
        business.setCustomerId(9L);
        business.setCompanyId(5);
        business.setDisplayName("Acme Steels");
        business.setLegalName("Acme Steels Pvt Ltd");
        business.setGstin("27AACCA1234F1Z5");
        business.setStateCode("27");
        business.setCreditDays(30);
        person = new Customer();
        person.setCustomerId(10L);
        person.setCompanyId(5);
        person.setDisplayName("Ravi Kumar");
        person.setBillingAddress("12 MG Road");
        person.setBillingCity("Pune");
        person.setStateCode("27");
        CustomerRepository customers = mock(CustomerRepository.class);
        when(customers.findById(9L)).thenReturn(Optional.of(business));
        when(customers.findById(10L)).thenReturn(Optional.of(person));

        Quotation q = new Quotation();
        q.setQuotationId(40L);
        q.setUuid("q-1");
        q.setCompanyId(5);
        q.setCustomerId(10L);
        q.setQuoteType("MOVE");
        q.setStatus("ACCEPTED");
        q.setQuotationNo("SM-001");
        q.setFromCity("Pune");
        q.setFromStateCode("27");
        q.setToCity("Delhi");
        q.setToStateCode("07");
        q.replaceLines(new ArrayList<>(List.of(qline("TRANSPORT", "Transportation", "10000", "18"),
                qline("PACKING", "Packing", "5000", "18"))));
        QuotationRepository quotations = mock(QuotationRepository.class);
        when(quotations.findByUuidAndIsDeleteFalse("q-1")).thenReturn(Optional.of(q));
        when(quotations.findById(40L)).thenReturn(Optional.of(q));

        CompanyChargeHeadRepository heads = mock(CompanyChargeHeadRepository.class);
        when(heads.findByCompanyIdOrderBySortOrderAsc(anyInt())).thenReturn(List.of());

        DocumentNumberService numbers = mock(DocumentNumberService.class);
        when(numbers.nextNumber(eq(5), eq("INVOICE"))).thenAnswer(inv -> "SM/26-27/000" + (invoiceNumbers++));
        when(numbers.nextNumber(eq(5), eq("RECEIPT"))).thenAnswer(inv -> "SM-R-000" + (receiptNumbers++));
        when(numbers.nextNumber(eq(5), eq("PROFORMA"))).thenReturn("SM-PI-0001");

        QuotationTaxService tax = new QuotationTaxService(options);
        service = new InvoiceService(repo, payRepo, companies, customers, mock(ShiftingRepository.class), quotations,
                lrRepo, options, numbers, tax, new ChargeHeadService(options, heads));
        paymentService = new InvoicePaymentService(payRepo, repo, service, options, numbers);
        user.setCompanyId(5);
        user.setStaffId(1L);
    }

    private Payment savePayment(Payment p) {
        if (p.getPaymentId() == null) p.setPaymentId((long) payments.size() + 1);
        payments.put(p.getPaymentId(), p);
        return p;
    }

    private static QuotationLine qline(String code, String desc, String rate, String gst) {
        QuotationLine l = new QuotationLine();
        l.setChargeCode(code);
        l.setDescription(desc);
        l.setRateBasis("LUMP_SUM");
        l.setQuantity(BigDecimal.ONE);
        l.setRate(new BigDecimal(rate));
        l.setGstRate(new BigDecimal(gst));
        return l;
    }

    private LorryReceipt lr(long id, String payer, String freight) {
        LorryReceipt lr = new LorryReceipt();
        lr.setLrId(id);
        lr.setUuid("lr-" + id);
        lr.setCompanyId(5);
        lr.setLrNo("LR/26-27/000" + id);
        lr.setLrDate(LocalDate.now().minusDays(10 - id));
        lr.setStatus("DELIVERED");
        lr.setFromCity("Pune");
        lr.setFromStateCode("27");
        lr.setToCity("Delhi");
        lr.setToStateCode("07");
        lr.setGstPayer(payer);
        lr.setBillingParty("CONSIGNOR");
        LrParty consignor = new LrParty();
        consignor.setCustomerId(9L);
        consignor.setName("Acme Steels Pvt Ltd");
        consignor.setGstin("27AACCA1234F1Z5");
        consignor.setStateCode("27");
        lr.setConsignor(consignor);
        lr.setFreightTotal(new BigDecimal(freight));
        LrCharge c = new LrCharge();
        c.setChargeCode("FREIGHT");
        c.setDescription("Freight");
        c.setAmount(new BigDecimal(freight));
        lr.getCharges().add(c);
        lrs.put(id, lr);
        return lr;
    }

    private static void money(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    private InvoiceData saveAndIssue(InvoiceData d) {
        InvoiceData saved = service.create(user, d);
        return service.issue(user, saved.getUuid(), true);
    }

    @Test
    void proformaHasItsOwnNumberIsNeverPaidAndConvertsToADraftInvoice() {
        InvoiceData d = service.prefill(user, "q-1", null, null, null);
        d.setProforma(true);
        InvoiceData draft = service.create(user, d);
        assertTrue(draft.getProforma());
        InvoiceData pf = service.issue(user, draft.getUuid(), false);
        assertEquals("PROFORMA", pf.getStatus());
        assertEquals("SM-PI-0001", pf.getInvoiceNo());
        assertNull(pf.getPaymentStatus(), "a proforma is never open for payment");
        assertEquals(0, invoiceNumbers - 1, "no tax invoice number used");

        Map<String, Object> vars = service.templateVariables(invoices.get(pf.getInvoiceId()), List.of());
        assertEquals("PROFORMA INVOICE", ((Map<?, ?>) vars.get("invoice")).get("title"));

        InvoiceData inv = service.convert(user, pf.getUuid());
        assertFalse(inv.getProforma());
        assertEquals("DRAFT", inv.getStatus());
        assertEquals(pf.getUuid(), inv.getProformaUuid());
        assertEquals(2, inv.getLines().size());
        money("17700", inv.getGrandTotal());
        InvoiceData converted = service.get(user, pf.getUuid());
        assertEquals("CONVERTED", converted.getStatus());
        assertEquals(inv.getUuid(), converted.getConvertedInvoiceUuid());
        assertThrows(IllegalArgumentException.class, () -> service.convert(user, pf.getUuid()));
        assertThrows(IllegalArgumentException.class, () -> service.cancel(user, pf.getUuid(), "DATA_ENTRY_MISTAKE", null));
    }

    @Test
    void quotationBecomesInvoiceWithTheSameLines() {
        InvoiceData d = service.prefill(user, "q-1", null, null, null);
        assertEquals("QUOTATION", d.getSourceType());
        assertEquals(10L, d.getCustomerId());
        assertEquals("Ravi Kumar", d.getBillTo().getName());
        assertEquals(2, d.getLines().size());
        assertEquals("TAX_INVOICE", d.getDocKind());
        // Unregistered customer: origin state is the place of supply; Pune company, Pune origin.
        assertEquals("INTRA", d.getTaxMode());
        money("15000", d.getTaxableTotal());
        money("1350", d.getCgst());
        money("17700", d.getGrandTotal());
        assertEquals("Draft", d.getDisplayNo());
    }

    @Test
    void monthlyBillUnderReverseChargeLeavesTaxOutOfTheTotal() {
        lr(1, "CONSIGNOR", "20000");
        lr(2, "CONSIGNOR", "15000");
        InvoiceData d = service.prefill(user, null, List.of("lr-1", "lr-2"), null, null);
        assertEquals("LR", d.getSourceType());
        assertEquals(9L, d.getCustomerId());
        assertEquals(2, d.getLines().size());
        assertTrue(d.getLines().get(0).getDescription().startsWith("Freight: LR LR/26-27/0001"));
        assertEquals("996791", d.getLines().get(0).getSacCode());
        assertTrue(d.getReverseCharge());
        money("35000", d.getTaxableTotal());
        money("1750", d.getRcmTax());
        money("0", d.getCgst());
        money("35000", d.getGrandTotal());
        assertEquals(2, d.getLrs().size());
    }

    @Test
    void freightBillListsEveryLrWithWhatWasBilledForIt() {
        lr(1, "CONSIGNOR", "20000");
        lr(2, "CONSIGNOR", "15000");
        InvoiceData issued = saveAndIssue(service.prefill(user, null, List.of("lr-1", "lr-2"), null, null));
        Map<String, Object> vars = service.freightBillVariables(invoices.get(issued.getInvoiceId()));
        List<?> rows = (List<?>) vars.get("freightLrs");
        assertEquals(2, rows.size());
        @SuppressWarnings("unchecked") Map<String, Object> first = (Map<String, Object>) rows.get(0);
        assertEquals("LR/26-27/0001", first.get("lrNo"));
        assertEquals("Acme Steels Pvt Ltd", first.get("consignor"));
        money("20000", (BigDecimal) first.get("amount"));
        @SuppressWarnings("unchecked") Map<String, Object> totals = (Map<String, Object>) vars.get("freightTotals");
        money("35000", (BigDecimal) totals.get("billed"));
        for (String style : BuiltInTemplatesRenderTest.STYLES) {
            String html = renderOrFail("freight-bill", style, vars);
            assertTrue(html.contains("FREIGHT BILL"));
            assertTrue(html.contains("LR/26-27/0002"));
            assertTrue(html.contains("20,000.00"));
        }
        try {
            com.cargosetu.template.G3TemplateDetailsTest.writeSamples("freight-bill", "freight-bill", vars);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        lr(3, "CONSIGNOR", "1000");
        InvoiceData blank = service.create(user, service.prefill(user, "q-1", null, null, null));
        assertThrows(IllegalArgumentException.class, () -> service.freightBillVariables(invoices.get(blank.getInvoiceId())));
    }

    @Test
    void transporterPayingGstChargesItForward() {
        lr(1, "TRANSPORTER", "20000");
        InvoiceData d = service.prefill(user, null, List.of("lr-1"), null, null);
        assertFalse(d.getReverseCharge());
        money("500", d.getCgst());
        money("500", d.getSgst());
        money("21000", d.getGrandTotal());
        assertTrue(d.getLines().get(0).getDescription().contains("(LR LR/26-27/0001)"));
    }

    @Test
    void anLrIsBilledOnlyOnce() {
        lr(1, "CONSIGNOR", "20000");
        saveAndIssue(service.prefill(user, null, List.of("lr-1"), null, null));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.prefill(user, null, List.of("lr-1"), null, null));
        assertTrue(e.getMessage().contains("already on invoice SM/26-27/0001"));
    }

    @Test
    void lrsOfDifferentPartiesCantShareAnInvoice() {
        lr(1, "CONSIGNOR", "20000");
        LorryReceipt other = lr(2, "CONSIGNOR", "15000");
        LrParty p = new LrParty();
        p.setName("Someone Else");
        other.setConsignor(p);
        assertThrows(IllegalArgumentException.class, () -> service.prefill(user, null, List.of("lr-1", "lr-2"), null, null));
    }

    @Test
    void issueGivesNumberDueDateAndAppliesAdvance() {
        PaymentData advance = new PaymentData();
        advance.setCustomerId(10L);
        advance.setAmount(new BigDecimal("5000"));
        advance.setMode("CASH");
        PaymentData rec = paymentService.record(user, advance);
        money("5000", rec.getUnallocated());

        InvoiceData draft = service.create(user, service.prefill(user, "q-1", null, null, null));
        assertNull(draft.getInvoiceNo());
        money("5000", draft.getAdvanceAvailable());
        InvoiceData issued = service.issue(user, draft.getUuid(), false);
        assertEquals("SM/26-27/0001", issued.getInvoiceNo());
        assertEquals("PARTLY_PAID", issued.getStatus());
        money("5000", issued.getAmountReceived());
        money("12700", issued.getBalanceDue());
        assertEquals(issued.getInvoiceDate().plusDays(15), issued.getDueDate());
        assertEquals(1, issued.getPayments().size());
        assertThrows(IllegalArgumentException.class, () -> service.update(user, issued.getUuid(), issued));
    }

    @Test
    void creditLimitAndOverdueWarnBeforeIssue() {
        business.setCreditLimit(20000d);
        lr(1, "CONSIGNOR", "15000");
        lr(2, "CONSIGNOR", "10000");
        InvoiceData first = saveAndIssue(service.prefill(user, null, List.of("lr-1"), null, null));
        invoices.get(first.getInvoiceId()).setDueDate(LocalDate.now().minusDays(1));

        InvoiceData second = service.create(user, service.prefill(user, null, List.of("lr-2"), null, null));
        InvoiceData warned = service.issue(user, second.getUuid(), false);
        assertEquals("DRAFT", warned.getStatus());
        assertEquals(2, warned.getWarnings().size());
        assertTrue(warned.getWarnings().get(0).contains("overdue"));
        assertTrue(warned.getWarnings().get(1).contains("credit limit"));
        InvoiceData issued = service.issue(user, second.getUuid(), true);
        assertEquals("ISSUED", issued.getStatus());
        // Credit days of the customer decide the due date.
        assertEquals(issued.getInvoiceDate().plusDays(30), issued.getDueDate());
    }

    @Test
    void taxInvoiceNeedsSacAndCompanyGstin() {
        InvoiceData d = service.prefill(user, "q-1", null, null, null);
        d.getLines().get(0).setSacCode(null);
        InvoiceData saved = service.create(user, d);
        // A blank SAC falls back to the charge head's SAC.
        assertEquals("996791", saved.getLines().get(0).getSacCode());

        InvoiceLineData free = new InvoiceLineData();
        free.setDescription("Waiting charges");
        free.setRate(new BigDecimal("500"));
        free.setGstRate(new BigDecimal("18"));
        saved.getLines().add(free);
        InvoiceData withFree = service.update(user, saved.getUuid(), saved);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> service.issue(user, withFree.getUuid(), true));
        assertEquals("Line 3 needs a SAC code.", e.getMessage());

        company.setGstNumber(null);
        InvoiceData other = service.create(user, service.prefill(user, "q-1", null, null, null));
        e = assertThrows(IllegalArgumentException.class, () -> service.issue(user, other.getUuid(), true));
        assertTrue(e.getMessage().contains("GSTIN"));
    }

    @Test
    void unregisteredCompanyIssuesBillOfSupply() {
        company.setGstRegType("UNREGISTERED");
        company.setGstNumber(null);
        InvoiceData issued = saveAndIssue(service.prefill(user, "q-1", null, null, null));
        assertEquals("BILL_OF_SUPPLY", issued.getDocKind());
        assertEquals("NONE", issued.getTaxMode());
        money("15000", issued.getGrandTotal());
        Map<String, Object> vars = service.templateVariables(invoices.get(issued.getInvoiceId()), List.of());
        @SuppressWarnings("unchecked") Map<String, Object> inv = (Map<String, Object>) vars.get("invoice");
        assertEquals("BILL OF SUPPLY", inv.get("title"));
    }

    @Test
    void paymentPaysOldestInvoicesFirstAndKeepsTheRestAsAdvance() {
        lr(1, "TRANSPORTER", "10000");
        lr(2, "TRANSPORTER", "20000");
        InvoiceData a = saveAndIssue(service.prefill(user, null, List.of("lr-1"), null, null));
        InvoiceData b = saveAndIssue(service.prefill(user, null, List.of("lr-2"), null, null));
        money("10500", a.getGrandTotal());
        money("21000", b.getGrandTotal());

        PaymentData pay = new PaymentData();
        pay.setCustomerId(9L);
        pay.setAmount(new BigDecimal("30000"));
        pay.setTdsAmount(new BigDecimal("2000"));
        pay.setMode("UPI");
        pay.setReferenceNo("UTR123");
        PaymentData rec = paymentService.record(user, pay);
        assertEquals("SM-R-0001", rec.getReceiptNo());
        assertEquals(2, rec.getAllocations().size());
        money("500", rec.getUnallocated());
        assertEquals("PAID", invoices.get(a.getInvoiceId()).getStatus());
        assertEquals("PAID", invoices.get(b.getInvoiceId()).getStatus());
        Payment saved = payments.values().stream().filter(x -> rec.getUuid().equals(x.getUuid())).findFirst().orElseThrow();
        for (String style : BuiltInTemplatesRenderTest.STYLES) {
            String html = renderOrFail("receipt", style, paymentService.templateVariables(saved));
            assertTrue(html.contains("SM-R-0001"));
            assertTrue(html.contains("30,000.00"), "amount in Indian format");
        }
        try {
            com.cargosetu.template.G3TemplateDetailsTest.writeSamples("receipt", "receipt", paymentService.templateVariables(saved));
        } catch (Exception e) {
            throw new AssertionError(e);
        }

        PaymentData cancelNoNote = rec;
        assertThrows(IllegalArgumentException.class, () -> paymentService.cancel(user, cancelNoNote.getUuid(), null));
        paymentService.cancel(user, rec.getUuid(), "Entered twice");
        assertEquals("ISSUED", invoices.get(a.getInvoiceId()).getStatus());
        money("21000", invoices.get(b.getInvoiceId()).getBalanceDue());
    }

    @Test
    void paymentNeedsReferenceAndCantPayMoreThanDue() {
        lr(1, "TRANSPORTER", "10000");
        InvoiceData a = saveAndIssue(service.prefill(user, null, List.of("lr-1"), null, null));
        PaymentData pay = new PaymentData();
        pay.setAmount(new BigDecimal("20000"));
        pay.setMode("UPI");
        PaymentData.Allocation al = new PaymentData.Allocation();
        al.setInvoiceUuid(a.getUuid());
        al.setAmount(new BigDecimal("20000"));
        pay.setAllocations(List.of(al));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> paymentService.record(user, pay));
        assertTrue(e.getMessage().contains("UTR"), e.getMessage());
        pay.setReferenceNo("UTR9");
        e = assertThrows(IllegalArgumentException.class, () -> paymentService.record(user, pay));
        assertTrue(e.getMessage().contains("more than the Rs 10500.00 due"), e.getMessage());
    }

    @Test
    void bouncedChequeReopensTheInvoice() {
        lr(1, "TRANSPORTER", "10000");
        InvoiceData a = saveAndIssue(service.prefill(user, null, List.of("lr-1"), null, null));
        PaymentData pay = new PaymentData();
        pay.setCustomerId(9L);
        pay.setAmount(new BigDecimal("4000"));
        pay.setMode("CHEQUE");
        pay.setReferenceNo("000123");
        pay.setChequeDate(LocalDate.now());
        PaymentData rec = paymentService.record(user, pay);
        assertEquals("PARTLY_PAID", invoices.get(a.getInvoiceId()).getStatus());
        paymentService.bounce(user, rec.getUuid(), "Insufficient funds");
        assertEquals("ISSUED", invoices.get(a.getInvoiceId()).getStatus());
        money("10500", invoices.get(a.getInvoiceId()).getBalanceDue());
        assertThrows(IllegalArgumentException.class, () -> paymentService.bounce(user, rec.getUuid(), null));
    }

    @Test
    void cancelOnlyWithoutMoneyAndFreesTheLrs() {
        lr(1, "TRANSPORTER", "10000");
        InvoiceData a = saveAndIssue(service.prefill(user, null, List.of("lr-1"), null, null));
        assertTrue(a.getCanCancel());
        assertThrows(IllegalArgumentException.class, () -> service.cancel(user, a.getUuid(), "OTHER", null));
        InvoiceData cancelled = service.cancel(user, a.getUuid(), "DATA_ENTRY_MISTAKE", null);
        assertEquals("CANCELLED", cancelled.getStatus());
        assertEquals("SM/26-27/0001", cancelled.getInvoiceNo());
        // The LR can be billed again.
        assertEquals(1, service.prefill(user, null, List.of("lr-1"), null, null).getLrs().size());

        lr(2, "TRANSPORTER", "10000");
        InvoiceData b = saveAndIssue(service.prefill(user, null, List.of("lr-2"), null, null));
        PaymentData pay = new PaymentData();
        pay.setCustomerId(9L);
        pay.setAmount(new BigDecimal("100"));
        pay.setMode("CASH");
        paymentService.record(user, pay);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> service.cancel(user, b.getUuid(), "DATA_ENTRY_MISTAKE", null));
        assertTrue(e.getMessage().contains("Money has been received"));
    }

    @Test
    void pdfVariablesCarryTaxSummaryAndUpiQr() {
        InvoiceData issued = saveAndIssue(service.prefill(user, "q-1", null, null, null));
        Map<String, Object> vars = service.templateVariables(invoices.get(issued.getInvoiceId()), List.of("ORIGINAL", "DUPLICATE"));
        assertEquals(2, ((List<?>) vars.get("copies")).size());
        assertEquals(1, ((List<?>) vars.get("taxSummary")).size());
        assertNotNull(vars.get("upiQrBase64"));
        @SuppressWarnings("unchecked") Map<String, Object> inv = (Map<String, Object>) vars.get("invoice");
        assertEquals("TAX INVOICE", inv.get("title"));
        assertEquals("No", inv.get("reverseChargeText"));
        for (String style : BuiltInTemplatesRenderTest.STYLES) {
            String html = renderOrFail("invoice", style, vars);
            assertTrue(html.contains(issued.getDisplayNo()));
            assertTrue(html.contains("Duplicate") || html.contains("DUPLICATE"), "second copy label");
            assertTrue(html.contains("17,700.00"));
            assertTrue(html.contains("data:image/png;base64,"), "UPI QR");
        }
        try {
            vars.put("copies", ((List<?>) vars.get("copies")).subList(0, 1));
            com.cargosetu.template.G3TemplateDetailsTest.writeSamples("invoice", "invoice", vars);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static String renderOrFail(String file, String style, Map<String, Object> vars) {
        try {
            return BuiltInTemplatesRenderTest.render(file, style, new java.util.HashMap<>(vars), false);
        } catch (Exception e) {
            throw new AssertionError(file + " " + style + ": " + e.getMessage(), e);
        }
    }
}
