package com.cargosetu.quotation.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Charges;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.ExtraCharges;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.model.Company;
import com.cargosetu.model.OptionItem;
import com.cargosetu.quotation.dto.QuotationData;
import com.cargosetu.quotation.dto.QuotationLineData;
import com.cargosetu.quotation.entity.CompanyChargeHead;
import com.cargosetu.quotation.entity.Quotation;
import com.cargosetu.quotation.entity.QuotationLine;
import com.cargosetu.quotation.repository.QuotationRepository;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.ShiftingRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.shifting.entity.ShiftInventoryItem;
import com.cargosetu.shifting.repository.ShiftInventoryItemRepository;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Saved quotations: draft, send (number allocated), revise, accept, reject, expire.
 * Only a draft can change. Amounts and GST always come from {@link QuotationTaxService}.
 */
@Slf4j
@Service
public class QuotationService {

    /** Document type in DOCUMENT_TYPE whose series numbers quotations. */
    static final String DOC_TYPE = "QUOTATION";

    private final QuotationRepository repository;
    private final CompanyRepository companyRepository;
    private final CustomerRepository customerRepository;
    private final ShiftingRepository shiftingRepository;
    private final ShiftInventoryItemRepository inventoryRepository;
    private final OptionListService options;
    private final QuotationTaxService taxService;
    private final ChargeHeadService chargeHeadService;
    private final TruckSuggestionService truckService;
    private final DocumentNumberService numberService;
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    public QuotationService(QuotationRepository repository, CompanyRepository companyRepository,
                            CustomerRepository customerRepository, ShiftingRepository shiftingRepository,
                            ShiftInventoryItemRepository inventoryRepository, OptionListService options,
                            QuotationTaxService taxService, ChargeHeadService chargeHeadService,
                            TruckSuggestionService truckService, DocumentNumberService numberService) {
        this.repository = repository;
        this.companyRepository = companyRepository;
        this.customerRepository = customerRepository;
        this.shiftingRepository = shiftingRepository;
        this.inventoryRepository = inventoryRepository;
        this.options = options;
        this.taxService = taxService;
        this.chargeHeadService = chargeHeadService;
        this.truckService = truckService;
        this.numberService = numberService;
    }

    // ── Reading ─────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public QuotationData get(LoggedInUser user, String uuid) {
        Quotation q = load(user, uuid);
        Customer customer = customerOf(q);
        QuotationData data = toData(q, customer);
        if (customer != null) data.setCustomerLanguage(customer.getPreferredLanguage());
        List<QuotationData.RevisionSummary> revisions = new ArrayList<>();
        for (Quotation r : repository.findByRootQuotationIdAndIsDeleteFalseOrderByRevisionNoAsc(q.getRootQuotationId())) {
            QuotationData.RevisionSummary s = new QuotationData.RevisionSummary();
            s.setUuid(r.getUuid());
            s.setDisplayNo(displayNo(r));
            s.setRevisionNo(r.getRevisionNo());
            s.setStatus(r.getStatus());
            s.setGrandTotal(r.getGrandTotal());
            s.setCreatedAt(r.getCreatedAt());
            revisions.add(s);
        }
        data.setRevisions(revisions);
        return data;
    }

    /** List with filters; superseded revisions are hidden unless that status is asked for. */
    @Transactional(readOnly = true)
    public Page<QuotationData> list(LoggedInUser user, String status, String quoteType, Long customerId,
                                    Long shiftingId, String q, LocalDate from, LocalDate to, int page, int size) {
        Integer companyId = user.getCompanyId();
        Specification<Quotation> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("companyId"), companyId));
            p.add(cb.isFalse(root.get("isDelete")));
            if (StringUtils.hasText(status)) {
                p.add(cb.equal(root.get("status"), status));
            } else {
                p.add(cb.notEqual(root.get("status"), QuotationStatus.SUPERSEDED));
            }
            if (StringUtils.hasText(quoteType)) p.add(cb.equal(root.get("quoteType"), quoteType));
            if (customerId != null) p.add(cb.equal(root.get("customerId"), customerId));
            if (shiftingId != null) p.add(cb.equal(root.get("shiftingId"), shiftingId));
            if (from != null) p.add(cb.greaterThanOrEqualTo(root.get("quoteDate"), from));
            if (to != null) p.add(cb.lessThanOrEqualTo(root.get("quoteDate"), to));
            if (StringUtils.hasText(q)) {
                String like = "%" + q.trim().toLowerCase() + "%";
                List<Long> customerIds = matchingCustomers(companyId, q.trim());
                Predicate byNo = cb.like(cb.lower(root.get("quotationNo")), like);
                p.add(customerIds.isEmpty() ? byNo : cb.or(byNo, root.get("customerId").in(customerIds)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<Quotation> result = repository.findAll(spec,
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100), Sort.by(Sort.Direction.DESC, "createdAt")));
        Map<Long, Customer> customers = new HashMap<>();
        customerRepository.findAllById(result.getContent().stream().map(Quotation::getCustomerId).distinct().toList())
                .forEach(c -> customers.put(c.getCustomerId(), c));
        return result.map(qt -> {
            QuotationData d = toData(qt, customers.get(qt.getCustomerId()));
            d.setLines(null); // list rows stay light
            return d;
        });
    }

    private List<Long> matchingCustomers(Integer companyId, String q) {
        String needle = q.toLowerCase();
        String digits = q.replaceAll("\\D", "");
        List<Long> ids = new ArrayList<>();
        for (Customer c : customerRepository.findAll((root, query, cb) -> cb.and(
                cb.equal(root.get("companyId"), companyId),
                cb.or(cb.like(cb.lower(root.get("displayName")), "%" + needle + "%"),
                        cb.like(cb.lower(root.get("firstName")), "%" + needle + "%"),
                        cb.like(cb.lower(root.get("customerCode")), "%" + needle + "%"),
                        digits.length() >= 4 ? cb.like(root.get("mobileNo"), "%" + digits + "%") : cb.disjunction())))) {
            ids.add(c.getCustomerId());
        }
        return ids;
    }

    // ── Prefill and calculate (nothing saved) ───────────────────────

    /**
     * A new, unsaved quotation for a shifting (move) or a customer (freight), filled with the
     * company's charge heads, the shifting's old charges if any, survey totals and a truck suggestion.
     */
    @Transactional
    public QuotationData prefill(LoggedInUser user, Long shiftingId, Long customerId, String quoteType) {
        Company company = company(user);
        Shifting shifting = shiftingId != null ? shifting(user, shiftingId) : null;
        Customer customer = shifting != null ? shifting.getCustomer() : customer(user, customerId);
        String type = StringUtils.hasText(quoteType) ? quoteType : (shifting != null ? "MOVE" : defaultType(company));
        checkType(company, type);

        Quotation q = new Quotation();
        q.setCompanyId(company.getCompanyId());
        q.setQuoteType(type);
        q.setCustomerId(customer.getCustomerId());
        q.setStatus(QuotationStatus.DRAFT);
        q.setQuoteDate(LocalDate.now());
        q.setValidTill(LocalDate.now().plusDays(validityDays(company)));
        q.setTerms(company.getDefaultTerms());
        q.setGstMode(options.defaultCode(OptionLists.GST_MODE));
        q.setLrPaymentTerm(customer.getDefaultLrPaymentTerm());
        if (shifting != null) {
            q.setShiftingId(shifting.getShiftingId());
            copyRoute(shifting, q);
            if (shifting.getTokenMoney() != null) q.setAdvanceAmount(money(shifting.getTokenMoney()));
            applySurvey(q, shifting.getShiftingId());
        }
        q.replaceLines(defaultLines(company, type, shifting != null ? shifting.getCharge() : null));
        taxService.calculate(q, taxService.context(company, customer, q.getFromStateCode()));
        return toData(q, customer);
    }

    /** Totals and tax for what the app has on screen, without saving. */
    @Transactional(readOnly = true)
    public QuotationData calculate(LoggedInUser user, QuotationData data) {
        Company company = company(user);
        Customer customer = customer(user, data.getCustomerId());
        Quotation q = new Quotation();
        q.setCompanyId(company.getCompanyId());
        q.setStatus(QuotationStatus.DRAFT);
        apply(data, q, company, customer, user);
        taxService.calculate(q, taxService.context(company, customer, q.getFromStateCode()));
        return toData(q, customer);
    }

    /** Survey totals and truck suggestion for a shifting, for the builder's survey card. */
    @Transactional(readOnly = true)
    public QuotationData survey(LoggedInUser user, Long shiftingId) {
        Shifting shifting = shifting(user, shiftingId);
        Quotation q = new Quotation();
        applySurvey(q, shifting.getShiftingId());
        QuotationData d = new QuotationData();
        d.setShiftingId(shiftingId);
        d.setItemCount(q.getItemCount());
        d.setRoomCount(q.getRoomCount());
        d.setTotalCft(q.getTotalCft());
        d.setDeclaredValue(q.getDeclaredValue());
        d.setSuggestedTruck(q.getSuggestedTruck());
        d.setSuggestedTruckLabel(options.find(OptionLists.TRUCK_SIZE, q.getSuggestedTruck()).map(OptionItem::getLabel).orElse(null));
        d.setTruckTrips(q.getTruckTrips());
        return d;
    }

    // ── Changes ─────────────────────────────────────────────────────

    @Transactional
    public QuotationData create(LoggedInUser user, QuotationData data) {
        Company company = company(user);
        Customer customer = customer(user, data.getCustomerId());
        Quotation q = new Quotation();
        q.setUuid(UUID.randomUUID().toString());
        q.setCompanyId(company.getCompanyId());
        q.setStatus(QuotationStatus.DRAFT);
        q.setRevisionNo(0);
        q.setCreatedBy(user.getStaffId());
        q.setCreatedAt(LocalDateTime.now());
        apply(data, q, company, customer, user);
        taxService.calculate(q, taxService.context(company, customer, q.getFromStateCode()));
        checkAdvance(q);
        q.setQuotationNo(numberService.nextNumber(company.getCompanyId(), DOC_TYPE));
        q.setUpdatedAt(LocalDateTime.now());
        q = repository.save(q);
        q.setRootQuotationId(q.getQuotationId());
        return toData(repository.save(q), customer);
    }

    @Transactional
    public QuotationData update(LoggedInUser user, String uuid, QuotationData data) {
        Quotation q = load(user, uuid);
        requireStatus(q, "edit", QuotationStatus.DRAFT);
        Company company = company(user);
        Customer customer = customer(user, data.getCustomerId() != null ? data.getCustomerId() : q.getCustomerId());
        if (q.getRevisionNo() != null && q.getRevisionNo() > 0 && !customer.getCustomerId().equals(q.getCustomerId())) {
            throw new IllegalArgumentException("A revision stays with the same customer.");
        }
        apply(data, q, company, customer, user);
        taxService.calculate(q, taxService.context(company, customer, q.getFromStateCode()));
        checkAdvance(q);
        if (!StringUtils.hasText(q.getQuotationNo())) { // drafts saved before numbers were given on create
            q.setQuotationNo(numberService.nextNumber(company.getCompanyId(), DOC_TYPE));
        }
        q.setUpdatedAt(LocalDateTime.now());
        return toData(repository.save(q), customer);
    }

    @Transactional
    public void delete(LoggedInUser user, String uuid) {
        Quotation q = load(user, uuid);
        requireStatus(q, "delete", QuotationStatus.DRAFT);
        q.setIsDelete(true);
        q.setUpdatedAt(LocalDateTime.now());
        repository.save(q);
    }

    /**
     * Marks a draft as sent. Numbers are given on create; an old draft without one gets it now.
     * Sending a revision supersedes the earlier open revisions of the same quotation.
     */
    @Transactional
    public QuotationData send(LoggedInUser user, String uuid) {
        Quotation q = load(user, uuid);
        if (QuotationStatus.SENT.equals(q.getStatus())) {
            return toData(q, customerOf(q)); // sharing again
        }
        requireStatus(q, "send", QuotationStatus.DRAFT);
        if (q.getLines().isEmpty()) throw new IllegalArgumentException("Add at least one charge before sending.");
        Company company = company(user);
        Customer customer = customerOf(q);
        taxService.calculate(q, taxService.context(company, customer, q.getFromStateCode()));
        if (!StringUtils.hasText(q.getQuotationNo())) {
            q.setQuotationNo(numberService.nextNumber(company.getCompanyId(), DOC_TYPE));
        }
        q.setStatus(QuotationStatus.SENT);
        q.setSentAt(LocalDateTime.now());
        q.setCompanySnapshot(json(companySnapshot(company)));
        q.setCustomerSnapshot(json(customerSnapshot(customer)));
        q.setUpdatedAt(LocalDateTime.now());
        for (Quotation other : repository.findByRootQuotationIdAndIsDeleteFalseOrderByRevisionNoAsc(q.getRootQuotationId())) {
            if (!other.getQuotationId().equals(q.getQuotationId()) && QuotationStatus.SENT.equals(other.getStatus())) {
                other.setStatus(QuotationStatus.SUPERSEDED);
                other.setUpdatedAt(LocalDateTime.now());
                repository.save(other);
            }
        }
        return toData(repository.save(q), customer);
    }

    /** Copies a sent, expired or rejected quotation into a new draft revision (ACV-012-R1). */
    @Transactional
    public QuotationData revise(LoggedInUser user, String uuid) {
        Quotation src = load(user, uuid);
        requireStatus(src, "revise", QuotationStatus.SENT, QuotationStatus.EXPIRED, QuotationStatus.REJECTED);
        Long rootId = src.getRootQuotationId();
        for (Quotation r : repository.findByRootQuotationIdAndIsDeleteFalseOrderByRevisionNoAsc(rootId)) {
            if (QuotationStatus.DRAFT.equals(r.getStatus())) {
                throw new IllegalArgumentException("Revision " + displayNo(r) + " is already open as a draft.");
            }
            if (QuotationStatus.ACCEPTED.equals(r.getStatus())) {
                throw new IllegalArgumentException("This quotation was already accepted.");
            }
        }
        Quotation root = repository.findById(rootId).orElse(src);
        int next = repository.maxRevision(rootId) + 1;
        Quotation q = new Quotation();
        copyFields(src, q);
        q.setUuid(UUID.randomUUID().toString());
        q.setRootQuotationId(rootId);
        q.setRevisionNo(next);
        q.setQuotationNo(baseNumber(root.getQuotationNo()) + "-R" + next);
        q.setStatus(QuotationStatus.DRAFT);
        q.setQuoteDate(LocalDate.now());
        q.setValidTill(LocalDate.now().plusDays(validityDays(company(user))));
        q.setCreatedBy(user.getStaffId());
        q.setCreatedAt(LocalDateTime.now());
        q.setUpdatedAt(LocalDateTime.now());
        List<QuotationLine> lines = new ArrayList<>();
        for (QuotationLine l : src.getLines()) {
            QuotationLine c = new QuotationLine();
            c.setSortOrder(l.getSortOrder());
            c.setChargeCode(l.getChargeCode());
            c.setDescription(l.getDescription());
            c.setSacCode(l.getSacCode());
            c.setRateBasis(l.getRateBasis());
            c.setQuantity(l.getQuantity());
            c.setRate(l.getRate());
            c.setGstRate(l.getGstRate());
            c.setGstApplicable(l.getGstApplicable());
            c.setChargeTreatment(l.getChargeTreatment());
            lines.add(c);
        }
        q.replaceLines(lines);
        Customer customer = customerOf(q);
        taxService.calculate(q, taxService.context(company(user), customer, q.getFromStateCode()));
        return toData(repository.save(q), customer);
    }

    /**
     * Sets the design (template) this quotation's PDFs use, in any status: the design changes only
     * the look, not the content. Null goes back to the company's default design.
     */
    @Transactional
    public QuotationData setTemplate(LoggedInUser user, String uuid, Long templateId) {
        Quotation q = load(user, uuid);
        q.setTemplateId(templateId);
        q.setUpdatedAt(LocalDateTime.now());
        return toData(repository.save(q), customerOf(q));
    }

    /**
     * Records the customer's yes. A move quotation confirms its shifting (accepted quotation,
     * status, token money). Other open quotations of the chain or shifting become superseded.
     */
    @Transactional
    public QuotationData accept(LoggedInUser user, String uuid) {
        Quotation q = load(user, uuid);
        requireStatus(q, "accept", QuotationStatus.SENT, QuotationStatus.EXPIRED);
        q.setStatus(QuotationStatus.ACCEPTED);
        q.setAcceptedAt(LocalDateTime.now());
        q.setUpdatedAt(LocalDateTime.now());
        Set<Quotation> others = new LinkedHashSet<>(repository.findByRootQuotationIdAndIsDeleteFalseOrderByRevisionNoAsc(q.getRootQuotationId()));
        if (q.getShiftingId() != null) {
            others.addAll(repository.findByShiftingIdAndIsDeleteFalseOrderByCreatedAtDesc(q.getShiftingId()));
        }
        for (Quotation o : others) {
            if (o.getQuotationId().equals(q.getQuotationId())) continue;
            if (QuotationStatus.ACCEPTED.equals(o.getStatus())) {
                throw new IllegalArgumentException("Quotation " + displayNo(o) + " is already accepted for this job.");
            }
            if (QuotationStatus.SENT.equals(o.getStatus()) || QuotationStatus.DRAFT.equals(o.getStatus())
                    || QuotationStatus.EXPIRED.equals(o.getStatus())) {
                o.setStatus(QuotationStatus.SUPERSEDED);
                o.setUpdatedAt(LocalDateTime.now());
                repository.save(o);
            }
        }
        if (q.getShiftingId() != null) {
            Shifting s = shiftingRepository.findById(q.getShiftingId()).orElse(null);
            if (s != null) {
                s.setAcceptedQuotationId(q.getQuotationId());
                s.setShiftStatus("CONFIRMED");
                if (q.getAdvanceAmount() != null && q.getAdvanceAmount().signum() > 0) {
                    s.setTokenMoney(q.getAdvanceAmount().doubleValue());
                }
                shiftingRepository.save(s);
            }
        }
        return toData(repository.save(q), customerOf(q));
    }

    @Transactional
    public QuotationData reject(LoggedInUser user, String uuid, String reason, String note) {
        Quotation q = load(user, uuid);
        requireStatus(q, "reject", QuotationStatus.SENT, QuotationStatus.EXPIRED);
        String code = StringUtils.hasText(reason) ? reason : options.defaultCode(OptionLists.QUOTE_REJECT_REASON);
        if (!options.isValid(OptionLists.QUOTE_REJECT_REASON, code)) {
            throw new IllegalArgumentException("Unknown reason " + reason);
        }
        q.setStatus(QuotationStatus.REJECTED);
        q.setRejectedAt(LocalDateTime.now());
        q.setRejectReason(code);
        q.setRejectNote(StringUtils.hasText(note) ? note.trim() : null);
        q.setUpdatedAt(LocalDateTime.now());
        return toData(repository.save(q), customerOf(q));
    }

    /** Nightly: sent quotations past their validity become expired. */
    @Transactional
    public int expireOverdue() {
        return repository.expireSent(LocalDate.now(), LocalDateTime.now());
    }

    // ── PDF data ────────────────────────────────────────────────────

    /** Variables the quotation templates read: quotation, lines, customer, shifting, survey and legacy charges. */
    @Transactional(readOnly = true)
    public Map<String, Object> templateVariables(LoggedInUser user, String uuid) {
        Quotation q = load(user, uuid);
        return templateVariables(q);
    }

    @Transactional(readOnly = true)
    public Optional<Quotation> latestForShifting(Long shiftingId) {
        Shifting s = shiftingRepository.findById(shiftingId).orElse(null);
        if (s != null && s.getAcceptedQuotationId() != null) {
            Optional<Quotation> accepted = repository.findById(s.getAcceptedQuotationId());
            if (accepted.isPresent()) return accepted;
        }
        return repository.findFirstByShiftingIdAndIsDeleteFalseOrderByCreatedAtDesc(shiftingId);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> templateVariables(Quotation q) {
        Customer customer = customerOf(q);
        QuotationData data = toData(q, customer);
        Map<String, Object> quotation = mapper.convertValue(data, Map.class);
        // Keep numbers as BigDecimal so templates can call signum() and print 2 decimals.
        for (String k : List.of("subtotal", "discountAmount", "taxableTotal", "cgst", "sgst", "igst", "rcmTax",
                "roundOff", "grandTotal", "advanceAmount", "declaredValue", "weightKg", "totalCft")) {
            quotation.put(k, readField(data, k));
        }
        quotation.put("quoteDate", fmt(q.getQuoteDate()));
        quotation.put("validTill", fmt(q.getValidTill()));
        quotation.put("moveDate", fmt(q.getMoveDate()));
        quotation.put("rcmNote", q.getRcmTax() != null && q.getRcmTax().signum() > 0
                ? "GST of Rs " + q.getRcmTax() + " on freight is payable by the recipient under reverse charge." : null);
        // Old templates read quotation.subTotal / tokenMoney.
        quotation.put("subTotal", q.getTaxableTotal());
        quotation.put("tokenMoney", q.getAdvanceAmount());

        List<Map<String, Object>> lines = new ArrayList<>();
        List<Map<String, Object>> rateCard = new ArrayList<>();
        Map<String, Object> vars = new HashMap<>();
        for (QuotationLineData l : data.getLines()) {
            Map<String, Object> m = new HashMap<>();
            m.put("description", l.getDescription());
            m.put("sacCode", l.getSacCode());
            m.put("rate", l.getRate());
            m.put("percentOfDeclared", Boolean.TRUE.equals(l.getPercentOfDeclared()));
            m.put("gstApplicable", !Boolean.FALSE.equals(l.getGstApplicable()));
            m.put("amount", l.getAmount());
            m.put("gstRate", l.getGstRate() == null ? null : l.getGstRate().stripTrailingZeros().toPlainString() + "%");
            m.put("reverseCharge", Boolean.TRUE.equals(l.getReverseCharge()));
            m.put("quantityText", Boolean.TRUE.equals(l.getPercentOfDeclared()) ? "on declared value"
                    : (l.getQuantity() == null ? "1" : l.getQuantity().stripTrailingZeros().toPlainString())
                    + unitOf(l.getRateBasis()));
            m.put("treatment", treatmentView(l.getChargeTreatment()));
            m.put("counted", !Boolean.FALSE.equals(l.getCounted()));
            lines.add(m);
            String unit = unitOf(l.getRateBasis()).trim();
            if (!unit.isEmpty() && !Boolean.TRUE.equals(l.getPercentOfDeclared()) && l.getRate() != null && l.getRate().signum() > 0
                    && !Boolean.FALSE.equals(l.getCounted())) {
                Map<String, Object> r = new HashMap<>();
                r.put("description", l.getDescription());
                r.put("rate", l.getRate());
                r.put("basis", options.find(OptionLists.RATE_BASIS, l.getRateBasis()).map(OptionItem::getLabel).orElse(unit));
                rateCard.add(r);
            }
        }
        // Freight quotes print a rate card (per trip, per ton, per km) above the lines.
        vars.put("rateCard", "FREIGHT".equals(q.getQuoteType()) ? rateCard : List.of());
        vars.put("hasUncounted", lines.stream().anyMatch(m -> Boolean.FALSE.equals(m.get("counted"))));
        vars.put("quotation", quotation);
        vars.put("lines", lines);
        Map<String, Object> cust = customerSnapshot(customer);
        // Old templates read firstName/lastName/mobileNo/workEmail.
        cust.put("firstName", customer.getFirstName());
        cust.put("lastName", customer.getLastName());
        cust.put("mobileNo", customer.getMobileNo());
        cust.put("workEmail", customer.getWorkEmail());
        cust.put("uid", customer.getUuid());
        vars.put("customer", cust);
        Map<String, Object> shifting = new HashMap<>();
        shifting.put("shiftingId", q.getShiftingId());
        shifting.put("fromAddress", q.getFromAddress());
        shifting.put("toAddress", q.getToAddress());
        shifting.put("fromCity", q.getFromCity());
        shifting.put("toCity", q.getToCity());
        shifting.put("shiftingStartDate", fmt(q.getMoveDate()));
        vars.put("shifting", shifting);
        vars.put("charges", legacyCharges(q));

        // Phase G1: "ESTIMATE" for a business not registered under GST; UPI QR for the advance.
        Company company = companyRepository.findById(q.getCompanyId()).orElse(null);
        boolean unregistered = company != null && !taxService.chargesTax(company)
                && (StringUtils.hasText(company.getGstRegType())
                ? !options.requiresGstin(company.getGstRegType())
                : !StringUtils.hasText(company.getGstNumber()));
        String titleCode = unregistered ? "ESTIMATE" : "QUOTATION";
        quotation.put("title", options.find(OptionLists.DOC_TITLE, titleCode).map(o -> o.getLabel()).orElse(titleCode));
        quotation.put("estimate", unregistered);
        String upiQr = null;
        BigDecimal advance = nz(q.getAdvanceAmount());
        if (company != null && StringUtils.hasText(company.getUpiId()) && advance.signum() > 0
                && !List.of(QuotationStatus.REJECTED, QuotationStatus.EXPIRED, QuotationStatus.SUPERSEDED).contains(q.getStatus())) {
            String name = StringUtils.hasText(company.getTradeName()) ? company.getTradeName() : company.getCompanyName();
            String link = "upi://pay?pa=" + enc(company.getUpiId().trim())
                    + "&pn=" + enc(name == null ? "" : name)
                    + "&am=" + advance.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()
                    + "&cu=INR&tn=" + enc("Advance " + displayNo(q));
            upiQr = com.cargosetu.utils.QrCodes.pngBase64(link, 240);
        }
        vars.put("upiQrBase64", upiQr);
        return vars;
    }

    /** {code, label, color, counted, atActuals, hideAmount} of a CHARGE_TREATMENT, or null when included. */
    private Map<String, Object> treatmentView(String code) {
        if (!StringUtils.hasText(code)) return null;
        return options.find(OptionLists.CHARGE_TREATMENT, code).map(o -> {
            var meta = OptionListService.parseMeta(o);
            if (meta.path("counted").asBoolean(true) && "INCLUDED".equals(o.getCode())) return null;
            Map<String, Object> t = new HashMap<>();
            t.put("code", o.getCode());
            t.put("label", o.getLabel());
            t.put("color", meta.path("color").asText("#6b7280"));
            t.put("counted", meta.path("counted").asBoolean(true));
            t.put("atActuals", meta.path("atActuals").asBoolean(false));
            t.put("hideAmount", meta.path("hideAmount").asBoolean(false));
            return t;
        }).orElse(null);
    }

    private static String enc(String s) {
        return java.net.URLEncoder.encode(s, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
    }

    /** The old charges variables (transportCharge, packingCharge...) built from lines, for older templates. */
    private Map<String, Object> legacyCharges(Quotation q) {
        Map<String, String> keys = Map.of("TRANSPORT", "transportCharge", "PACKING", "packingCharge",
                "LOADING", "loadingCharge", "UNLOADING", "unloadingCharge", "UNPACKING", "unpackingCharge",
                "CAR_TRANSPORT", "carTransportCharge", "INSURANCE", "riskInsureCharge", "STORAGE", "storageCharge");
        Map<String, Object> m = new HashMap<>();
        keys.values().forEach(k -> m.put(k, 0d));
        double other = 0;
        for (QuotationLine l : q.getLines()) {
            String key = l.getChargeCode() == null ? null : keys.get(l.getChargeCode());
            double amount = l.getTaxableValue() == null ? 0 : l.getTaxableValue().doubleValue();
            if (key != null) m.put(key, (Double) m.get(key) + amount);
            else other += amount;
        }
        m.put("statisticalCharge", other);
        m.put("serviceCharge", 0d);
        m.put("serviceRate", 0f);
        BigDecimal tax = nz(q.getCgst()).add(nz(q.getSgst())).add(nz(q.getIgst()));
        m.put("gstCharge", tax.doubleValue());
        m.put("gstRate", q.getTaxableTotal() != null && q.getTaxableTotal().signum() > 0
                ? tax.multiply(BigDecimal.valueOf(100)).divide(q.getTaxableTotal(), 2, RoundingMode.HALF_UP).floatValue() : 0f);
        return m;
    }

    // ── Helpers ─────────────────────────────────────────────────────

    private void apply(QuotationData d, Quotation q, Company company, Customer customer, LoggedInUser user) {
        String type = StringUtils.hasText(d.getQuoteType()) ? d.getQuoteType() : q.getQuoteType();
        if (!StringUtils.hasText(type)) type = d.getShiftingId() != null ? "MOVE" : defaultType(company);
        checkType(company, type);
        q.setQuoteType(type);
        q.setCustomerId(customer.getCustomerId());
        if (d.getShiftingId() != null) {
            Shifting s = shifting(user, d.getShiftingId());
            if (!s.getCustomer().getCustomerId().equals(customer.getCustomerId())) {
                throw new IllegalArgumentException("That shifting belongs to another customer.");
            }
            q.setShiftingId(s.getShiftingId());
        } else {
            q.setShiftingId(null);
        }
        q.setQuoteDate(d.getQuoteDate() != null ? d.getQuoteDate() : (q.getQuoteDate() != null ? q.getQuoteDate() : LocalDate.now()));
        q.setValidTill(d.getValidTill() != null ? d.getValidTill() : q.getQuoteDate().plusDays(validityDays(company)));
        if (q.getValidTill().isBefore(q.getQuoteDate())) throw new IllegalArgumentException("Valid till can't be before the quotation date.");

        q.setFromCity(trim(d.getFromCity()));
        q.setFromAddress(trim(d.getFromAddress()));
        q.setFromStateCode(stateCode(d.getFromStateCode(), "From state"));
        q.setFromPincode(pincode(d.getFromPincode()));
        q.setToCity(trim(d.getToCity()));
        q.setToAddress(trim(d.getToAddress()));
        q.setToStateCode(stateCode(d.getToStateCode(), "To state"));
        q.setToPincode(pincode(d.getToPincode()));
        q.setMoveDate(d.getMoveDate());
        q.setVehicleType(trim(d.getVehicleType()));
        q.setMaterial(trim(d.getMaterial()));
        q.setWeightKg(nonNegative(d.getWeightKg(), "Weight"));
        q.setDeclaredValue(nonNegative(d.getDeclaredValue(), "Declared value"));
        q.setItemCount(d.getItemCount());
        q.setRoomCount(d.getRoomCount());
        q.setTotalCft(nonNegative(d.getTotalCft(), "Volume"));
        if (StringUtils.hasText(d.getSuggestedTruck()) && !options.isValid(OptionLists.TRUCK_SIZE, d.getSuggestedTruck())) {
            throw new IllegalArgumentException("Unknown truck size " + d.getSuggestedTruck());
        }
        q.setSuggestedTruck(trim(d.getSuggestedTruck()));
        q.setTruckTrips(d.getTruckTrips() != null && d.getTruckTrips() > 0 ? d.getTruckTrips() : null);
        if (StringUtils.hasText(d.getLrPaymentTerm()) && !options.isValid(OptionLists.LR_PAYMENT_TERM, d.getLrPaymentTerm())) {
            throw new IllegalArgumentException("Unknown payment term " + d.getLrPaymentTerm());
        }
        q.setLrPaymentTerm(trim(d.getLrPaymentTerm()));
        BigDecimal pct = nonNegative(d.getDiscountPercent(), "Discount");
        if (pct != null && pct.compareTo(BigDecimal.valueOf(100)) > 0) throw new IllegalArgumentException("Discount can't be over 100%.");
        q.setDiscountPercent(pct);
        q.setDiscountAmount(pct != null && pct.signum() > 0 ? null : nonNegative(d.getDiscountAmount(), "Discount"));
        q.setAdvanceAmount(nonNegative(d.getAdvanceAmount(), "Advance"));
        q.setTerms(trim(d.getTerms()));
        q.setNotes(trim(d.getNotes()));
        q.setTemplateId(d.getTemplateId());
        applyGstMode(d, q);

        List<QuotationLineData> in = d.getLines() == null ? List.of() : d.getLines();
        if (in.isEmpty()) throw new IllegalArgumentException("Add at least one charge.");
        if (in.size() > 50) throw new IllegalArgumentException("A quotation can have at most 50 lines.");
        List<QuotationLine> lines = new ArrayList<>();
        int order = 0;
        for (QuotationLineData ld : in) {
            lines.add(line(ld, ++order, company));
        }
        q.replaceLines(lines);
    }

    /** GST mode from the GST_MODE list; a common-rate mode needs an allowed GST_RATE. */
    private void applyGstMode(QuotationData d, Quotation q) {
        String mode = StringUtils.hasText(d.getGstMode()) ? d.getGstMode().trim() : options.defaultCode(OptionLists.GST_MODE);
        if (mode != null && !options.isValid(OptionLists.GST_MODE, mode)) {
            throw new IllegalArgumentException("Unknown GST option " + d.getGstMode());
        }
        q.setGstMode(mode);
        if (!taxService.isCommonGst(mode)) {
            q.setCommonGstRate(null);
            return;
        }
        BigDecimal rate = d.getCommonGstRate();
        if (rate == null) rate = new BigDecimal(Optional.ofNullable(options.defaultCode(OptionLists.GST_RATE)).orElse("0"));
        if (!options.isValid(OptionLists.GST_RATE, rate.stripTrailingZeros().toPlainString())) {
            throw new IllegalArgumentException("GST rate " + rate.stripTrailingZeros().toPlainString() + "% is not allowed.");
        }
        q.setCommonGstRate(rate);
    }

    private QuotationLine line(QuotationLineData d, int order, Company company) {
        QuotationLine l = new QuotationLine();
        l.setSortOrder(order);
        String code = trim(d.getChargeCode());
        CompanyChargeHead head = null;
        if (code != null) {
            OptionItem option = options.find(OptionLists.CHARGE_HEAD, code)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown charge " + d.getChargeCode()));
            head = chargeHeadService.heads(company).stream()
                    .filter(h -> h.getChargeCode().equals(option.getCode())).findFirst().orElse(null);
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
        if (!options.isValid(OptionLists.RATE_BASIS, basis)) throw new IllegalArgumentException("Unknown rate basis " + basis);
        l.setRateBasis(basis);
        l.setQuantity(nonNegative(d.getQuantity(), "Quantity on line " + order));
        l.setRate(nonNegative(d.getRate() != null ? d.getRate() : BigDecimal.ZERO, "Rate on line " + order));
        BigDecimal gst = d.getGstRate() != null ? d.getGstRate() : (head != null ? head.getGstRate() : null);
        if (gst == null) gst = new BigDecimal(Optional.ofNullable(options.defaultCode(OptionLists.GST_RATE)).orElse("0"));
        if (!options.isValid(OptionLists.GST_RATE, gst.stripTrailingZeros().toPlainString())) {
            throw new IllegalArgumentException("GST rate " + gst.stripTrailingZeros().toPlainString() + "% on line " + order + " is not allowed.");
        }
        l.setGstRate(gst);
        l.setGstApplicable(d.getGstApplicable() == null || d.getGstApplicable());
        String treatment = trim(d.getChargeTreatment());
        if (treatment != null && !options.isValid(OptionLists.CHARGE_TREATMENT, treatment)) {
            throw new IllegalArgumentException("Unknown charge treatment " + treatment + " on line " + order);
        }
        l.setChargeTreatment(treatment);
        return l;
    }

    /** Lines a new quotation starts with: required heads of the type, or the shifting's old charges. */
    List<QuotationLine> defaultLines(Company company, String type, Charges legacy) {
        List<QuotationLine> lines = new ArrayList<>();
        Map<String, Double> legacyAmounts = legacyAmounts(legacy);
        for (CompanyChargeHead h : chargeHeadService.heads(company)) {
            if (!Boolean.TRUE.equals(h.getIsActive())) continue;
            Optional<OptionItem> option = options.find(OptionLists.CHARGE_HEAD, h.getChargeCode());
            if (option.isEmpty()) continue;
            ChargeHeadService.ChargeHeadView v = chargeHeadService.view(h, option.get());
            if (!v.types().contains(type)) continue;
            Double old = legacyAmounts.remove(h.getChargeCode());
            boolean hasOld = old != null && old > 0;
            if (v.optional() && !hasOld) continue;
            QuotationLine l = new QuotationLine();
            l.setSortOrder(lines.size() + 1);
            l.setChargeCode(h.getChargeCode());
            l.setDescription(v.label());
            l.setSacCode(h.getSacCode());
            l.setGstRate(h.getGstRate() != null ? h.getGstRate() : BigDecimal.ZERO);
            if (hasOld) {
                // Old charges were plain amounts.
                l.setRateBasis(options.defaultCode(OptionLists.RATE_BASIS));
                l.setQuantity(BigDecimal.ONE);
                l.setRate(money(old));
            } else {
                l.setRateBasis(h.getRateBasis());
                l.setQuantity(v.percentOfDeclared() ? null : BigDecimal.ONE);
                l.setRate(h.getDefaultRate() != null ? h.getDefaultRate() : BigDecimal.ZERO);
            }
            lines.add(l);
        }
        // Old extra charges and anything without a matching head become "Other" lines.
        Optional<CompanyChargeHead> otherHead = chargeHeadService.heads(company).stream()
                .filter(h -> "OTHER".equals(h.getChargeCode())).findFirst();
        for (Map.Entry<String, Double> e : legacyAmounts.entrySet()) {
            if (e.getValue() == null || e.getValue() <= 0) continue;
            QuotationLine l = new QuotationLine();
            l.setSortOrder(lines.size() + 1);
            l.setChargeCode(otherHead.map(CompanyChargeHead::getChargeCode).orElse(null));
            l.setDescription(e.getKey().startsWith("extra:") ? e.getKey().substring(6) : e.getKey());
            l.setSacCode(otherHead.map(CompanyChargeHead::getSacCode).orElse(null));
            l.setGstRate(otherHead.map(CompanyChargeHead::getGstRate).orElse(BigDecimal.ZERO));
            l.setRateBasis(options.defaultCode(OptionLists.RATE_BASIS));
            l.setQuantity(BigDecimal.ONE);
            l.setRate(money(e.getValue()));
            lines.add(l);
        }
        return lines;
    }

    private static Map<String, Double> legacyAmounts(Charges c) {
        Map<String, Double> m = new LinkedHashMap<>();
        if (c == null) return m;
        m.put("TRANSPORT", c.getTransportCharge());
        m.put("PACKING", c.getPackingCharge());
        m.put("LOADING", c.getLoadingCharge());
        m.put("UNLOADING", c.getUnloadingCharge());
        m.put("UNPACKING", c.getUnpackingCharge());
        m.put("CAR_TRANSPORT", c.getCarTransportCharge());
        m.put("INSURANCE", c.getRiskInsureCharge());
        m.put("STORAGE", c.getStorageCharge());
        m.put("Statistical charge", c.getStatisticalCharge());
        m.put("Service charge", c.getServiceCharge());
        if (c.getExtraCharges() != null) {
            for (ExtraCharges e : c.getExtraCharges()) {
                if (StringUtils.hasText(e.getChargeName())) m.merge("extra:" + e.getChargeName().trim(),
                        e.getChargeValue() == null ? 0 : e.getChargeValue(), Double::sum);
            }
        }
        m.values().removeIf(Objects::isNull);
        return m;
    }

    /** Item count, rooms, declared value, volume and truck suggestion from the shifting's inventory. */
    void applySurvey(Quotation q, Long shiftingId) {
        List<ShiftInventoryItem> items = inventoryRepository.findByShifting_ShiftingIdOrderByIdAsc(shiftingId);
        if (items.isEmpty()) return;
        String fallbackType = options.defaultCode(OptionLists.ITEM_VOLUME);
        int count = 0;
        Set<String> rooms = new HashSet<>();
        BigDecimal declared = BigDecimal.ZERO, cft = BigDecimal.ZERO, kg = BigDecimal.ZERO;
        boolean anyDeclared = false;
        for (ShiftInventoryItem i : items) {
            int qty = i.getQuantity() == null || i.getQuantity() < 1 ? 1 : i.getQuantity();
            count += qty;
            if (StringUtils.hasText(i.getRoomName())) rooms.add(i.getRoomName().trim().toLowerCase());
            if (i.getDeclaredValue() != null) {
                anyDeclared = true;
                declared = declared.add(BigDecimal.valueOf(i.getDeclaredValue()).multiply(BigDecimal.valueOf(qty)));
            }
            String type = StringUtils.hasText(i.getItemType()) ? i.getItemType() : fallbackType;
            BigDecimal one = i.getCft() != null ? BigDecimal.valueOf(i.getCft()) : truckService.defaultCft(type);
            if (one != null) cft = cft.add(one.multiply(BigDecimal.valueOf(qty)));
            BigDecimal w = truckService.defaultKg(type);
            if (w != null) kg = kg.add(w.multiply(BigDecimal.valueOf(qty)));
        }
        q.setItemCount(count);
        q.setRoomCount(rooms.isEmpty() ? null : rooms.size());
        if (anyDeclared && q.getDeclaredValue() == null) q.setDeclaredValue(declared.setScale(2, RoundingMode.HALF_UP));
        q.setTotalCft(cft.setScale(2, RoundingMode.HALF_UP));
        TruckSuggestionService.Suggestion s = truckService.suggest(cft, kg);
        if (s != null) {
            q.setSuggestedTruck(s.truckCode());
            q.setTruckTrips(s.trips());
        }
    }

    private void copyRoute(Shifting s, Quotation q) {
        q.setFromCity(s.getShiftFromCity());
        q.setFromAddress(joinAddress(s.getFromAddress(), s.getFromArea()));
        q.setFromStateCode(s.getFromStateCode());
        q.setFromPincode(s.getFromPincode());
        q.setToCity(s.getShiftToCity());
        q.setToAddress(joinAddress(s.getToAddress(), s.getToArea()));
        q.setToStateCode(s.getToStateCode());
        q.setToPincode(s.getToPincode());
        q.setMoveDate(s.getShiftingStartDate());
    }

    /** Street address followed by the area / locality, skipping blanks. */
    static String joinAddress(String address, String area) {
        boolean hasAddress = address != null && !address.isBlank();
        boolean hasArea = area != null && !area.isBlank();
        if (hasAddress && hasArea) return address.trim() + ", " + area.trim();
        return hasAddress ? address.trim() : (hasArea ? area.trim() : address);
    }

    private static void copyFields(Quotation s, Quotation q) {
        q.setCompanyId(s.getCompanyId());
        q.setQuoteType(s.getQuoteType());
        q.setCustomerId(s.getCustomerId());
        q.setShiftingId(s.getShiftingId());
        q.setFromCity(s.getFromCity());
        q.setFromAddress(s.getFromAddress());
        q.setFromStateCode(s.getFromStateCode());
        q.setFromPincode(s.getFromPincode());
        q.setToCity(s.getToCity());
        q.setToAddress(s.getToAddress());
        q.setToStateCode(s.getToStateCode());
        q.setToPincode(s.getToPincode());
        q.setMoveDate(s.getMoveDate());
        q.setVehicleType(s.getVehicleType());
        q.setMaterial(s.getMaterial());
        q.setWeightKg(s.getWeightKg());
        q.setDeclaredValue(s.getDeclaredValue());
        q.setItemCount(s.getItemCount());
        q.setRoomCount(s.getRoomCount());
        q.setTotalCft(s.getTotalCft());
        q.setSuggestedTruck(s.getSuggestedTruck());
        q.setTruckTrips(s.getTruckTrips());
        q.setLrPaymentTerm(s.getLrPaymentTerm());
        q.setDiscountPercent(s.getDiscountPercent());
        q.setDiscountAmount(s.getDiscountPercent() != null && s.getDiscountPercent().signum() > 0 ? null : s.getDiscountAmount());
        q.setAdvanceAmount(s.getAdvanceAmount());
        q.setTerms(s.getTerms());
        q.setNotes(s.getNotes());
        q.setTemplateId(s.getTemplateId());
        q.setGstMode(s.getGstMode());
        q.setCommonGstRate(s.getCommonGstRate());
    }

    QuotationData toData(Quotation q, Customer c) {
        QuotationData d = new QuotationData();
        d.setUuid(q.getUuid());
        d.setQuotationNo(q.getQuotationNo());
        d.setDisplayNo(displayNo(q));
        d.setRevisionNo(q.getRevisionNo());
        d.setQuoteType(q.getQuoteType());
        d.setCustomerId(q.getCustomerId());
        if (c != null) {
            d.setCustomerName(StringUtils.hasText(c.getDisplayName()) ? c.getDisplayName()
                    : (Optional.ofNullable(c.getFirstName()).orElse("") + " " + Optional.ofNullable(c.getLastName()).orElse("")).trim());
            d.setCustomerCode(c.getCustomerCode());
            d.setCustomerMobile(fullMobile(c));
            d.setCustomerGstin(c.getGstin());
        }
        d.setShiftingId(q.getShiftingId());
        d.setStatus(q.getStatus());
        d.setEditable(QuotationStatus.DRAFT.equals(q.getStatus()));
        d.setQuoteDate(q.getQuoteDate());
        d.setValidTill(q.getValidTill());
        d.setFromCity(q.getFromCity());
        d.setFromAddress(q.getFromAddress());
        d.setFromStateCode(q.getFromStateCode());
        d.setFromPincode(q.getFromPincode());
        d.setToCity(q.getToCity());
        d.setToAddress(q.getToAddress());
        d.setToStateCode(q.getToStateCode());
        d.setToPincode(q.getToPincode());
        d.setMoveDate(q.getMoveDate());
        d.setVehicleType(q.getVehicleType());
        d.setMaterial(q.getMaterial());
        d.setWeightKg(q.getWeightKg());
        d.setDeclaredValue(q.getDeclaredValue());
        d.setItemCount(q.getItemCount());
        d.setRoomCount(q.getRoomCount());
        d.setTotalCft(q.getTotalCft());
        d.setSuggestedTruck(q.getSuggestedTruck());
        d.setSuggestedTruckLabel(q.getSuggestedTruck() == null ? null
                : options.find(OptionLists.TRUCK_SIZE, q.getSuggestedTruck()).map(OptionItem::getLabel).orElse(q.getSuggestedTruck()));
        d.setTruckTrips(q.getTruckTrips());
        d.setLrPaymentTerm(q.getLrPaymentTerm());
        d.setPlaceOfSupply(q.getPlaceOfSupply());
        d.setPlaceOfSupplyName(q.getPlaceOfSupply() == null ? null : options.stateName(q.getPlaceOfSupply()));
        d.setTaxMode(q.getTaxMode());
        d.setGstMode(StringUtils.hasText(q.getGstMode()) ? q.getGstMode() : options.defaultCode(OptionLists.GST_MODE));
        d.setCommonGstRate(q.getCommonGstRate());
        d.setSubtotal(q.getSubtotal());
        d.setDiscountPercent(q.getDiscountPercent());
        d.setDiscountAmount(q.getDiscountAmount());
        d.setTaxableTotal(q.getTaxableTotal());
        d.setCgst(q.getCgst());
        d.setSgst(q.getSgst());
        d.setIgst(q.getIgst());
        d.setRcmTax(q.getRcmTax());
        d.setRoundOff(q.getRoundOff());
        d.setGrandTotal(q.getGrandTotal());
        d.setAdvanceAmount(q.getAdvanceAmount());
        d.setTerms(q.getTerms());
        d.setNotes(q.getNotes());
        d.setTemplateId(q.getTemplateId());
        d.setSentAt(q.getSentAt());
        d.setAcceptedAt(q.getAcceptedAt());
        d.setRejectedAt(q.getRejectedAt());
        d.setRejectReason(q.getRejectReason());
        d.setRejectNote(q.getRejectNote());
        d.setCreatedAt(q.getCreatedAt());
        d.setUpdatedAt(q.getUpdatedAt());
        List<QuotationLineData> lines = new ArrayList<>();
        for (QuotationLine l : q.getLines()) {
            QuotationLineData ld = new QuotationLineData();
            ld.setLineId(l.getLineId());
            ld.setSortOrder(l.getSortOrder());
            ld.setChargeCode(l.getChargeCode());
            ld.setDescription(l.getDescription());
            ld.setSacCode(l.getSacCode());
            ld.setRateBasis(l.getRateBasis());
            ld.setQuantity(l.getQuantity());
            ld.setRate(l.getRate());
            ld.setGstRate(l.getGstRate());
            ld.setGstApplicable(!Boolean.FALSE.equals(l.getGstApplicable()));
            ld.setAmount(l.getAmount());
            ld.setDiscount(l.getDiscount());
            ld.setTaxableValue(l.getTaxableValue());
            ld.setCgst(l.getCgst());
            ld.setSgst(l.getSgst());
            ld.setIgst(l.getIgst());
            ld.setReverseCharge(l.getReverseCharge());
            ld.setPercentOfDeclared(taxService.isPercentOfDeclared(l));
            ld.setChargeTreatment(l.getChargeTreatment());
            ld.setCounted(taxService.isCounted(l));
            lines.add(ld);
        }
        d.setLines(lines);
        return d;
    }

    static String displayNo(Quotation q) {
        // The status is shown separately, so the number stays clean on the PDF too.
        return StringUtils.hasText(q.getQuotationNo()) ? q.getQuotationNo() : "Draft";
    }

    /** ACV-012-R2 → ACV-012. */
    static String baseNumber(String no) {
        if (no == null) return "";
        int i = no.lastIndexOf("-R");
        return i > 0 && no.substring(i + 2).matches("\\d+") ? no.substring(0, i) : no;
    }

    private Quotation load(LoggedInUser user, String uuid) {
        Quotation q = repository.findByUuidAndIsDeleteFalse(uuid)
                .orElseThrow(() -> new NoSuchElementException("Quotation not found"));
        if (!Objects.equals(q.getCompanyId(), user.getCompanyId())) {
            throw new NoSuchElementException("Quotation not found");
        }
        return q;
    }

    private Company company(LoggedInUser user) {
        if (user == null || user.getCompanyId() == null) throw new IllegalStateException("Create your company first.");
        return companyRepository.findById(user.getCompanyId())
                .orElseThrow(() -> new IllegalStateException("Company not found"));
    }

    private Customer customer(LoggedInUser user, Long customerId) {
        if (customerId == null) throw new IllegalArgumentException("Choose a customer.");
        Customer c = customerRepository.findById(customerId)
                .orElseThrow(() -> new IllegalArgumentException("Customer not found"));
        if (!Objects.equals(c.getCompanyId(), user.getCompanyId()) || Boolean.TRUE.equals(c.getIsDelete())) {
            throw new IllegalArgumentException("Customer not found");
        }
        return c;
    }

    private Customer customerOf(Quotation q) {
        return customerRepository.findById(q.getCustomerId()).orElseThrow(() -> new IllegalStateException("Customer missing"));
    }

    private Shifting shifting(LoggedInUser user, Long shiftingId) {
        Shifting s = shiftingRepository.findById(shiftingId)
                .orElseThrow(() -> new IllegalArgumentException("Shifting not found"));
        Integer companyId = s.getCompanyId() != null ? s.getCompanyId()
                : (s.getCustomer() != null ? s.getCustomer().getCompanyId() : null);
        if (!Objects.equals(companyId, user.getCompanyId())) throw new IllegalArgumentException("Shifting not found");
        return s;
    }

    /** The type must exist and its module (meta "module") must be on for the company's business type. */
    private void checkType(Company company, String type) {
        if (!options.isValid(OptionLists.QUOTE_TYPE, type)) throw new IllegalArgumentException("Unknown quotation type " + type);
        String module = options.meta(OptionLists.QUOTE_TYPE, type).path("module").asText(null);
        if (module != null && StringUtils.hasText(company.getBusinessType())
                && !options.modulesFor(company.getBusinessType()).contains(module)) {
            throw new IllegalArgumentException("Your company type does not use " + options.find(OptionLists.QUOTE_TYPE, type)
                    .map(OptionItem::getLabel).orElse(type).toLowerCase() + " quotations.");
        }
    }

    private String defaultType(Company company) {
        for (OptionItem o : options.list(OptionLists.QUOTE_TYPE)) {
            String module = OptionListService.parseMeta(o).path("module").asText(null);
            if (module == null || !StringUtils.hasText(company.getBusinessType())
                    || options.modulesFor(company.getBusinessType()).contains(module)) {
                if (!"MOVE".equals(o.getCode())) return o.getCode();
            }
        }
        return options.defaultCode(OptionLists.QUOTE_TYPE);
    }

    private int validityDays(Company company) {
        if (company.getQuotationValidityDays() != null && company.getQuotationValidityDays() > 0) {
            return company.getQuotationValidityDays();
        }
        return options.meta(OptionLists.QUOTATION_RULE, "VALIDITY_DAYS").path("value").asInt(7);
    }

    private static void checkAdvance(Quotation q) {
        if (q.getAdvanceAmount() != null && q.getGrandTotal() != null && q.getAdvanceAmount().compareTo(q.getGrandTotal()) > 0) {
            throw new IllegalArgumentException("Advance can't be more than the total.");
        }
    }

    private void requireStatus(Quotation q, String action, String... allowed) {
        if (!Arrays.asList(allowed).contains(q.getStatus())) {
            String label = options.find(OptionLists.QUOTATION_STATUS, q.getStatus()).map(OptionItem::getLabel).orElse(q.getStatus());
            throw new IllegalArgumentException("Can't " + action + " a quotation that is " + label.toLowerCase() + ".");
        }
    }

    private String stateCode(String code, String what) {
        if (!StringUtils.hasText(code)) return null;
        String c = code.trim();
        if (!options.isValid(OptionLists.INDIAN_STATE, c)) throw new IllegalArgumentException(what + " is not a known state code.");
        return c;
    }

    private static String pincode(String p) {
        if (!StringUtils.hasText(p)) return null;
        String v = p.trim();
        if (!v.matches("\\d{6}")) throw new IllegalArgumentException("Pincode must be 6 digits.");
        return v;
    }

    private static BigDecimal nonNegative(BigDecimal v, String what) {
        if (v == null) return null;
        if (v.signum() < 0) throw new IllegalArgumentException(what + " can't be negative.");
        return v;
    }

    private static String trim(String s) {
        return StringUtils.hasText(s) ? s.trim() : null;
    }

    private static BigDecimal money(Double d) {
        return BigDecimal.valueOf(d).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static String fmt(LocalDate d) {
        return d == null ? null : String.format("%02d-%02d-%d", d.getDayOfMonth(), d.getMonthValue(), d.getYear());
    }

    private String unitOf(String basis) {
        if (basis == null) return "";
        String unit = options.meta(OptionLists.RATE_BASIS, basis).path("unit").asText("");
        return unit.isEmpty() ? "" : " " + unit;
    }

    private static Object readField(QuotationData d, String name) {
        try {
            var f = QuotationData.class.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(d);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    static String fullMobile(Customer c) {
        if (c.getMobileNo() == null || c.getMobileNo().isBlank()) return null;
        return (c.getMobileCountryCode() != null ? c.getMobileCountryCode() : "") + c.getMobileNo();
    }

    private Map<String, Object> companySnapshot(Company c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("companyName", c.getCompanyName());
        m.put("legalName", c.getLegalName());
        m.put("tradeName", c.getTradeName());
        m.put("gstNumber", c.getGstNumber());
        m.put("gstRegType", c.getGstRegType());
        m.put("panNumber", c.getPanNumber());
        m.put("address", c.getAddress());
        m.put("city", c.getCity());
        m.put("state", c.getState());
        m.put("stateCode", c.getStateCode());
        m.put("pincode", c.getPincode());
        return m;
    }

    private Map<String, Object> customerSnapshot(Customer c) {
        Map<String, Object> m = new LinkedHashMap<>();
        String name = StringUtils.hasText(c.getDisplayName()) ? c.getDisplayName()
                : (Optional.ofNullable(c.getFirstName()).orElse("") + " " + Optional.ofNullable(c.getLastName()).orElse("")).trim();
        m.put("displayName", name);
        m.put("legalName", c.getLegalName());
        m.put("customerCode", c.getCustomerCode());
        m.put("gstin", c.getGstin());
        m.put("stateCode", c.getStateCode());
        m.put("mobile", fullMobile(c));
        m.put("email", StringUtils.hasText(c.getEmail()) ? c.getEmail() : c.getWorkEmail());
        String addr = String.join(", ", java.util.stream.Stream.of(c.getBillingAddress(), c.getBillingCity(), c.getBillingState(), c.getBillingPincode())
                .filter(StringUtils::hasText).toList());
        m.put("billingAddress", addr.isEmpty() ? null : addr);
        return m;
    }

    private String json(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            log.warn("Could not write quotation snapshot: {}", e.getMessage());
            return null;
        }
    }

    /** Email of the quotation's customer, or null. */
    @Transactional(readOnly = true)
    public String customerEmail(LoggedInUser user, String uuid) {
        Customer c = customerOf(load(user, uuid));
        return StringUtils.hasText(c.getEmail()) ? c.getEmail() : c.getWorkEmail();
    }

    /** The customer's message language (EN / HI); null when not set. */
    @Transactional(readOnly = true)
    public String customerLanguage(LoggedInUser user, String uuid) {
        return customerOf(load(user, uuid)).getPreferredLanguage();
    }

    @Transactional(readOnly = true)
    public Quotation entity(LoggedInUser user, String uuid) {
        return load(user, uuid);
    }

    @Transactional(readOnly = true)
    public List<ChargeHeadService.ChargeHeadView> chargeHeads(LoggedInUser user) {
        return chargeHeadService.list(company(user));
    }

    @Transactional
    public List<ChargeHeadService.ChargeHeadView> updateChargeHeads(LoggedInUser user, List<ChargeHeadService.ChargeHeadUpdate> updates) {
        return chargeHeadService.update(company(user), updates);
    }
}
