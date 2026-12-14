package com.cargosetu.invoice.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.invoice.dto.PaymentData;
import com.cargosetu.invoice.entity.Invoice;
import com.cargosetu.invoice.entity.Payment;
import com.cargosetu.invoice.entity.PaymentAllocation;
import com.cargosetu.invoice.repository.InvoiceRepository;
import com.cargosetu.invoice.repository.PaymentRepository;
import com.cargosetu.lr.service.Parties;
import com.cargosetu.model.Company;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static com.cargosetu.invoice.service.InvoiceService.*;

/**
 * Money receipts (Phase E1): record a payment against one or more invoices, or as an advance;
 * mark a cheque bounced; cancel a receipt. Every change brings the invoices it touches up to date.
 */
@Service
public class InvoicePaymentService {

    /** DOCUMENT_TYPE code whose series numbers receipts. */
    static final String DOC_TYPE = "RECEIPT";

    private final PaymentRepository repository;
    private final InvoiceRepository invoiceRepository;
    private final InvoiceService invoices;
    private final OptionListService options;
    private final DocumentNumberService numberService;

    public InvoicePaymentService(PaymentRepository repository, InvoiceRepository invoiceRepository, InvoiceService invoices,
                          OptionListService options, DocumentNumberService numberService) {
        this.repository = repository;
        this.invoiceRepository = invoiceRepository;
        this.invoices = invoices;
        this.options = options;
        this.numberService = numberService;
    }

    @Transactional(readOnly = true)
    public PaymentData get(LoggedInUser user, String uuid) {
        PaymentData d = toData(load(user, uuid));
        d.setCustomerLanguage(invoices.customerLanguage(d.getCustomerId()));
        return d;
    }

    @Transactional(readOnly = true)
    public Payment entity(LoggedInUser user, String uuid) {
        return load(user, uuid);
    }

    /** Receipts, newest first. {@code invoiceUuid} shows the receipts that paid one invoice. */
    @Transactional(readOnly = true)
    public Page<PaymentData> list(LoggedInUser user, Long customerId, String invoiceUuid, String status, String q,
                                  LocalDate from, LocalDate to, int page, int size) {
        Integer companyId = user.getCompanyId();
        Long invoiceId = StringUtils.hasText(invoiceUuid) ? invoices.load(user, invoiceUuid).getInvoiceId() : null;
        Specification<Payment> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("companyId"), companyId));
            if (customerId != null) p.add(cb.equal(root.get("customerId"), customerId));
            if (StringUtils.hasText(status)) p.add(root.get("status").in(Arrays.asList(status.split(","))));
            if (invoiceId != null) {
                Join<Payment, PaymentAllocation> a = root.join("allocations");
                p.add(cb.equal(a.get("invoiceId"), invoiceId));
                query.distinct(true);
            }
            if (from != null) p.add(cb.greaterThanOrEqualTo(root.get("receiptDate"), from));
            if (to != null) p.add(cb.lessThanOrEqualTo(root.get("receiptDate"), to));
            if (StringUtils.hasText(q)) {
                String like = "%" + q.trim().toLowerCase() + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("receiptNo")), like),
                        cb.like(cb.lower(root.get("partyName")), like),
                        cb.like(cb.lower(root.get("referenceNo")), like)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<Payment> result = repository.findAll(spec, PageRequest.of(Math.max(page, 0),
                Math.min(Math.max(size, 1), 100), Sort.by(Sort.Direction.DESC, "receiptDate", "paymentId")));
        return result.map(this::toData);
    }

    /**
     * Records money received and gives it a receipt number. With {@code allocations} the money pays
     * those invoices; without them and with {@code autoAllocate} (the default) it pays the customer's
     * oldest open invoices; whatever is left stays as an advance.
     */
    @Transactional
    public PaymentData record(LoggedInUser user, PaymentData d) {
        Company company = invoices.company(user);
        invoices.checkModule(company);
        Integer companyId = company.getCompanyId();
        BigDecimal amount = money(nonNegative(d.getAmount(), "Amount"));
        BigDecimal tds = d.getTdsAmount() == null ? BigDecimal.ZERO : money(nonNegative(d.getTdsAmount(), "TDS"));
        if (amount.signum() <= 0 && tds.signum() <= 0) throw new IllegalArgumentException("Enter the amount received.");
        LocalDate date = d.getReceiptDate() != null ? d.getReceiptDate() : today();
        if (date.isAfter(today())) throw new IllegalArgumentException("The receipt date can't be in the future.");
        String mode = StringUtils.hasText(d.getMode()) ? d.getMode() : options.defaultCode(OptionLists.PAYMENT_MODE);
        if (mode == null || !options.isValid(OptionLists.PAYMENT_MODE, mode)) throw new IllegalArgumentException("Choose how the money was paid.");
        JsonNode meta = options.meta(OptionLists.PAYMENT_MODE, mode);
        String reference = trim(d.getReferenceNo());
        if (meta.path("needsReference").asBoolean(false) && reference == null) {
            throw new IllegalArgumentException("Enter the " + meta.path("referenceLabel").asText("reference number") + ".");
        }
        if (reference != null && reference.length() > 60) throw new IllegalArgumentException("Reference number is too long.");
        if (meta.path("needsChequeDate").asBoolean(false) && d.getChequeDate() == null) {
            throw new IllegalArgumentException("Enter the cheque date.");
        }

        // Invoices the money pays, all of one customer.
        Map<Invoice, BigDecimal> asked = new LinkedHashMap<>();
        for (PaymentData.Allocation a : d.getAllocations() == null ? List.<PaymentData.Allocation>of() : d.getAllocations()) {
            if (a.getAmount() == null || a.getAmount().signum() == 0) continue;
            if (a.getAmount().signum() < 0) throw new IllegalArgumentException("Allocated amounts can't be negative.");
            Invoice inv = invoices.load(user, a.getInvoiceUuid());
            if (!InvoiceStatus.isOpen(inv.getStatus())) {
                throw new IllegalArgumentException("Invoice " + InvoiceService.displayNo(inv) + " is not open for payment.");
            }
            asked.merge(inv, money(a.getAmount()), BigDecimal::add);
        }
        Long customerId = d.getCustomerId();
        for (Invoice inv : asked.keySet()) {
            if (customerId == null) customerId = inv.getCustomerId();
            else if (inv.getCustomerId() != null && !customerId.equals(inv.getCustomerId())) {
                throw new IllegalArgumentException("Invoice " + InvoiceService.displayNo(inv) + " is for another customer.");
            }
        }
        Customer customer = customerId == null ? null : invoices.customer(companyId, customerId);
        if (customer == null && asked.isEmpty()) throw new IllegalArgumentException("Choose the customer who paid.");

        Payment p = new Payment();
        p.setUuid(UUID.randomUUID().toString());
        p.setCompanyId(companyId);
        p.setCustomerId(customerId);
        String partyName = customer != null ? Parties.fromCustomer(customer).getName()
                : asked.keySet().iterator().next().getBillTo().getName();
        p.setPartyName(StringUtils.hasText(d.getPartyName()) ? d.getPartyName().trim() : partyName);
        p.setReceiptDate(date);
        p.setAmount(amount);
        p.setTdsAmount(tds.signum() > 0 ? tds : null);
        p.setMode(mode);
        p.setReferenceNo(reference);
        p.setChequeDate(meta.path("needsChequeDate").asBoolean(false) ? d.getChequeDate() : null);
        p.setBankName(trim(d.getBankName()));
        p.setStatus(InvoiceStatus.RECEIPT_RECEIVED);
        p.setShiftingId(d.getShiftingId());
        p.setQuotationId(d.getQuotationId());
        p.setNotes(trim(d.getNotes()));
        if (p.getNotes() != null && p.getNotes().length() > 500) throw new IllegalArgumentException("Notes are too long.");
        p.setCompanySnapshot(invoices.json(invoices.companySnapshot(company)));
        p.setCreatedBy(user.getStaffId());
        p.setCreatedAt(LocalDateTime.now());
        p.setUpdatedAt(LocalDateTime.now());

        BigDecimal left = p.settles();
        if (!asked.isEmpty()) {
            for (Map.Entry<Invoice, BigDecimal> e : asked.entrySet()) {
                Invoice inv = e.getKey();
                BigDecimal want = e.getValue();
                if (want.compareTo(nz(inv.getBalanceDue())) > 0) {
                    throw new IllegalArgumentException("Rs " + want.toPlainString() + " is more than the Rs "
                            + money(inv.getBalanceDue()).toPlainString() + " due on invoice " + InvoiceService.displayNo(inv) + ".");
                }
                if (want.compareTo(left) > 0) throw new IllegalArgumentException("The allocated amounts add up to more than was received.");
                p.addAllocation(inv.getInvoiceId(), want);
                left = left.subtract(want);
            }
        } else if (!Boolean.FALSE.equals(d.getAutoAllocate()) && customerId != null) {
            for (Invoice inv : invoiceRepository.findOpenForCustomer(companyId, customerId)) {
                if (left.signum() <= 0) break;
                BigDecimal use = nz(inv.getBalanceDue()).min(left);
                if (use.signum() <= 0) continue;
                p.addAllocation(inv.getInvoiceId(), use);
                asked.put(inv, use);
                left = left.subtract(use);
            }
        }
        p.setReceiptNo(numberService.nextNumber(companyId, DOC_TYPE));
        repository.save(p);
        refresh(asked.keySet());
        return toData(p);
    }

    /** Marks a cheque bounced: the invoices it paid are open again. */
    @Transactional
    public PaymentData bounce(LoggedInUser user, String uuid, String note) {
        Payment p = load(user, uuid);
        requireReceived(p);
        if (!options.meta(OptionLists.PAYMENT_MODE, p.getMode()).path("canBounce").asBoolean(false)) {
            throw new IllegalArgumentException("Only a cheque can bounce. Cancel the receipt instead.");
        }
        p.setStatus(InvoiceStatus.RECEIPT_BOUNCED);
        p.setBouncedAt(LocalDateTime.now());
        p.setCancelNote(trim(note));
        return save(p);
    }

    /** Cancels a receipt entered by mistake. The number is kept; the invoices it paid are open again. */
    @Transactional
    public PaymentData cancel(LoggedInUser user, String uuid, String note) {
        Payment p = load(user, uuid);
        requireReceived(p);
        if (!StringUtils.hasText(note)) throw new IllegalArgumentException("Add a note on why the receipt is cancelled.");
        p.setStatus(InvoiceStatus.RECEIPT_CANCELLED);
        p.setCancelledAt(LocalDateTime.now());
        p.setCancelNote(trim(note));
        return save(p);
    }

    private PaymentData save(Payment p) {
        p.setUpdatedAt(LocalDateTime.now());
        repository.saveAndFlush(p);
        Set<Long> ids = new HashSet<>();
        for (PaymentAllocation a : p.getAllocations()) ids.add(a.getInvoiceId());
        refresh(invoiceRepository.findByInvoiceIdIn(ids));
        return toData(p);
    }

    private void refresh(Collection<Invoice> list) {
        repository.flush();
        for (Invoice inv : list) {
            invoices.recompute(inv);
            inv.setUpdatedAt(LocalDateTime.now());
            invoiceRepository.save(inv);
        }
    }

    private void requireReceived(Payment p) {
        if (!InvoiceStatus.RECEIPT_RECEIVED.equals(p.getStatus())) {
            throw new IllegalArgumentException("This receipt is already " + invoices.label(OptionLists.RECEIPT_STATUS, p.getStatus()).toLowerCase() + ".");
        }
    }

    // ── Mapping ─────────────────────────────────────────────────────

    PaymentData toData(Payment p) {
        PaymentData d = new PaymentData();
        d.setPaymentId(p.getPaymentId());
        d.setUuid(p.getUuid());
        d.setReceiptNo(p.getReceiptNo());
        d.setReceiptDate(p.getReceiptDate());
        d.setCustomerId(p.getCustomerId());
        d.setPartyName(p.getPartyName());
        d.setAmount(p.getAmount());
        d.setTdsAmount(p.getTdsAmount());
        d.setMode(p.getMode());
        d.setModeLabel(invoices.label(OptionLists.PAYMENT_MODE, p.getMode()));
        d.setReferenceNo(p.getReferenceNo());
        d.setChequeDate(p.getChequeDate());
        d.setBankName(p.getBankName());
        d.setStatus(p.getStatus());
        d.setStatusLabel(invoices.label(OptionLists.RECEIPT_STATUS, p.getStatus()));
        d.setShiftingId(p.getShiftingId());
        d.setQuotationId(p.getQuotationId());
        d.setNotes(p.getNotes());
        d.setCreatedAt(p.getCreatedAt());
        Map<Long, Invoice> byId = new HashMap<>();
        Set<Long> ids = new HashSet<>();
        for (PaymentAllocation a : p.getAllocations()) ids.add(a.getInvoiceId());
        if (!ids.isEmpty()) for (Invoice i : invoiceRepository.findByInvoiceIdIn(ids)) byId.put(i.getInvoiceId(), i);
        for (PaymentAllocation a : p.getAllocations()) {
            PaymentData.Allocation x = new PaymentData.Allocation();
            Invoice inv = byId.get(a.getInvoiceId());
            if (inv != null) {
                x.setInvoiceUuid(inv.getUuid());
                x.setInvoiceNo(InvoiceService.displayNo(inv));
                x.setInvoiceDate(inv.getInvoiceDate());
            }
            x.setAmount(a.getAmount());
            d.getAllocations().add(x);
        }
        d.setUnallocated(p.unallocated());
        return d;
    }

    /** Variables the receipt template reads: receipt (all fields, formatted dates, amount in words) and allocations. */
    @Transactional(readOnly = true)
    public Map<String, Object> templateVariables(Payment p) {
        PaymentData d = toData(p);
        Map<String, Object> m = new HashMap<>();
        m.put("receiptNo", d.getReceiptNo());
        m.put("receiptDate", fmt(d.getReceiptDate()));
        m.put("partyName", d.getPartyName());
        m.put("amount", d.getAmount());
        m.put("tdsAmount", d.getTdsAmount());
        m.put("total", p.settles());
        m.put("modeLabel", d.getModeLabel());
        m.put("referenceNo", d.getReferenceNo());
        m.put("referenceLabel", options.meta(OptionLists.PAYMENT_MODE, p.getMode()).path("referenceLabel").asText("Reference"));
        m.put("chequeDate", fmt(d.getChequeDate()));
        m.put("bankName", d.getBankName());
        m.put("notes", d.getNotes());
        m.put("statusLabel", d.getStatusLabel());
        m.put("cancelled", !InvoiceStatus.RECEIPT_RECEIVED.equals(p.getStatus()));
        m.put("unallocated", d.getUnallocated());
        Map<String, Object> party = new HashMap<>();
        if (p.getCustomerId() != null) {
            try {
                var c = Parties.fromCustomer(invoices.customer(p.getCompanyId(), p.getCustomerId()));
                party.put("address", c.getAddress());
                party.put("city", c.getCity());
                party.put("gstin", c.getGstin());
                party.put("phone", c.getPhone());
            } catch (IllegalArgumentException ignored) {
                // Customer deleted since: print the name only.
            }
        }
        List<Map<String, Object>> allocations = new ArrayList<>();
        for (PaymentData.Allocation a : d.getAllocations()) {
            Map<String, Object> row = new HashMap<>();
            row.put("invoiceNo", a.getInvoiceNo());
            row.put("invoiceDate", fmt(a.getInvoiceDate()));
            row.put("amount", a.getAmount());
            allocations.add(row);
        }
        Map<String, Object> vars = new HashMap<>();
        vars.put("receipt", m);
        vars.put("party", party);
        vars.put("allocations", allocations);
        return vars;
    }

    private Payment load(LoggedInUser user, String uuid) {
        Payment p = repository.findByUuid(uuid).orElseThrow(() -> new NoSuchElementException("Receipt not found"));
        if (!Objects.equals(p.getCompanyId(), user.getCompanyId())) throw new NoSuchElementException("Receipt not found");
        return p;
    }
}
