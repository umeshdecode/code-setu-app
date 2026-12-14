package com.cargosetu.invoice.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.repo.ShiftingRepository;
import com.cargosetu.invoice.dto.InvoiceData;
import com.cargosetu.invoice.dto.InvoiceLineData;
import com.cargosetu.invoice.dto.InvoiceSummary;
import com.cargosetu.invoice.entity.Invoice;
import com.cargosetu.invoice.entity.InvoiceLine;
import com.cargosetu.invoice.entity.Payment;
import com.cargosetu.invoice.entity.PaymentAllocation;
import com.cargosetu.invoice.repository.InvoiceRepository;
import com.cargosetu.invoice.repository.PaymentRepository;
import com.cargosetu.lr.entity.LorryReceipt;
import com.cargosetu.lr.entity.LrCharge;
import com.cargosetu.lr.entity.LrParty;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.lr.service.LrStatus;
import com.cargosetu.lr.service.Parties;
import com.cargosetu.model.Company;
import com.cargosetu.model.OptionItem;
import com.cargosetu.quotation.entity.CompanyChargeHead;
import com.cargosetu.quotation.entity.Quotation;
import com.cargosetu.quotation.entity.QuotationLine;
import com.cargosetu.quotation.repository.QuotationRepository;
import com.cargosetu.quotation.service.ChargeHeadService;
import com.cargosetu.quotation.service.QuotationTaxService;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import com.cargosetu.utils.QrCodes;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.regex.Pattern;

/**
 * GST invoices (Phase E1): prefill from an accepted quotation, booked LRs, a shifting or nothing;
 * draft, Issue (number, lock, apply advances), cancel on the issue day, PDF variables. Tax comes from
 * {@link QuotationTaxService}, the same calculation quotations use.
 */
@Service
@Slf4j
public class InvoiceService {

    /** DOCUMENT_TYPE code whose series numbers invoices. */
    static final String DOC_TYPE = "INVOICE";
    /** Company module invoices need (BUSINESS_TYPE meta "modules"). */
    static final String MODULE = "INVOICE";
    /** GST allows invoice numbers of at most 16 characters (rule 46). */
    static final int MAX_NUMBER_LENGTH = 16;
    static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private static final Pattern GSTIN = Pattern.compile("^[0-9]{2}[A-Z0-9]{10}[0-9A-Z]Z[0-9A-Z]$");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");
    private static final List<String> BILLABLE_LR = List.of(LrStatus.BOOKED, LrStatus.IN_TRANSIT, LrStatus.DELIVERED);

    private final InvoiceRepository repository;
    private final PaymentRepository paymentRepository;
    private final CompanyRepository companyRepository;
    private final CustomerRepository customerRepository;
    private final ShiftingRepository shiftingRepository;
    private final QuotationRepository quotationRepository;
    private final LorryReceiptRepository lrRepository;
    private final OptionListService options;
    private final DocumentNumberService numberService;
    private final QuotationTaxService tax;
    private final ChargeHeadService chargeHeads;
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    /** DOCUMENT_TYPE code whose series numbers proforma invoices. */
    static final String PROFORMA_DOC_TYPE = "PROFORMA";
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.cargosetu.links.DocumentLinkService links;

    public InvoiceService(InvoiceRepository repository, PaymentRepository paymentRepository,
                          CompanyRepository companyRepository, CustomerRepository customerRepository,
                          ShiftingRepository shiftingRepository, QuotationRepository quotationRepository,
                          LorryReceiptRepository lrRepository, OptionListService options,
                          DocumentNumberService numberService, QuotationTaxService tax, ChargeHeadService chargeHeads) {
        this.repository = repository;
        this.paymentRepository = paymentRepository;
        this.companyRepository = companyRepository;
        this.customerRepository = customerRepository;
        this.shiftingRepository = shiftingRepository;
        this.quotationRepository = quotationRepository;
        this.lrRepository = lrRepository;
        this.options = options;
        this.numberService = numberService;
        this.tax = tax;
        this.chargeHeads = chargeHeads;
    }

    // ── Reading ─────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public InvoiceData get(LoggedInUser user, String uuid) {
        InvoiceData d = toData(load(user, uuid));
        d.setCustomerLanguage(customerLanguage(d.getCustomerId()));
        return d;
    }

    /** The customer's message language (EN / HI), or null. */
    @Transactional(readOnly = true)
    public String customerLanguage(Long customerId) {
        return customerId == null ? null : customerRepository.preferredLanguageOf(customerId).orElse(null);
    }

    @Transactional(readOnly = true)
    public Invoice entity(LoggedInUser user, String uuid) {
        return load(user, uuid);
    }

    /**
     * List with filters. {@code status} is a comma list of INVOICE_STATUS codes; {@code paymentStatus}
     * is UNPAID, PARTLY_PAID, PAID or OVERDUE. Cancelled invoices show only when asked for.
     */
    @Transactional(readOnly = true)
    public Page<InvoiceData> list(LoggedInUser user, String status, String paymentStatus, Long customerId,
                                  Long shiftingId, Long quotationId, Long lrId, String q, LocalDate from,
                                  LocalDate to, int page, int size) {
        return list(user, status, paymentStatus, customerId, shiftingId, quotationId, lrId, q, from, to, page, size, false);
    }

    /** Same, for proforma invoices when {@code proforma} is true, else tax invoices and bills only. */
    @Transactional(readOnly = true)
    public Page<InvoiceData> list(LoggedInUser user, String status, String paymentStatus, Long customerId,
                                  Long shiftingId, Long quotationId, Long lrId, String q, LocalDate from,
                                  LocalDate to, int page, int size, boolean proforma) {
        Integer companyId = user.getCompanyId();
        LocalDate today = today();
        Specification<Invoice> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("companyId"), companyId));
            p.add(cb.isFalse(root.get("isDelete")));
            p.add(proforma ? cb.isTrue(root.get("proforma"))
                    : cb.or(cb.isNull(root.get("proforma")), cb.isFalse(root.get("proforma"))));
            if (StringUtils.hasText(paymentStatus)) {
                switch (paymentStatus) {
                    case InvoiceStatus.PAY_UNPAID -> p.add(cb.equal(root.get("status"), InvoiceStatus.ISSUED));
                    case InvoiceStatus.PAY_PARTLY_PAID -> p.add(cb.equal(root.get("status"), InvoiceStatus.PARTLY_PAID));
                    case InvoiceStatus.PAY_PAID -> p.add(cb.equal(root.get("status"), InvoiceStatus.PAID));
                    case InvoiceStatus.PAY_OVERDUE -> {
                        p.add(root.get("status").in(InvoiceStatus.ISSUED, InvoiceStatus.PARTLY_PAID));
                        p.add(cb.lessThan(root.get("dueDate"), today));
                    }
                    default -> throw new IllegalArgumentException("Unknown payment status " + paymentStatus);
                }
            } else if (StringUtils.hasText(status)) {
                p.add(root.get("status").in(Arrays.asList(status.split(","))));
            } else {
                p.add(cb.notEqual(root.get("status"), InvoiceStatus.CANCELLED));
            }
            if (customerId != null) p.add(cb.equal(root.get("customerId"), customerId));
            if (shiftingId != null) p.add(cb.equal(root.get("shiftingId"), shiftingId));
            if (quotationId != null) p.add(cb.equal(root.get("quotationId"), quotationId));
            if (lrId != null) {
                Join<Invoice, Long> lrs = root.join("lrIds");
                p.add(cb.equal(lrs, lrId));
                query.distinct(true);
            }
            if (from != null) p.add(cb.greaterThanOrEqualTo(root.get("invoiceDate"), from));
            if (to != null) p.add(cb.lessThanOrEqualTo(root.get("invoiceDate"), to));
            if (StringUtils.hasText(q)) {
                String like = "%" + q.trim().toLowerCase() + "%";
                p.add(cb.or(
                        cb.like(cb.lower(root.get("invoiceNo")), like),
                        cb.like(cb.lower(root.get("billTo").get("name")), like),
                        cb.like(cb.lower(root.get("billTo").get("phone")), like),
                        cb.like(cb.lower(root.get("billTo").get("gstin")), like)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<Invoice> result = repository.findAll(spec, PageRequest.of(Math.max(page, 0),
                Math.min(Math.max(size, 1), 100), Sort.by(Sort.Direction.DESC, "createdAt")));
        return result.map(this::toData);
    }

    /** Dashboard numbers: outstanding and overdue amounts, billed and received this month. */
    @Transactional(readOnly = true)
    public InvoiceSummary summary(LoggedInUser user) {
        Integer companyId = company(user).getCompanyId();
        LocalDate today = today();
        BigDecimal outstanding = BigDecimal.ZERO, overdue = BigDecimal.ZERO;
        long open = 0, overdueCount = 0;
        for (Invoice i : repository.findOpen(companyId)) {
            open++;
            outstanding = outstanding.add(nz(i.getBalanceDue()));
            if (i.getDueDate() != null && i.getDueDate().isBefore(today)) {
                overdueCount++;
                overdue = overdue.add(nz(i.getBalanceDue()));
            }
        }
        LocalDate monthStart = today.withDayOfMonth(1);
        BigDecimal billed = BigDecimal.ZERO;
        Specification<Invoice> month = (root, query, cb) -> cb.and(
                cb.equal(root.get("companyId"), companyId),
                cb.isFalse(root.get("isDelete")),
                root.get("status").in(InvoiceStatus.ISSUED, InvoiceStatus.PARTLY_PAID, InvoiceStatus.PAID),
                cb.greaterThanOrEqualTo(root.get("invoiceDate"), monthStart));
        for (Invoice i : repository.findAll(month)) billed = billed.add(nz(i.getGrandTotal()));
        BigDecimal received = paymentRepository.sumReceived(companyId, monthStart, today);
        return new InvoiceSummary(outstanding, open, overdue, overdueCount, billed, nz(received));
    }

    // ── Prefill and calculate ───────────────────────────────────────

    /**
     * A new, unsaved invoice filled from an accepted quotation, one or more billable LRs of one
     * billing party, a shifting (its accepted quotation if it has one), a customer, or nothing.
     */
    @Transactional(readOnly = true)
    public InvoiceData prefill(LoggedInUser user, String quotationUuid, List<String> lrUuids, Long shiftingId,
                               Long customerId) {
        Company company = company(user);
        checkModule(company);
        Invoice inv = blank(company);
        List<String> warnings = new ArrayList<>();
        if (StringUtils.hasText(quotationUuid)) {
            Quotation q = quotation(user, quotationUuid);
            fromQuotation(inv, q, company, warnings);
        } else if (lrUuids != null && !lrUuids.isEmpty()) {
            List<LorryReceipt> lrs = billableLrs(user, lrUuids, null);
            fromLrs(inv, lrs, company);
        } else if (shiftingId != null) {
            Shifting s = shifting(user, shiftingId);
            Quotation q = s.getAcceptedQuotationId() == null ? null
                    : quotationRepository.findById(s.getAcceptedQuotationId()).orElse(null);
            if (q != null && !Boolean.TRUE.equals(q.getIsDelete())) {
                fromQuotation(inv, q, company, warnings);
            } else {
                inv.setSourceType(InvoiceStatus.SOURCE_SHIFTING);
                inv.setShiftingId(s.getShiftingId());
                if (s.getCustomer() != null) setCustomer(inv, s.getCustomer());
                if (StringUtils.hasText(s.getShiftFromCity())) inv.setFromCity(s.getShiftFromCity());
                if (StringUtils.hasText(s.getFromStateCode())) inv.setFromStateCode(s.getFromStateCode());
                inv.setToCity(s.getShiftToCity());
                inv.setToStateCode(s.getToStateCode());
                inv.replaceLines(new ArrayList<>(List.of(headLine(company, "TRANSPORT", null, BigDecimal.ONE, BigDecimal.ZERO))));
            }
        } else {
            inv.setSourceType(InvoiceStatus.SOURCE_MANUAL);
            if (customerId != null) setCustomer(inv, customer(company.getCompanyId(), customerId));
            boolean move = options.modulesFor(company.getBusinessType()).contains("SHIFTING");
            inv.replaceLines(new ArrayList<>(List.of(
                    headLine(company, move ? "TRANSPORT" : "FREIGHT", null, BigDecimal.ONE, BigDecimal.ZERO))));
        }
        calc(inv, company);
        InvoiceData d = toData(inv);
        d.getWarnings().addAll(warnings);
        return d;
    }

    /** Tax and totals for an unsaved invoice; the editor calls this as the user types. */
    @Transactional(readOnly = true)
    public InvoiceData calculate(LoggedInUser user, InvoiceData data) {
        Company company = company(user);
        Invoice inv = blank(company);
        Long editingId = null;
        if (StringUtils.hasText(data.getUuid())) {
            Invoice existing = repository.findByUuidAndIsDeleteFalse(data.getUuid()).orElse(null);
            if (existing != null && Objects.equals(existing.getCompanyId(), company.getCompanyId())) editingId = existing.getInvoiceId();
        }
        apply(data, inv, company, user, editingId, false);
        calc(inv, company);
        return toData(inv);
    }

    private Invoice blank(Company company) {
        Invoice inv = new Invoice();
        inv.setCompanyId(company.getCompanyId());
        inv.setStatus(InvoiceStatus.DRAFT);
        inv.setDocKind(docKind(company));
        inv.setInvoiceDate(today());
        inv.setTerms(defaultTerms(company));
        inv.setGstMode(options.defaultCode(OptionLists.GST_MODE));
        inv.setFromCity(company.getCity());
        inv.setFromStateCode(company.getStateCode());
        return inv;
    }

    private void fromQuotation(Invoice inv, Quotation q, Company company, List<String> warnings) {
        if (!"ACCEPTED".equals(q.getStatus())) {
            throw new IllegalArgumentException("Only an accepted quotation can be turned into an invoice.");
        }
        inv.setSourceType(InvoiceStatus.SOURCE_QUOTATION);
        inv.setQuotationId(q.getQuotationId());
        inv.setShiftingId(q.getShiftingId());
        customerRepository.findById(q.getCustomerId()).ifPresent(c -> setCustomer(inv, c));
        if (StringUtils.hasText(q.getFromCity())) inv.setFromCity(q.getFromCity());
        if (StringUtils.hasText(q.getFromStateCode())) inv.setFromStateCode(q.getFromStateCode());
        inv.setToCity(q.getToCity());
        inv.setToStateCode(q.getToStateCode());
        inv.setDeclaredValue(q.getDeclaredValue());
        inv.setGstMode(q.getGstMode());
        inv.setCommonGstRate(q.getCommonGstRate());
        inv.setDiscountPercent(q.getDiscountPercent());
        inv.setDiscountAmount(q.getDiscountPercent() == null ? q.getDiscountAmount() : null);
        List<InvoiceLine> lines = new ArrayList<>();
        for (QuotationLine l : q.getLines()) {
            InvoiceLine il = new InvoiceLine();
            il.setChargeCode(l.getChargeCode());
            il.setDescription(l.getDescription());
            il.setSacCode(l.getSacCode());
            il.setRateBasis(l.getRateBasis());
            il.setQuantity(l.getQuantity());
            il.setRate(l.getRate());
            il.setGstRate(l.getGstRate());
            il.setGstApplicable(l.getGstApplicable() == null || l.getGstApplicable());
            lines.add(il);
        }
        inv.replaceLines(lines);
        for (Invoice other : repository.findAll((root, query, cb) -> cb.and(
                cb.equal(root.get("quotationId"), q.getQuotationId()),
                cb.isFalse(root.get("isDelete")),
                cb.notEqual(root.get("status"), InvoiceStatus.CANCELLED)))) {
            warnings.add("This quotation already has invoice " + displayNo(other) + ".");
        }
    }

    /**
     * One LR: a line per LR charge. Several LRs (a monthly bill): one freight line per LR. Every
     * charge of a GTA consignment is part of the transport service, so it takes the freight head's
     * SAC and GST, except detention, which has its own head.
     */
    private void fromLrs(Invoice inv, List<LorryReceipt> lrs, Company company) {
        LorryReceipt first = lrs.get(0);
        LrParty payer = first.payer();
        inv.setSourceType(InvoiceStatus.SOURCE_LR);
        inv.setBillTo(Parties.copy(payer));
        inv.setCustomerId(payer.getCustomerId() != null ? payer.getCustomerId() : first.getCustomerId());
        inv.setFromCity(first.getFromCity());
        inv.setFromStateCode(StringUtils.hasText(first.getFromStateCode()) ? first.getFromStateCode() : company.getStateCode());
        inv.setGstPayer(gstPayer(lrs));
        if (lrs.size() == 1) {
            inv.setToCity(first.getToCity());
            inv.setToStateCode(first.getToStateCode());
            inv.setShiftingId(first.getShiftingId());
            inv.setDeclaredValue(first.getDeclaredValue());
        }
        List<InvoiceLine> lines = new ArrayList<>();
        for (LorryReceipt lr : lrs) {
            inv.getLrIds().add(lr.getLrId());
            if (lrs.size() == 1) {
                for (LrCharge c : lr.getCharges()) {
                    if (c.getAmount() == null || c.getAmount().signum() == 0) continue;
                    String head = "DETENTION".equals(c.getChargeCode()) ? "DETENTION" : "FREIGHT";
                    String desc = StringUtils.hasText(c.getDescription()) ? c.getDescription() : label(OptionLists.LR_CHARGE, c.getChargeCode());
                    InvoiceLine l = headLine(company, head, desc + " (LR " + lrNo(lr) + ")", BigDecimal.ONE, c.getAmount());
                    l.setLrId(lr.getLrId());
                    lines.add(l);
                }
            } else {
                String route = (lr.getFromCity() == null ? "" : lr.getFromCity()) + " to " + (lr.getToCity() == null ? "" : lr.getToCity());
                String desc = "Freight: LR " + lrNo(lr) + (lr.getLrDate() == null ? "" : " dt " + fmt(lr.getLrDate())) + ", " + route.trim();
                InvoiceLine l = headLine(company, "FREIGHT", desc, BigDecimal.ONE, nz(lr.getFreightTotal()));
                l.setLrId(lr.getLrId());
                lines.add(l);
            }
        }
        if (lines.isEmpty()) lines.add(headLine(company, "FREIGHT", null, BigDecimal.ONE, BigDecimal.ZERO));
        inv.replaceLines(lines);
    }

    /** TRANSPORTER when the transporter pays GST on any of the LRs (forward charge), else the first LR's payer. */
    private static String gstPayer(List<LorryReceipt> lrs) {
        for (LorryReceipt lr : lrs) if ("TRANSPORTER".equals(lr.getGstPayer())) return "TRANSPORTER";
        return lrs.get(0).getGstPayer();
    }

    /** A line from the company's charge head (its SAC, GST rate and basis), lump sum. */
    private InvoiceLine headLine(Company company, String code, String description, BigDecimal qty, BigDecimal rate) {
        InvoiceLine l = new InvoiceLine();
        CompanyChargeHead head = head(company, code);
        if (head == null && "FREIGHT".equals(code)) head = head(company, "TRANSPORT");
        if (head == null && "TRANSPORT".equals(code)) head = head(company, "FREIGHT");
        if (head != null) {
            l.setChargeCode(head.getChargeCode());
            l.setSacCode(head.getSacCode());
            l.setGstRate(head.getGstRate() != null ? head.getGstRate() : BigDecimal.ZERO);
            String label = StringUtils.hasText(head.getLabel()) ? head.getLabel() : label(OptionLists.CHARGE_HEAD, head.getChargeCode());
            l.setDescription(StringUtils.hasText(description) ? description : label);
        } else {
            l.setDescription(StringUtils.hasText(description) ? description : "Charges");
            l.setGstRate(BigDecimal.ZERO);
        }
        l.setRateBasis(options.isValid(OptionLists.RATE_BASIS, "LUMP_SUM") ? "LUMP_SUM" : options.defaultCode(OptionLists.RATE_BASIS));
        l.setQuantity(qty);
        l.setRate(rate);
        l.setGstApplicable(true);
        return l;
    }

    private CompanyChargeHead head(Company company, String code) {
        return chargeHeads.heads(company).stream().filter(h -> h.getChargeCode().equals(code)).findFirst().orElse(null);
    }

    private void setCustomer(Invoice inv, Customer c) {
        inv.setCustomerId(c.getCustomerId());
        inv.setBillTo(Parties.fromCustomer(c));
    }

    // ── Writing ─────────────────────────────────────────────────────

    @Transactional
    public InvoiceData create(LoggedInUser user, InvoiceData data) {
        Company company = company(user);
        checkModule(company);
        Invoice inv = blank(company);
        inv.setUuid(UUID.randomUUID().toString());
        inv.setCreatedBy(user.getStaffId());
        inv.setCreatedAt(LocalDateTime.now());
        inv.setProforma(Boolean.TRUE.equals(data.getProforma()));
        apply(data, inv, company, user, null, true);
        calc(inv, company);
        inv.setUpdatedAt(LocalDateTime.now());
        Invoice saved = repository.save(inv);
        if (links != null && saved.getQuotationId() != null) {
            links.link(saved.getCompanyId(), com.cargosetu.links.DocType.QUOTATION, saved.getQuotationId(),
                    linkType(saved), saved.getInvoiceId());
        }
        return toData(saved);
    }

    /** INVOICE or PROFORMA, the document type of this record in tbl_document_link. */
    static String linkType(Invoice inv) {
        return inv.isProformaInvoice() ? com.cargosetu.links.DocType.PROFORMA : com.cargosetu.links.DocType.INVOICE;
    }

    /**
     * Makes a draft tax invoice from an issued proforma, with the same party, lines and LRs. The
     * proforma is marked converted and both are linked. The new draft is issued the usual way.
     */
    @Transactional
    public InvoiceData convert(LoggedInUser user, String uuid) {
        Invoice pf = load(user, uuid);
        if (!pf.isProformaInvoice()) throw new IllegalArgumentException("Only a proforma invoice can be converted.");
        if (InvoiceStatus.DRAFT.equals(pf.getStatus())) throw new IllegalArgumentException("Issue the proforma before converting it.");
        if (InvoiceStatus.CONVERTED.equals(pf.getStatus())) {
            throw new IllegalArgumentException("This proforma is already converted to an invoice.");
        }
        if (InvoiceStatus.CANCELLED.equals(pf.getStatus())) throw new IllegalArgumentException("A cancelled proforma can't be converted.");
        Company company = company(user);
        checkModule(company);
        if (!pf.getLrIds().isEmpty() && !repository.findActiveByLrIds(pf.getLrIds()).isEmpty()) {
            throw new IllegalArgumentException("Some LRs on this proforma are already on another invoice.");
        }
        Invoice inv = blank(company);
        inv.setUuid(UUID.randomUUID().toString());
        inv.setCreatedBy(user.getStaffId());
        inv.setCreatedAt(LocalDateTime.now());
        inv.setProforma(false);
        inv.setProformaId(pf.getInvoiceId());
        inv.setSourceType(pf.getSourceType());
        inv.setQuotationId(pf.getQuotationId());
        inv.setShiftingId(pf.getShiftingId());
        inv.setBranchId(pf.getBranchId());
        inv.setCustomerId(pf.getCustomerId());
        inv.setBillTo(Parties.copy(pf.getBillTo()));
        inv.setFromCity(pf.getFromCity());
        inv.setFromStateCode(pf.getFromStateCode());
        inv.setToCity(pf.getToCity());
        inv.setToStateCode(pf.getToStateCode());
        inv.setDeclaredValue(pf.getDeclaredValue());
        inv.setGstPayer(pf.getGstPayer());
        inv.setGstMode(pf.getGstMode());
        inv.setCommonGstRate(pf.getCommonGstRate());
        inv.setDiscountPercent(pf.getDiscountPercent());
        inv.setDiscountAmount(pf.getDiscountAmount());
        inv.setTerms(pf.getTerms());
        inv.setNotes(pf.getNotes());
        inv.getLrIds().addAll(pf.getLrIds());
        List<InvoiceLine> lines = new ArrayList<>();
        for (InvoiceLine l : pf.getLines()) {
            InvoiceLine c = new InvoiceLine();
            c.setChargeCode(l.getChargeCode());
            c.setDescription(l.getDescription());
            c.setSacCode(l.getSacCode());
            c.setRateBasis(l.getRateBasis());
            c.setQuantity(l.getQuantity());
            c.setRate(l.getRate());
            c.setGstRate(l.getGstRate());
            c.setGstApplicable(l.getGstApplicable());
            c.setLrId(l.getLrId());
            lines.add(c);
        }
        inv.replaceLines(lines);
        calc(inv, company);
        inv.setUpdatedAt(LocalDateTime.now());
        Invoice saved = repository.save(inv);
        pf.setStatus(InvoiceStatus.CONVERTED);
        pf.setConvertedInvoiceId(saved.getInvoiceId());
        pf.setUpdatedAt(LocalDateTime.now());
        repository.save(pf);
        if (links != null) {
            links.link(company.getCompanyId(), com.cargosetu.links.DocType.PROFORMA, pf.getInvoiceId(),
                    com.cargosetu.links.DocType.INVOICE, saved.getInvoiceId());
            if (saved.getQuotationId() != null) {
                links.link(company.getCompanyId(), com.cargosetu.links.DocType.QUOTATION, saved.getQuotationId(),
                        com.cargosetu.links.DocType.INVOICE, saved.getInvoiceId());
            }
        }
        return toData(saved);
    }

    /** Edits a draft. An issued invoice is never edited; it is cancelled or corrected with a note. */
    @Transactional
    public InvoiceData update(LoggedInUser user, String uuid, InvoiceData data) {
        Invoice inv = load(user, uuid);
        requireDraft(inv, "edit");
        Company company = company(user);
        inv.setDocKind(docKind(company));
        apply(data, inv, company, user, inv.getInvoiceId(), true);
        calc(inv, company);
        inv.setUpdatedAt(LocalDateTime.now());
        return toData(repository.save(inv));
    }

    /** Deletes a draft. Issued invoices keep their number and can only be cancelled. */
    @Transactional
    public void delete(LoggedInUser user, String uuid) {
        Invoice inv = load(user, uuid);
        requireDraft(inv, "be deleted");
        repository.delete(inv);
    }

    /**
     * Gives the draft its number and locks it. Returns the draft with {@code warnings} and does
     * nothing else when the customer would go over their credit limit or has overdue invoices,
     * unless {@code confirm} is true. Unused advances of the customer are applied after Issue.
     */
    @Transactional
    public InvoiceData issue(LoggedInUser user, String uuid, boolean confirm) {
        Invoice inv = load(user, uuid);
        requireDraft(inv, "be issued");
        Company company = company(user);
        checkModule(company);
        inv.setDocKind(docKind(company));
        calc(inv, company);
        checkReadyToIssue(inv, company);
        if (inv.isProformaInvoice()) {
            // A proforma gets its own number and is never open for payment or advances.
            inv.setInvoiceNo(numberService.nextNumber(company.getCompanyId(), PROFORMA_DOC_TYPE));
            inv.setStatus(InvoiceStatus.PROFORMA);
            inv.setIssuedAt(LocalDateTime.now());
            if (!StringUtils.hasText(inv.getTerms())) inv.setTerms(defaultTerms(company));
            inv.setGtaTaxMode(company.getGtaTaxMode());
            inv.setCompanySnapshot(json(companySnapshot(company)));
            inv.setAmountReceived(BigDecimal.ZERO);
            inv.setAmountCredited(BigDecimal.ZERO);
            inv.setBalanceDue(inv.getGrandTotal());
            inv.setUpdatedAt(LocalDateTime.now());
            return toData(repository.save(inv));
        }

        Customer customer = inv.getCustomerId() == null ? null : customerRepository.findById(inv.getCustomerId()).orElse(null);
        if (!confirm) {
            List<String> warnings = issueWarnings(inv, customer);
            if (!warnings.isEmpty()) {
                InvoiceData d = toData(inv);
                d.setWarnings(warnings);
                return d;
            }
        }
        String no = numberService.nextNumber(company.getCompanyId(), DOC_TYPE);
        if (no.length() > MAX_NUMBER_LENGTH) {
            throw new IllegalArgumentException("Invoice number " + no + " is longer than the 16 characters GST allows. "
                    + "Shorten the invoice prefix in document series settings.");
        }
        inv.setInvoiceNo(no);
        inv.setStatus(InvoiceStatus.ISSUED);
        inv.setIssuedAt(LocalDateTime.now());
        if (inv.getDueDate() == null || inv.getDueDate().isBefore(inv.getInvoiceDate())) {
            inv.setDueDate(inv.getInvoiceDate().plusDays(dueDays(company, customer)));
        }
        if (!StringUtils.hasText(inv.getTerms())) inv.setTerms(defaultTerms(company));
        inv.setGtaTaxMode(company.getGtaTaxMode());
        inv.setCompanySnapshot(json(companySnapshot(company)));
        inv.setAmountReceived(BigDecimal.ZERO);
        inv.setAmountCredited(BigDecimal.ZERO);
        inv.setBalanceDue(inv.getGrandTotal());
        inv.setUpdatedAt(LocalDateTime.now());
        repository.save(inv);
        applyAdvances(inv);
        recompute(inv);
        return toData(repository.save(inv));
    }

    /**
     * Cancels an issued invoice on its issue day when no money has been received against it.
     * The number is kept and the LRs on it can be billed again.
     */
    @Transactional
    public InvoiceData cancel(LoggedInUser user, String uuid, String reason, String note) {
        Invoice inv = load(user, uuid);
        String why = cancelBlocker(inv);
        if (why != null) throw new IllegalArgumentException(why);
        if (!StringUtils.hasText(reason) || !options.isValid(OptionLists.INVOICE_CANCEL_REASON, reason)) {
            throw new IllegalArgumentException("Choose why the invoice is cancelled.");
        }
        if (options.meta(OptionLists.INVOICE_CANCEL_REASON, reason).path("needsNote").asBoolean(false) && !StringUtils.hasText(note)) {
            throw new IllegalArgumentException("Add a note on why the invoice is cancelled.");
        }
        inv.setStatus(InvoiceStatus.CANCELLED);
        inv.setCancelledAt(LocalDateTime.now());
        inv.setCancelReason(reason);
        inv.setCancelNote(trim(note));
        inv.setBalanceDue(BigDecimal.ZERO);
        inv.setUpdatedAt(LocalDateTime.now());
        return toData(repository.save(inv));
    }

    /** Why an invoice can't be cancelled, or null when it can. */
    String cancelBlocker(Invoice inv) {
        if (InvoiceStatus.DRAFT.equals(inv.getStatus())) return "A draft is deleted, not cancelled.";
        if (InvoiceStatus.CANCELLED.equals(inv.getStatus())) return "This invoice is already cancelled.";
        if (InvoiceStatus.CONVERTED.equals(inv.getStatus())) return "This proforma is already converted to an invoice. Cancel the invoice instead.";
        if (inv.isProformaInvoice()) return null;
        if (nz(inv.getAmountReceived()).signum() > 0) {
            return "Money has been received against this invoice. Cancel or move its receipts first.";
        }
        boolean sameDay = options.meta(OptionLists.INVOICE_RULE, "CANCEL_SAME_DAY").path("value").asBoolean(true);
        if (sameDay && inv.getIssuedAt() != null
                && !inv.getIssuedAt().toLocalDate().equals(LocalDate.now())) {
            return "An invoice can be cancelled only on the day it was issued. Correct it with a credit note instead.";
        }
        return null;
    }

    // ── Money ───────────────────────────────────────────────────────

    /**
     * Brings amount received, balance and status up to date from the receipts allocated to the
     * invoice. Only RECEIVED payments count, so a bounced or cancelled receipt reopens the invoice.
     */
    public void recompute(Invoice inv) {
        if (InvoiceStatus.DRAFT.equals(inv.getStatus()) || InvoiceStatus.CANCELLED.equals(inv.getStatus())) return;
        BigDecimal received = BigDecimal.ZERO;
        if (inv.getInvoiceId() != null) {
            for (Payment p : paymentRepository.findByInvoiceId(inv.getInvoiceId())) {
                if (!InvoiceStatus.RECEIPT_RECEIVED.equals(p.getStatus())) continue;
                for (PaymentAllocation a : p.getAllocations()) {
                    if (inv.getInvoiceId().equals(a.getInvoiceId())) received = received.add(a.getAmount());
                }
            }
        }
        inv.setAmountReceived(received);
        BigDecimal balance = nz(inv.getGrandTotal()).subtract(received).subtract(nz(inv.getAmountCredited()));
        inv.setBalanceDue(balance.max(BigDecimal.ZERO));
        if (balance.signum() <= 0) inv.setStatus(InvoiceStatus.PAID);
        else if (received.signum() > 0) inv.setStatus(InvoiceStatus.PARTLY_PAID);
        else inv.setStatus(InvoiceStatus.ISSUED);
    }

    /** Uses the customer's unallocated receipts (advances), oldest first, on a newly issued invoice. */
    private void applyAdvances(Invoice inv) {
        if (inv.getCustomerId() == null) return;
        BigDecimal left = nz(inv.getGrandTotal());
        for (Payment p : paymentRepository.findReceivedForCustomer(inv.getCompanyId(), inv.getCustomerId())) {
            if (left.signum() <= 0) break;
            BigDecimal free = p.unallocated();
            if (free.signum() <= 0) continue;
            BigDecimal use = free.min(left);
            p.addAllocation(inv.getInvoiceId(), use);
            p.setUpdatedAt(LocalDateTime.now());
            paymentRepository.save(p);
            left = left.subtract(use);
        }
    }

    /** The customer's money not yet allocated to an invoice. */
    BigDecimal advanceAvailable(Integer companyId, Long customerId) {
        if (customerId == null) return BigDecimal.ZERO;
        BigDecimal sum = BigDecimal.ZERO;
        for (Payment p : paymentRepository.findReceivedForCustomer(companyId, customerId)) {
            BigDecimal free = p.unallocated();
            if (free.signum() > 0) sum = sum.add(free);
        }
        return sum;
    }

    private List<String> issueWarnings(Invoice inv, Customer customer) {
        List<String> w = new ArrayList<>();
        if (customer == null) return w;
        BigDecimal outstanding = BigDecimal.ZERO;
        long overdue = 0;
        LocalDate today = today();
        for (Invoice o : repository.findOpenForCustomer(inv.getCompanyId(), customer.getCustomerId())) {
            outstanding = outstanding.add(nz(o.getBalanceDue()));
            if (o.getDueDate() != null && o.getDueDate().isBefore(today)) overdue++;
        }
        if (overdue > 0) {
            String who = StringUtils.hasText(customer.getDisplayName()) ? customer.getDisplayName() : "This customer";
            w.add(who + " has " + overdue + (overdue == 1 ? " overdue invoice" : " overdue invoices")
                    + " (Rs " + money(outstanding).toPlainString() + " outstanding).");
        }
        if (customer.getCreditLimit() != null && customer.getCreditLimit() > 0) {
            BigDecimal limit = BigDecimal.valueOf(customer.getCreditLimit());
            BigDecimal after = outstanding.add(nz(inv.getGrandTotal())).subtract(advanceAvailable(inv.getCompanyId(), customer.getCustomerId()));
            if (after.compareTo(limit) > 0) {
                w.add("This invoice takes the customer to Rs " + money(after).toPlainString()
                        + " owed, over their credit limit of Rs " + money(limit).toPlainString() + ".");
            }
        }
        return w;
    }

    // ── Checks ──────────────────────────────────────────────────────

    /** What a tax invoice must carry before it is issued (rule 46). */
    private void checkReadyToIssue(Invoice inv, Company company) {
        if (inv.getLines().isEmpty()) throw new IllegalArgumentException("Add at least one charge.");
        if (nz(inv.getGrandTotal()).signum() <= 0) throw new IllegalArgumentException("The invoice total must be more than zero.");
        if (inv.getInvoiceDate() == null) throw new IllegalArgumentException("Choose the invoice date.");
        if (inv.getInvoiceDate().isAfter(today())) throw new IllegalArgumentException("The invoice date can't be in the future.");
        if (!StringUtils.hasText(inv.getBillTo().getName())) throw new IllegalArgumentException("Add who the invoice is for.");
        if (!InvoiceStatus.KIND_TAX_INVOICE.equals(inv.getDocKind())) return;
        if (!StringUtils.hasText(company.getGstNumber())) throw new IllegalArgumentException("Add your company GSTIN in the company profile first.");
        if (!StringUtils.hasText(company.getStateCode())) throw new IllegalArgumentException("Add your company state in the company profile first.");
        if (!StringUtils.hasText(company.getAddress())) throw new IllegalArgumentException("Add your company address in the company profile first.");
        if (!StringUtils.hasText(inv.getPlaceOfSupply())) {
            throw new IllegalArgumentException("Add the customer's state or the origin state, so the place of supply is known.");
        }
        int digits = StringUtils.hasText(company.getAatoBand())
                ? options.meta(OptionLists.AATO_BAND, company.getAatoBand()).path("sacDigits").asInt(4) : 4;
        int n = 0;
        for (InvoiceLine l : inv.getLines()) {
            n++;
            if (Boolean.FALSE.equals(l.getGstApplicable())) continue;
            if (!StringUtils.hasText(l.getSacCode())) throw new IllegalArgumentException("Line " + n + " needs a SAC code.");
            if (l.getSacCode().length() < digits) {
                throw new IllegalArgumentException("SAC on line " + n + " needs at least " + digits + " digits for your turnover.");
            }
        }
    }

    private void requireDraft(Invoice inv, String action) {
        if (!InvoiceStatus.DRAFT.equals(inv.getStatus())) {
            throw new IllegalArgumentException("An issued invoice can't " + action + ".");
        }
    }

    // ── Mapping in ──────────────────────────────────────────────────

    /**
     * Copies what the app sent onto the invoice. {@code editingId} is the invoice being edited, so
     * its own LRs don't count as billed elsewhere. {@code saving} also requires at least one line.
     */
    private void apply(InvoiceData d, Invoice inv, Company company, LoggedInUser user, Long editingId, boolean saving) {
        Integer companyId = company.getCompanyId();
        inv.setInvoiceDate(d.getInvoiceDate() != null ? d.getInvoiceDate() : today());
        inv.setDueDate(d.getDueDate());
        if (inv.getDueDate() != null && inv.getDueDate().isBefore(inv.getInvoiceDate())) {
            throw new IllegalArgumentException("The due date can't be before the invoice date.");
        }
        String source = StringUtils.hasText(d.getSourceType()) ? d.getSourceType() : InvoiceStatus.SOURCE_MANUAL;
        checkOption(OptionLists.INVOICE_SOURCE, source, "invoice source");
        inv.setSourceType(source);
        inv.setBranchId(d.getBranchId());

        inv.setQuotationId(null);
        if (StringUtils.hasText(d.getQuotationUuid())) {
            inv.setQuotationId(quotation(user, d.getQuotationUuid()).getQuotationId());
        } else if (d.getQuotationId() != null) {
            Quotation q = quotationRepository.findById(d.getQuotationId())
                    .filter(x -> Objects.equals(x.getCompanyId(), companyId))
                    .orElseThrow(() -> new IllegalArgumentException("Quotation not found"));
            inv.setQuotationId(q.getQuotationId());
        }
        inv.setShiftingId(d.getShiftingId() == null ? null : shifting(user, d.getShiftingId()).getShiftingId());

        List<LorryReceipt> lrs = d.getLrUuids() == null || d.getLrUuids().isEmpty() ? List.of()
                : billableLrs(user, d.getLrUuids(), editingId);
        inv.getLrIds().clear();
        for (LorryReceipt lr : lrs) inv.getLrIds().add(lr.getLrId());
        inv.setGstPayer(lrs.isEmpty() ? null : gstPayer(lrs));

        Long customerId = d.getCustomerId() != null ? d.getCustomerId() : (d.getBillTo() == null ? null : d.getBillTo().getCustomerId());
        if (customerId != null) customer(companyId, customerId);
        inv.setCustomerId(customerId);
        LrParty in = d.getBillTo() == null ? new LrParty() : d.getBillTo();
        if (in.getCustomerId() == null && customerId != null) {
            LrParty copy = Parties.copy(in);
            copy.setCustomerId(customerId);
            in = copy;
        }
        inv.setBillTo(party(in, companyId));

        inv.setFromCity(trim(d.getFromCity()));
        inv.setFromStateCode(stateCode(d.getFromStateCode(), "origin state"));
        inv.setToCity(trim(d.getToCity()));
        inv.setToStateCode(stateCode(d.getToStateCode(), "destination state"));
        inv.setDeclaredValue(nonNegative(d.getDeclaredValue(), "Declared value"));

        String gstMode = StringUtils.hasText(d.getGstMode()) ? d.getGstMode() : options.defaultCode(OptionLists.GST_MODE);
        if (gstMode != null) checkOption(OptionLists.GST_MODE, gstMode, "GST mode");
        inv.setGstMode(gstMode);
        inv.setCommonGstRate(null);
        if (tax.isCommonGst(gstMode)) {
            BigDecimal rate = d.getCommonGstRate() != null ? d.getCommonGstRate()
                    : new BigDecimal(Optional.ofNullable(options.defaultCode(OptionLists.GST_RATE)).orElse("0"));
            checkGstRate(rate, null);
            inv.setCommonGstRate(rate);
        }
        BigDecimal pct = nonNegative(d.getDiscountPercent(), "Discount");
        if (pct != null && pct.compareTo(BigDecimal.valueOf(100)) > 0) throw new IllegalArgumentException("Discount can't be more than 100%.");
        inv.setDiscountPercent(pct != null && pct.signum() > 0 ? pct : null);
        inv.setDiscountAmount(inv.getDiscountPercent() == null ? nonNegative(d.getDiscountAmount(), "Discount") : null);
        inv.setTerms(trim(d.getTerms()));
        inv.setNotes(trim(d.getNotes()));
        if (inv.getNotes() != null && inv.getNotes().length() > 1000) throw new IllegalArgumentException("Notes are too long.");
        inv.setTemplateId(d.getTemplateId());

        List<InvoiceLine> lines = new ArrayList<>();
        int order = 0;
        for (InvoiceLineData ld : d.getLines() == null ? List.<InvoiceLineData>of() : d.getLines()) {
            order++;
            lines.add(line(ld, order, company, inv.getLrIds()));
        }
        if (saving && lines.isEmpty()) throw new IllegalArgumentException("Add at least one charge.");
        if (lines.size() > 200) throw new IllegalArgumentException("An invoice can have at most 200 lines.");
        inv.replaceLines(lines);
    }

    private InvoiceLine line(InvoiceLineData d, int order, Company company, Set<Long> lrIds) {
        InvoiceLine l = new InvoiceLine();
        String code = trim(d.getChargeCode());
        CompanyChargeHead head = null;
        if (code != null) {
            OptionItem option = options.find(OptionLists.CHARGE_HEAD, code)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown charge " + d.getChargeCode()));
            head = head(company, option.getCode());
            if (!StringUtils.hasText(d.getDescription())) {
                l.setDescription(head != null && StringUtils.hasText(head.getLabel()) ? head.getLabel() : option.getLabel());
            }
        }
        l.setChargeCode(code);
        if (l.getDescription() == null) {
            if (!StringUtils.hasText(d.getDescription())) throw new IllegalArgumentException("Line " + order + " needs a description.");
            l.setDescription(d.getDescription().trim());
        }
        if (l.getDescription().length() > 300) throw new IllegalArgumentException("Line " + order + " description is too long.");
        String sac = d.getSacCode() != null ? d.getSacCode().trim() : (head != null ? head.getSacCode() : null);
        if (StringUtils.hasText(sac) && !sac.matches("\\d{4,8}")) throw new IllegalArgumentException("SAC on line " + order + " must be 4 to 8 digits.");
        l.setSacCode(StringUtils.hasText(sac) ? sac : null);
        String basis = StringUtils.hasText(d.getRateBasis()) ? d.getRateBasis() : (head != null ? head.getRateBasis() : null);
        if (basis == null) basis = options.defaultCode(OptionLists.RATE_BASIS);
        if (basis != null && !options.isValid(OptionLists.RATE_BASIS, basis)) throw new IllegalArgumentException("Unknown rate basis " + basis);
        l.setRateBasis(basis);
        l.setQuantity(nonNegative(d.getQuantity(), "Quantity on line " + order));
        l.setRate(nonNegative(d.getRate() != null ? d.getRate() : BigDecimal.ZERO, "Rate on line " + order));
        BigDecimal gst = d.getGstRate() != null ? d.getGstRate() : (head != null ? head.getGstRate() : null);
        if (gst == null) gst = new BigDecimal(Optional.ofNullable(options.defaultCode(OptionLists.GST_RATE)).orElse("0"));
        checkGstRate(gst, order);
        l.setGstRate(gst);
        l.setGstApplicable(d.getGstApplicable() == null || d.getGstApplicable());
        if (d.getLrId() != null) {
            if (!lrIds.contains(d.getLrId())) throw new IllegalArgumentException("Line " + order + " bills an LR that is not on this invoice.");
            l.setLrId(d.getLrId());
        }
        return l;
    }

    private void checkGstRate(BigDecimal rate, Integer line) {
        if (!options.isValid(OptionLists.GST_RATE, rate.stripTrailingZeros().toPlainString())) {
            throw new IllegalArgumentException("GST rate " + rate.stripTrailingZeros().toPlainString() + "%"
                    + (line == null ? "" : " on line " + line) + " is not allowed.");
        }
    }

    /** The billed party: a picked customer fills any blank printed field; GSTIN and state are checked. */
    private LrParty party(LrParty in, Integer companyId) {
        LrParty p = new LrParty();
        if (in.getCustomerId() != null) {
            LrParty c = Parties.fromCustomer(customer(companyId, in.getCustomerId()));
            p.setCustomerId(in.getCustomerId());
            p.setName(firstText(in.getName(), c.getName()));
            p.setAddress(firstText(in.getAddress(), c.getAddress()));
            p.setCity(firstText(in.getCity(), c.getCity()));
            p.setStateCode(firstText(in.getStateCode(), c.getStateCode()));
            p.setPincode(firstText(in.getPincode(), c.getPincode()));
            p.setGstin(firstText(in.getGstin(), c.getGstin()));
            p.setPhone(firstText(in.getPhone(), c.getPhone()));
        } else {
            p.setName(trim(in.getName()));
            p.setAddress(trim(in.getAddress()));
            p.setCity(trim(in.getCity()));
            p.setStateCode(trim(in.getStateCode()));
            p.setPincode(trim(in.getPincode()));
            p.setGstin(trim(in.getGstin()));
            p.setPhone(trim(in.getPhone()));
        }
        if (p.getGstin() != null) {
            p.setGstin(p.getGstin().toUpperCase().replaceAll("\\s", ""));
            if (!GSTIN.matcher(p.getGstin()).matches()) throw new IllegalArgumentException("Customer GSTIN is not valid.");
            if (p.getStateCode() == null) p.setStateCode(options.stateCodeFromGstin(p.getGstin()));
        }
        p.setStateCode(stateCode(p.getStateCode(), "customer state"));
        if (p.getPincode() != null && !p.getPincode().matches("\\d{6}")) throw new IllegalArgumentException("Customer pincode must have 6 digits.");
        if (p.getName() != null && p.getName().length() > 200) throw new IllegalArgumentException("Customer name is too long.");
        return p;
    }

    /**
     * LRs that can go on an invoice: booked, in transit or delivered, of this company, on no other
     * invoice that is not cancelled, and all billed to the same party.
     */
    private List<LorryReceipt> billableLrs(LoggedInUser user, List<String> uuids, Long editingId) {
        List<LorryReceipt> lrs = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String uuid : uuids) {
            if (!StringUtils.hasText(uuid) || !seen.add(uuid)) continue;
            LorryReceipt lr = lrRepository.findByUuidAndIsDeleteFalse(uuid)
                    .filter(x -> Objects.equals(x.getCompanyId(), user.getCompanyId()))
                    .orElseThrow(() -> new IllegalArgumentException("LR not found"));
            if (!BILLABLE_LR.contains(lr.getStatus())) {
                throw new IllegalArgumentException("LR " + lrNo(lr) + " is not booked, so it can't be billed.");
            }
            lrs.add(lr);
        }
        if (lrs.isEmpty()) throw new IllegalArgumentException("Choose at least one LR.");
        if (lrs.size() > 200) throw new IllegalArgumentException("An invoice can bill at most 200 LRs.");
        List<Long> ids = lrs.stream().map(LorryReceipt::getLrId).toList();
        for (Invoice other : repository.findActiveByLrIds(ids)) {
            if (editingId != null && editingId.equals(other.getInvoiceId())) continue;
            for (LorryReceipt lr : lrs) {
                if (other.getLrIds().contains(lr.getLrId())) {
                    throw new IllegalArgumentException("LR " + lrNo(lr) + " is already on invoice " + displayNo(other) + ".");
                }
            }
        }
        LrParty first = lrs.get(0).payer();
        for (LorryReceipt lr : lrs) {
            if (!samePayer(first, lr.payer())) {
                throw new IllegalArgumentException("LR " + lrNo(lr) + " is billed to " + Optional.ofNullable(lr.payer().getName()).orElse("someone else")
                        + ". Put LRs of one billing party on an invoice.");
            }
        }
        return lrs;
    }

    private static boolean samePayer(LrParty a, LrParty b) {
        if (a.getCustomerId() != null && b.getCustomerId() != null) return a.getCustomerId().equals(b.getCustomerId());
        return Objects.equals(lower(a.getName()), lower(b.getName())) && Objects.equals(lower(a.getGstin()), lower(b.getGstin()));
    }

    // ── Tax ─────────────────────────────────────────────────────────

    /** Works out amounts and GST. A transporter who pays GST on the LRs charges it forward. */
    void calc(Invoice inv, Company company) {
        QuotationTaxService.TaxContext ctx = tax.context(company, inv.getBillTo().getGstin(),
                inv.getBillTo().getStateCode(), inv.getFromStateCode());
        if ("TRANSPORTER".equals(inv.getGstPayer())) ctx = ctx.withoutReverseCharge();
        tax.calculate(inv, ctx);
        if (InvoiceStatus.isNonTax(inv.getDocKind())) inv.setTaxMode("NONE");
        inv.setReverseCharge(nz(inv.getRcmTax()).signum() > 0);
        if (InvoiceStatus.DRAFT.equals(inv.getStatus())) {
            inv.setBalanceDue(inv.getGrandTotal());
        }
    }

    // ── Mapping out ─────────────────────────────────────────────────

    InvoiceData toData(Invoice inv) {
        InvoiceData d = new InvoiceData();
        d.setInvoiceId(inv.getInvoiceId());
        d.setUuid(inv.getUuid());
        d.setDocKind(inv.getDocKind());
        d.setDocKindLabel(inv.isProformaInvoice() ? label(OptionLists.DOCUMENT_TYPE, PROFORMA_DOC_TYPE)
                : label(OptionLists.INVOICE_KIND, inv.getDocKind()));
        d.setProforma(inv.isProformaInvoice());
        if (inv.getProformaId() != null) repository.findById(inv.getProformaId()).ifPresent(p -> {
            d.setProformaUuid(p.getUuid());
            d.setProformaNo(p.getInvoiceNo());
        });
        if (inv.getConvertedInvoiceId() != null) repository.findById(inv.getConvertedInvoiceId()).ifPresent(c -> {
            d.setConvertedInvoiceUuid(c.getUuid());
            d.setConvertedInvoiceNo(displayNo(c));
        });
        d.setInvoiceNo(inv.getInvoiceNo());
        d.setDisplayNo(displayNo(inv));
        d.setInvoiceDate(inv.getInvoiceDate());
        d.setDueDate(inv.getDueDate());
        d.setStatus(inv.getStatus());
        d.setStatusLabel(label(OptionLists.INVOICE_STATUS, inv.getStatus()));
        String pay = paymentStatus(inv);
        d.setPaymentStatus(pay);
        d.setPaymentStatusLabel(label(OptionLists.PAYMENT_STATUS, pay));
        if (InvoiceStatus.PAY_OVERDUE.equals(pay)) d.setOverdueDays(ChronoUnit.DAYS.between(inv.getDueDate(), today()));
        d.setBranchId(inv.getBranchId());
        d.setSourceType(inv.getSourceType());
        d.setQuotationId(inv.getQuotationId());
        if (inv.getQuotationId() != null) {
            quotationRepository.findById(inv.getQuotationId()).ifPresent(q -> {
                d.setQuotationUuid(q.getUuid());
                d.setQuotationNo(q.getQuotationNo());
            });
        }
        d.setShiftingId(inv.getShiftingId());
        if (!inv.getLrIds().isEmpty()) {
            List<LorryReceipt> lrs = lrRepository.findByLrIdIn(inv.getLrIds());
            lrs.sort(Comparator.comparing(LorryReceipt::getLrDate, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparing(LorryReceipt::getLrId));
            for (LorryReceipt lr : lrs) {
                d.getLrUuids().add(lr.getUuid());
                InvoiceData.LrRef r = new InvoiceData.LrRef();
                r.setLrId(lr.getLrId());
                r.setUuid(lr.getUuid());
                r.setLrNo(lr.getLrNo());
                r.setLrDate(lr.getLrDate());
                r.setFromCity(lr.getFromCity());
                r.setToCity(lr.getToCity());
                r.setFreightTotal(lr.getFreightTotal());
                d.getLrs().add(r);
            }
        }
        d.setCustomerId(inv.getCustomerId());
        d.setBillTo(Parties.copy(inv.getBillTo()));
        d.setFromCity(inv.getFromCity());
        d.setFromStateCode(inv.getFromStateCode());
        d.setToCity(inv.getToCity());
        d.setToStateCode(inv.getToStateCode());
        d.setDeclaredValue(inv.getDeclaredValue());
        d.setGstPayer(inv.getGstPayer());
        d.setPlaceOfSupply(inv.getPlaceOfSupply());
        d.setPlaceOfSupplyName(placeOfSupplyName(inv.getPlaceOfSupply()));
        d.setTaxMode(inv.getTaxMode());
        d.setReverseCharge(inv.getReverseCharge());
        d.setGstMode(inv.getGstMode());
        d.setCommonGstRate(inv.getCommonGstRate());
        for (InvoiceLine l : inv.getLines()) {
            InvoiceLineData ld = new InvoiceLineData();
            ld.setLineId(l.getLineId());
            ld.setChargeCode(l.getChargeCode());
            ld.setDescription(l.getDescription());
            ld.setSacCode(l.getSacCode());
            ld.setRateBasis(l.getRateBasis());
            ld.setQuantity(l.getQuantity());
            ld.setRate(l.getRate());
            ld.setGstRate(l.getGstRate());
            ld.setGstApplicable(l.getGstApplicable());
            ld.setLrId(l.getLrId());
            ld.setAmount(l.getAmount());
            ld.setDiscount(l.getDiscount());
            ld.setTaxableValue(l.getTaxableValue());
            ld.setCgst(l.getCgst());
            ld.setSgst(l.getSgst());
            ld.setIgst(l.getIgst());
            ld.setReverseCharge(l.getReverseCharge());
            d.getLines().add(ld);
        }
        d.setSubtotal(inv.getSubtotal());
        d.setDiscountPercent(inv.getDiscountPercent());
        d.setDiscountAmount(inv.getDiscountAmount());
        d.setTaxableTotal(inv.getTaxableTotal());
        d.setCgst(inv.getCgst());
        d.setSgst(inv.getSgst());
        d.setIgst(inv.getIgst());
        d.setRcmTax(inv.getRcmTax());
        d.setRoundOff(inv.getRoundOff());
        d.setGrandTotal(inv.getGrandTotal());
        d.setAmountReceived(inv.getAmountReceived());
        d.setAmountCredited(inv.getAmountCredited());
        d.setBalanceDue(inv.getBalanceDue());
        if (InvoiceStatus.DRAFT.equals(inv.getStatus()) && inv.getCustomerId() != null) {
            d.setAdvanceAvailable(advanceAvailable(inv.getCompanyId(), inv.getCustomerId()));
        }
        d.setTerms(inv.getTerms());
        d.setNotes(inv.getNotes());
        d.setTemplateId(inv.getTemplateId());
        d.setIrn(inv.getIrn());
        d.setEinvoiceStatus(inv.getEinvoiceStatus());
        d.setIssuedAt(inv.getIssuedAt());
        d.setCancelledAt(inv.getCancelledAt());
        d.setCancelReason(inv.getCancelReason());
        d.setCancelNote(inv.getCancelNote());
        d.setCanCancel(inv.getInvoiceId() != null && cancelBlocker(inv) == null);
        if (inv.getInvoiceId() != null && !InvoiceStatus.DRAFT.equals(inv.getStatus())) {
            for (Payment p : paymentRepository.findByInvoiceId(inv.getInvoiceId())) {
                BigDecimal amount = BigDecimal.ZERO;
                for (PaymentAllocation a : p.getAllocations()) {
                    if (inv.getInvoiceId().equals(a.getInvoiceId())) amount = amount.add(a.getAmount());
                }
                InvoiceData.PaymentRef r = new InvoiceData.PaymentRef();
                r.setUuid(p.getUuid());
                r.setReceiptNo(p.getReceiptNo());
                r.setReceiptDate(p.getReceiptDate());
                r.setMode(p.getMode());
                r.setModeLabel(label(OptionLists.PAYMENT_MODE, p.getMode()));
                r.setStatus(p.getStatus());
                r.setAmount(amount);
                d.getPayments().add(r);
            }
        }
        d.setCreatedAt(inv.getCreatedAt());
        d.setUpdatedAt(inv.getUpdatedAt());
        return d;
    }

    /** UNPAID, PARTLY_PAID, PAID or OVERDUE; null for drafts and cancelled invoices. */
    String paymentStatus(Invoice inv) {
        if (InvoiceStatus.PAID.equals(inv.getStatus())) return InvoiceStatus.PAY_PAID;
        if (!InvoiceStatus.isOpen(inv.getStatus())) return null;
        if (inv.getDueDate() != null && inv.getDueDate().isBefore(today())) return InvoiceStatus.PAY_OVERDUE;
        return InvoiceStatus.PARTLY_PAID.equals(inv.getStatus()) ? InvoiceStatus.PAY_PARTLY_PAID : InvoiceStatus.PAY_UNPAID;
    }

    // ── PDF ─────────────────────────────────────────────────────────

    /** Keys of the invoice map read by the built-in invoice templates (and likely custom ones). */
    static final List<String> TEMPLATE_KEYS = List.of("amountReceived", "balanceDue", "cgst", "sgst", "igst", "rcmTax",
            "compositionNote", "rcmNote", "declaredValue", "discountAmount", "discountPercent", "dueDate", "fromCity", "toCity",
            "irn", "ackNo", "ackDate", "lrs", "notes", "terms", "placeOfSupplyName", "quotationNo", "roundOff", "subtotal",
            "taxMode", "taxableTotal", "grandTotal", "invoiceNo", "cancelReason", "cancelNote");

    /**
     * Variables the invoice templates read: invoice, lines, taxSummary, billTo, lrs (annexure for a
     * bill of several LRs), copies (one page set each) and a UPI QR for the balance.
     * {@code copyCodes} picks INVOICE_COPY codes; empty means the list's default copies.
     */
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Map<String, Object> templateVariables(Invoice inv, List<String> copyCodes) {
        InvoiceData d = toData(inv);
        Map<String, Object> m = mapper.convertValue(d, Map.class);
        for (String k : List.of("subtotal", "discountAmount", "discountPercent", "taxableTotal", "cgst", "sgst", "igst",
                "rcmTax", "roundOff", "grandTotal", "amountReceived", "amountCredited", "balanceDue", "declaredValue")) {
            m.put(k, readField(d, k));
        }
        boolean draft = InvoiceStatus.DRAFT.equals(inv.getStatus());
        m.put("displayNo", draft ? "DRAFT" : d.getDisplayNo());
        m.put("invoiceDate", fmt(inv.getInvoiceDate()));
        m.put("dueDate", fmt(inv.getDueDate()));
        m.put("draft", draft);
        m.put("cancelled", InvoiceStatus.CANCELLED.equals(inv.getStatus()));
        m.put("paid", InvoiceStatus.PAID.equals(inv.getStatus()));
        JsonNode kindMeta = options.meta(OptionLists.INVOICE_KIND, inv.getDocKind());
        m.put("title", kindMeta.path("title").asText(InvoiceStatus.KIND_BILL.equals(inv.getDocKind()) ? "BILL"
                : InvoiceStatus.KIND_BILL_OF_SUPPLY.equals(inv.getDocKind()) ? "BILL OF SUPPLY" : "TAX INVOICE"));
        m.put("proforma", inv.isProformaInvoice());
        m.put("proformaNote", null);
        if (inv.isProformaInvoice()) {
            m.put("title", "PROFORMA INVOICE");
            m.put("proformaNote", "This is a proforma invoice, not a tax invoice. A tax invoice will be issued on billing.");
            m.put("paid", false);
        }
        m.put("billOfSupply", InvoiceStatus.isNonTax(inv.getDocKind()));
        m.put("plainBill", InvoiceStatus.KIND_BILL.equals(inv.getDocKind()));
        m.put("fromStateName", options.stateName(inv.getFromStateCode()));
        m.put("toStateName", options.stateName(inv.getToStateCode()));
        m.put("reverseChargeText", Boolean.TRUE.equals(inv.getReverseCharge()) ? "Yes" : "No");
        if (Boolean.TRUE.equals(inv.getReverseCharge())) {
            m.put("rcmNote", "GST of Rs " + money(inv.getRcmTax()).toPlainString()
                    + " on goods transport is payable by the recipient under reverse charge.");
        }
        // Thymeleaf fails on a map key that is missing (the JSON mapper leaves nulls out), so every
        // key the invoice templates read is present, null when empty.
        for (String k : TEMPLATE_KEYS) m.putIfAbsent(k, null);
        Company company = companyRepository.findById(inv.getCompanyId()).orElse(null);
        if (company != null && "COMPOSITION".equals(company.getGstRegType())) {
            m.put("compositionNote", "Composition taxable person, not eligible to collect tax on supplies.");
        }

        Map<String, Object> bill = new HashMap<>();
        LrParty b = inv.getBillTo();
        bill.put("name", b.getName());
        bill.put("address", b.getAddress());
        bill.put("city", b.getCity());
        bill.put("stateName", options.stateName(b.getStateCode()));
        bill.put("stateCode", b.getStateCode());
        bill.put("pincode", b.getPincode());
        bill.put("gstin", b.getGstin());
        bill.put("phone", b.getPhone());

        List<Map<String, Object>> lines = new ArrayList<>();
        Map<BigDecimal, Map<String, Object>> byRate = new TreeMap<>();
        for (InvoiceLine l : inv.getLines()) {
            Map<String, Object> row = new HashMap<>();
            row.put("description", l.getDescription());
            row.put("sacCode", l.getSacCode());
            row.put("quantityText", quantityText(l));
            boolean pct = tax.isPercentOfDeclared(l);
            row.put("rateText", pct && l.getRate() != null ? l.getRate().stripTrailingZeros().toPlainString() + "%" : null);
            row.put("rate", l.getRate());
            row.put("amount", l.getAmount());
            row.put("taxableValue", l.getTaxableValue());
            row.put("gstRate", l.getGstRate() == null ? null : l.getGstRate().stripTrailingZeros().toPlainString());
            row.put("gstApplicable", !Boolean.FALSE.equals(l.getGstApplicable()));
            row.put("reverseCharge", Boolean.TRUE.equals(l.getReverseCharge()));
            lines.add(row);
            if (!Boolean.FALSE.equals(l.getGstApplicable()) && l.getGstRate() != null && !"NONE".equals(inv.getTaxMode())) {
                Map<String, Object> s = byRate.computeIfAbsent(l.getGstRate().stripTrailingZeros(), r -> {
                    Map<String, Object> x = new HashMap<>();
                    x.put("rate", r.toPlainString());
                    x.put("taxable", BigDecimal.ZERO);
                    x.put("cgst", BigDecimal.ZERO);
                    x.put("sgst", BigDecimal.ZERO);
                    x.put("igst", BigDecimal.ZERO);
                    x.put("rcm", BigDecimal.ZERO);
                    x.put("sac", new LinkedHashSet<String>());
                    return x;
                });
                s.put("taxable", ((BigDecimal) s.get("taxable")).add(nz(l.getTaxableValue())));
                s.put("cgst", ((BigDecimal) s.get("cgst")).add(nz(l.getCgst())));
                s.put("sgst", ((BigDecimal) s.get("sgst")).add(nz(l.getSgst())));
                s.put("igst", ((BigDecimal) s.get("igst")).add(nz(l.getIgst())));
                if (Boolean.TRUE.equals(l.getReverseCharge())) {
                    BigDecimal t = nz(l.getTaxableValue()).multiply(nz(l.getGstRate())).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
                    s.put("rcm", ((BigDecimal) s.get("rcm")).add(t));
                }
                if (l.getSacCode() != null) ((Set<String>) s.get("sac")).add(l.getSacCode());
            }
        }
        List<Map<String, Object>> taxSummary = new ArrayList<>();
        for (Map<String, Object> s : byRate.values()) {
            s.put("sac", String.join(", ", (Set<String>) s.get("sac")));
            taxSummary.add(s);
        }

        List<Map<String, Object>> lrs = new ArrayList<>();
        if (inv.getLrIds().size() > 1) {
            for (InvoiceData.LrRef r : d.getLrs()) {
                LorryReceipt lr = lrRepository.findById(r.getLrId()).orElse(null);
                if (lr == null) continue;
                Map<String, Object> row = new HashMap<>();
                row.put("lrNo", lr.getLrNo());
                row.put("lrDate", fmt(lr.getLrDate()));
                row.put("route", (lr.getFromCity() == null ? "" : lr.getFromCity()) + " - " + (lr.getToCity() == null ? "" : lr.getToCity()));
                row.put("vehicleNo", lr.getVehicleNo());
                row.put("packages", lr.getTotalPackages());
                row.put("weight", lr.getTotalChargedWeight() != null ? lr.getTotalChargedWeight() : lr.getTotalActualWeight());
                row.put("freight", lr.getFreightTotal());
                lrs.add(row);
            }
        }

        List<Map<String, Object>> copies = new ArrayList<>();
        for (OptionItem o : options.list(OptionLists.INVOICE_COPY)) {
            boolean wanted = copyCodes == null || copyCodes.isEmpty() ? Boolean.TRUE.equals(o.getIsDefault()) : copyCodes.contains(o.getCode());
            if (!wanted) continue;
            Map<String, Object> c = new HashMap<>();
            c.put("code", o.getCode());
            c.put("label", o.getLabel());
            c.put("color", OptionListService.parseMeta(o).path("color").asText("#444444"));
            copies.add(c);
        }
        if (copies.isEmpty()) copies.add(Map.of("code", "ORIGINAL", "label", "Original for recipient", "color", "#444444"));

        String upiQr = null;
        if (company != null && StringUtils.hasText(company.getUpiId()) && !InvoiceStatus.CANCELLED.equals(inv.getStatus())
                && nz(inv.getBalanceDue()).signum() > 0 && !StringUtils.hasText(inv.getSignedQr())) {
            upiQr = QrCodes.pngBase64(upiLink(company, inv), 240);
        }

        Map<String, Object> vars = new HashMap<>();
        vars.put("invoice", m);
        vars.put("billTo", bill);
        vars.put("lines", lines);
        vars.put("taxSummary", taxSummary);
        vars.put("lrs", lrs);
        vars.put("copies", copies);
        vars.put("upiQrBase64", upiQr);
        vars.put("einvoiceQrBase64", StringUtils.hasText(inv.getSignedQr()) ? QrCodes.pngBase64(inv.getSignedQr(), 300) : null);
        return vars;
    }

    /**
     * Variables for the freight bill (G4b): the invoice variables plus one row per LR with its parties,
     * packages, weight and the amount billed for it, and the charges not tied to an LR.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> freightBillVariables(Invoice inv) {
        if (inv.getLrIds().isEmpty()) throw new IllegalArgumentException("A freight bill lists LRs; this invoice has none. Use the invoice PDF.");
        Map<String, Object> vars = new HashMap<>(templateVariables(inv, List.of()));
        Map<Long, BigDecimal> billed = new HashMap<>();
        List<Map<String, Object>> other = new ArrayList<>();
        for (InvoiceLine l : inv.getLines()) {
            BigDecimal value = l.getTaxableValue() != null ? l.getTaxableValue() : nz(l.getAmount());
            if (l.getLrId() != null) {
                billed.merge(l.getLrId(), value, BigDecimal::add);
            } else {
                Map<String, Object> o = new HashMap<>();
                o.put("description", l.getDescription());
                o.put("amount", value);
                other.add(o);
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal totalBilled = BigDecimal.ZERO;
        int packages = 0;
        BigDecimal weight = BigDecimal.ZERO;
        int serial = 0;
        for (LorryReceipt lr : lrRepository.findByLrIdIn(inv.getLrIds()).stream()
                .sorted(Comparator.comparing(LorryReceipt::getLrDate, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(LorryReceipt::getLrId)).toList()) {
            Map<String, Object> row = new HashMap<>();
            BigDecimal w = lr.getTotalChargedWeight() != null ? lr.getTotalChargedWeight() : lr.getTotalActualWeight();
            BigDecimal amount = billed.getOrDefault(lr.getLrId(), BigDecimal.ZERO);
            row.put("serial", ++serial);
            row.put("lrNo", lr.getLrNo());
            row.put("lrDate", fmt(lr.getLrDate()));
            row.put("from", lr.getFromCity());
            row.put("to", lr.getToCity());
            row.put("vehicleNo", lr.getVehicleNo());
            row.put("consignor", lr.getConsignor() == null ? null : lr.getConsignor().getName());
            row.put("consignee", lr.getConsignee() == null ? null : lr.getConsignee().getName());
            row.put("invoiceRef", lr.getEwayBillNo());
            row.put("packages", lr.getTotalPackages());
            row.put("weight", w);
            row.put("amount", amount);
            rows.add(row);
            totalBilled = totalBilled.add(amount);
            if (lr.getTotalPackages() != null) packages += lr.getTotalPackages();
            if (w != null) weight = weight.add(w);
        }
        vars.put("freightLrs", rows);
        vars.put("freightOther", other);
        vars.put("freightTotals", Map.of("lrCount", rows.size(), "packages", packages, "weight", weight, "billed", totalBilled));
        return vars;
    }

    /** upi://pay link for the balance, so the customer can scan and pay. */
    String upiLink(Company company, Invoice inv) {
        String name = StringUtils.hasText(company.getTradeName()) ? company.getTradeName() : company.getCompanyName();
        return "upi://pay?pa=" + enc(company.getUpiId().trim())
                + "&pn=" + enc(name == null ? "" : name)
                + "&am=" + money(inv.getBalanceDue()).toPlainString()
                + "&cu=INR"
                + "&tn=" + enc("Invoice " + displayNo(inv));
    }

    // ── Helpers ─────────────────────────────────────────────────────

    Invoice load(LoggedInUser user, String uuid) {
        Invoice inv = repository.findByUuidAndIsDeleteFalse(uuid)
                .orElseThrow(() -> new NoSuchElementException("Invoice not found"));
        if (!Objects.equals(inv.getCompanyId(), user.getCompanyId())) throw new NoSuchElementException("Invoice not found");
        return inv;
    }

    Company company(LoggedInUser user) {
        if (user == null || user.getCompanyId() == null) throw new IllegalStateException("Create your company first.");
        return companyRepository.findById(user.getCompanyId())
                .orElseThrow(() -> new IllegalStateException("Company not found"));
    }

    void checkModule(Company company) {
        if (StringUtils.hasText(company.getBusinessType())
                && !options.modulesFor(company.getBusinessType()).contains(MODULE)) {
            throw new IllegalArgumentException("Invoices are not turned on for your company type.");
        }
    }

    Customer customer(Integer companyId, Long customerId) {
        Customer c = customerRepository.findById(customerId)
                .orElseThrow(() -> new IllegalArgumentException("Customer not found"));
        if (!Objects.equals(c.getCompanyId(), companyId) || Boolean.TRUE.equals(c.getIsDelete())) {
            throw new IllegalArgumentException("Customer not found");
        }
        return c;
    }

    private Quotation quotation(LoggedInUser user, String uuid) {
        Quotation q = quotationRepository.findByUuidAndIsDeleteFalse(uuid)
                .orElseThrow(() -> new IllegalArgumentException("Quotation not found"));
        if (!Objects.equals(q.getCompanyId(), user.getCompanyId())) throw new IllegalArgumentException("Quotation not found");
        return q;
    }

    private Shifting shifting(LoggedInUser user, Long shiftingId) {
        Shifting s = shiftingRepository.findById(shiftingId)
                .orElseThrow(() -> new IllegalArgumentException("Shifting not found"));
        Integer companyId = s.getCompanyId() != null ? s.getCompanyId()
                : (s.getCustomer() != null ? s.getCustomer().getCompanyId() : null);
        if (!Objects.equals(companyId, user.getCompanyId())) throw new IllegalArgumentException("Shifting not found");
        return s;
    }

    private int dueDays(Company company, Customer customer) {
        if (customer != null && customer.getCreditDays() != null && customer.getCreditDays() >= 0) return customer.getCreditDays();
        if (company.getInvoiceDueDays() != null && company.getInvoiceDueDays() >= 0) return company.getInvoiceDueDays();
        return options.meta(OptionLists.INVOICE_RULE, "DEFAULT_DUE_DAYS").path("value").asInt(15);
    }

    private String defaultTerms(Company company) {
        if (StringUtils.hasText(company.getInvoiceTerms())) return company.getInvoiceTerms();
        String t = options.meta(OptionLists.INVOICE_RULE, "DEFAULT_TERMS").path("value").asText(null);
        return StringUtils.hasText(t) ? t : null;
    }

    private String placeOfSupplyName(String code) {
        if (code == null) return null;
        String name = options.stateName(code);
        return name == null ? code : name + " (" + code + ")";
    }

    private String quantityText(InvoiceLine l) {
        if (tax.isPercentOfDeclared(l)) return "on declared value";
        String unit = l.getRateBasis() == null ? "" : options.meta(OptionLists.RATE_BASIS, l.getRateBasis()).path("unit").asText("");
        String qty = l.getQuantity() == null ? "1" : l.getQuantity().stripTrailingZeros().toPlainString();
        return qty + (unit.isEmpty() ? "" : " " + unit);
    }

    private void checkOption(String list, String code, String what) {
        if (!options.isValid(list, code)) throw new IllegalArgumentException("Unknown " + what + " " + code);
    }

    String label(String list, String code) {
        if (code == null) return null;
        return options.find(list, code).map(OptionItem::getLabel).orElse(code);
    }

    private String stateCode(String code, String what) {
        String c = trim(code);
        if (c == null) return null;
        if (!options.isValid(OptionLists.INDIAN_STATE, c)) throw new IllegalArgumentException("Unknown " + what + " " + code);
        return c;
    }

    /**
     * Tax invoice when the company charges GST; otherwise a bill of supply (composition) or,
     * for a business not registered under GST, a plain bill (INVOICE_KIND meta unregistered).
     */
    String docKind(Company company) {
        if (tax.chargesTax(company)) return InvoiceStatus.KIND_TAX_INVOICE;
        boolean registered = StringUtils.hasText(company.getGstRegType())
                ? options.requiresGstin(company.getGstRegType())
                : StringUtils.hasText(company.getGstNumber());
        if (!registered && options.isValid(OptionLists.INVOICE_KIND, InvoiceStatus.KIND_BILL)) return InvoiceStatus.KIND_BILL;
        return InvoiceStatus.KIND_BILL_OF_SUPPLY;
    }

    static String displayNo(Invoice inv) {
        return StringUtils.hasText(inv.getInvoiceNo()) ? inv.getInvoiceNo() : "Draft";
    }

    private static String lrNo(LorryReceipt lr) {
        return StringUtils.hasText(lr.getLrNo()) ? lr.getLrNo() : "draft";
    }

    Map<String, Object> companySnapshot(Company c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("companyName", c.getCompanyName());
        m.put("legalName", c.getLegalName());
        m.put("tradeName", c.getTradeName());
        m.put("gstNumber", c.getGstNumber());
        m.put("gstRegType", c.getGstRegType());
        m.put("panNumber", c.getPanNumber());
        m.put("address", c.getAddress());
        m.put("city", c.getCity());
        m.put("stateCode", c.getStateCode());
        m.put("pincode", c.getPincode());
        return m;
    }

    String json(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            return null;
        }
    }

    private static Object readField(Object o, String name) {
        try {
            var f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (Exception e) {
            return null;
        }
    }

    static LocalDate today() {
        return LocalDate.now(INDIA);
    }

    static String fmt(LocalDate d) {
        return d == null ? null : d.format(DATE);
    }

    static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String lower(String s) {
        return s == null ? null : s.trim().toLowerCase();
    }

    private static String firstText(String a, String b) {
        return StringUtils.hasText(a) ? a.trim() : trim(b);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    static BigDecimal money(BigDecimal v) {
        return nz(v).setScale(2, RoundingMode.HALF_UP);
    }

    static BigDecimal nonNegative(BigDecimal v, String what) {
        if (v != null && v.signum() < 0) throw new IllegalArgumentException(what + " can't be negative.");
        return v;
    }

    static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
