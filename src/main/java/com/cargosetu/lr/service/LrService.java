package com.cargosetu.lr.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Customer;
import com.cargosetu.customer.entity.CustomerAddress;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.lr.dto.LrChargeData;
import com.cargosetu.lr.dto.LrData;
import com.cargosetu.lr.dto.LrPackageData;
import com.cargosetu.lr.dto.PodData;
import com.cargosetu.lr.entity.*;
import com.cargosetu.lr.repository.ChallanRepository;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.model.*;
import com.cargosetu.quotation.entity.Quotation;
import com.cargosetu.quotation.entity.QuotationLine;
import com.cargosetu.quotation.repository.QuotationRepository;
import com.cargosetu.repo.*;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.service.S3StorageService;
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
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;

/**
 * LRs (lorry receipts / bilty / consignment notes): draft, book (number allocated), dispatch,
 * deliver with POD, cancel. Created blank, from an accepted quotation or from a shifting.
 */
@Slf4j
@Service
public class LrService {

    /** DOCUMENT_TYPE code whose series numbers LRs. */
    static final String DOC_TYPE = "LR";
    /** Company module an LR needs (BUSINESS_TYPE meta "modules"). */
    static final String MODULE = "LR";
    /** S3 config for POD photos and signatures (private bucket). */
    static final String POD_STORAGE = "TRIP_DOCUMENTS";

    private static final Pattern GSTIN = Pattern.compile("^[0-9]{2}[A-Z0-9]{10}[0-9A-Z]Z[0-9A-Z]$");
    private static final Pattern VEHICLE_NO = Pattern.compile("^[A-Z0-9 -]{4,20}$");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a");

    private final LorryReceiptRepository repository;
    private final ChallanRepository challanRepository;
    private final CompanyRepository companyRepository;
    private final CustomerRepository customerRepository;
    private final ShiftingRepository shiftingRepository;
    private final ShiftInventoryItemRepository inventoryRepository;
    private final QuotationRepository quotationRepository;
    private final VehicleRepository vehicleRepository;
    private final DriverRepository driverRepository;
    private final TripRepository tripRepository;
    private final OptionListService options;
    private final DocumentNumberService numberService;
    private final S3StorageService storage;
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    public LrService(LorryReceiptRepository repository, ChallanRepository challanRepository,
                     CompanyRepository companyRepository, CustomerRepository customerRepository,
                     ShiftingRepository shiftingRepository, ShiftInventoryItemRepository inventoryRepository,
                     QuotationRepository quotationRepository, VehicleRepository vehicleRepository,
                     DriverRepository driverRepository, TripRepository tripRepository,
                     OptionListService options, DocumentNumberService numberService, S3StorageService storage) {
        this.repository = repository;
        this.challanRepository = challanRepository;
        this.companyRepository = companyRepository;
        this.customerRepository = customerRepository;
        this.shiftingRepository = shiftingRepository;
        this.inventoryRepository = inventoryRepository;
        this.quotationRepository = quotationRepository;
        this.vehicleRepository = vehicleRepository;
        this.driverRepository = driverRepository;
        this.tripRepository = tripRepository;
        this.options = options;
        this.numberService = numberService;
        this.storage = storage;
    }

    // ── Reading ─────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public LrData get(LoggedInUser user, String uuid) {
        LrData d = toData(load(user, uuid));
        d.setCustomerLanguage(customerLanguage(d.getCustomerId()));
        return d;
    }

    /** The customer's message language (EN / HI), or null. */
    @Transactional(readOnly = true)
    public String customerLanguage(Long customerId) {
        return customerId == null ? null : customerRepository.preferredLanguageOf(customerId).orElse(null);
    }

    /**
     * List with filters. {@code forChallan=true} returns booked LRs that are not on a challan yet,
     * for the challan's LR picker. {@code forInvoice=true} returns booked, in-transit and delivered
     * LRs that are on no invoice (except cancelled ones), for the invoice's LR picker. Cancelled LRs
     * show only when that status is asked for.
     */
    @Transactional(readOnly = true)
    public Page<LrData> list(LoggedInUser user, String status, Long customerId, Long shiftingId, Long quotationId,
                             Boolean forChallan, String q, LocalDate from, LocalDate to, int page, int size) {
        return list(user, status, customerId, shiftingId, quotationId, forChallan, false, q, from, to, page, size);
    }

    @Transactional(readOnly = true)
    public Page<LrData> list(LoggedInUser user, String status, Long customerId, Long shiftingId, Long quotationId,
                             Boolean forChallan, Boolean forInvoice, String q, LocalDate from, LocalDate to, int page, int size) {
        Integer companyId = user.getCompanyId();
        Specification<LorryReceipt> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("companyId"), companyId));
            p.add(cb.isFalse(root.get("isDelete")));
            if (Boolean.TRUE.equals(forChallan)) {
                p.add(cb.equal(root.get("status"), LrStatus.BOOKED));
                p.add(cb.isNull(root.get("challanId")));
            } else if (Boolean.TRUE.equals(forInvoice)) {
                p.add(root.get("status").in(LrStatus.BOOKED, LrStatus.IN_TRANSIT, LrStatus.DELIVERED));
                var billed = query.subquery(Long.class);
                var inv = billed.from(com.cargosetu.invoice.entity.Invoice.class);
                var lrId = inv.join("lrIds");
                billed.select(inv.get("invoiceId")).where(
                        cb.equal(lrId, root.get("lrId")),
                        cb.isFalse(inv.get("isDelete")),
                        cb.notEqual(inv.get("status"), "CANCELLED"));
                p.add(cb.not(cb.exists(billed)));
            } else if (StringUtils.hasText(status)) {
                p.add(root.get("status").in(Arrays.asList(status.split(","))));
            } else {
                p.add(cb.notEqual(root.get("status"), LrStatus.CANCELLED));
            }
            if (customerId != null) {
                p.add(cb.or(cb.equal(root.get("customerId"), customerId),
                        cb.equal(root.get("consignor").get("customerId"), customerId),
                        cb.equal(root.get("consignee").get("customerId"), customerId)));
            }
            if (shiftingId != null) p.add(cb.equal(root.get("shiftingId"), shiftingId));
            if (quotationId != null) p.add(cb.equal(root.get("quotationId"), quotationId));
            if (from != null) p.add(cb.greaterThanOrEqualTo(root.get("lrDate"), from));
            if (to != null) p.add(cb.lessThanOrEqualTo(root.get("lrDate"), to));
            if (StringUtils.hasText(q)) {
                String like = "%" + q.trim().toLowerCase() + "%";
                p.add(cb.or(
                        cb.like(cb.lower(root.get("lrNo")), like),
                        cb.like(cb.lower(root.get("vehicleNo")), like),
                        cb.like(cb.lower(root.get("ewayBillNo")), like),
                        cb.like(cb.lower(root.get("consignor").get("name")), like),
                        cb.like(cb.lower(root.get("consignee").get("name")), like),
                        cb.like(cb.lower(root.get("consignor").get("phone")), like),
                        cb.like(cb.lower(root.get("consignee").get("phone")), like),
                        cb.like(cb.lower(root.get("toCity")), like)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<LorryReceipt> result = repository.findAll(spec, PageRequest.of(Math.max(page, 0),
                Math.min(Math.max(size, 1), 100), Sort.by(Sort.Direction.DESC, "createdAt")));
        return result.map(this::toData);
    }

    /**
     * A new, unsaved LR filled from an accepted quotation, a shifting (its accepted quotation if
     * it has one), or neither.
     */
    @Transactional(readOnly = true)
    public LrData prefill(LoggedInUser user, String quotationUuid, Long shiftingId) {
        Company company = company(user);
        LorryReceipt lr = new LorryReceipt();
        lr.setLrDate(LocalDate.now());
        lr.setStatus(LrStatus.DRAFT);
        lr.setPaymentTerm(options.defaultCode(OptionLists.LR_PAYMENT_TERM));
        lr.setGstPayer(options.defaultCode(OptionLists.GST_PAYER));
        lr.setRiskType(options.defaultCode(OptionLists.RISK_TYPE));
        lr.setBillingParty(options.defaultCode(OptionLists.LR_BILLING_PARTY));
        lr.setTerms(defaultTerms());
        lr.setFromCity(company.getCity());
        lr.setFromStateCode(company.getStateCode());

        Quotation quotation = null;
        Shifting shifting = null;
        if (StringUtils.hasText(quotationUuid)) {
            quotation = quotation(user, quotationUuid);
            if (!"ACCEPTED".equals(quotation.getStatus())) {
                throw new IllegalArgumentException("Only an accepted quotation can be turned into an LR.");
            }
            if (quotation.getShiftingId() != null) shifting = shiftingRepository.findById(quotation.getShiftingId()).orElse(null);
        } else if (shiftingId != null) {
            shifting = shifting(user, shiftingId);
            if (shifting.getAcceptedQuotationId() != null) {
                quotation = quotationRepository.findById(shifting.getAcceptedQuotationId()).orElse(null);
            }
        }
        if (quotation != null) fromQuotation(lr, quotation);
        if (shifting != null) fromShifting(lr, shifting, quotation == null);
        if (lr.getShiftingId() != null) {
            // Household goods: owner's risk and the household terms (Phase G3).
            lr.setTerms(defaultTerms(true));
            if (options.isValid(OptionLists.RISK_TYPE, "OWNER")) lr.setRiskType("OWNER");
        }
        if (lr.getDemurrageFreeDays() == null) {
            String free = options.meta(OptionLists.LR_RULE, "DEMURRAGE_FREE_DAYS").path("value").asText(null);
            if (StringUtils.hasText(free) && free.matches("\\d{1,2}")) lr.setDemurrageFreeDays(Integer.parseInt(free));
        }
        if (lr.getCharges().isEmpty()) {
            LrCharge c = new LrCharge();
            c.setChargeCode(options.defaultCode(OptionLists.LR_CHARGE));
            c.setDescription(label(OptionLists.LR_CHARGE, c.getChargeCode()));
            c.setRateBasis(options.meta(OptionLists.LR_CHARGE, c.getChargeCode()).path("basis").asText(null));
            c.setQuantity(BigDecimal.ONE);
            lr.replaceCharges(new ArrayList<>(List.of(c)));
        }
        if (lr.getPackages().isEmpty()) {
            LrPackage p = new LrPackage();
            p.setPackingType(options.defaultCode(OptionLists.PACKING_TYPE));
            lr.replacePackages(new ArrayList<>(List.of(p)));
        }
        totals(lr);
        return toData(lr);
    }

    private void fromQuotation(LorryReceipt lr, Quotation q) {
        lr.setQuotationId(q.getQuotationId());
        lr.setShiftingId(q.getShiftingId());
        Customer customer = customerRepository.findById(q.getCustomerId()).orElse(null);
        boolean move = "MOVE".equals(q.getQuoteType());
        if (customer != null) {
            lr.setCustomerId(customer.getCustomerId());
            LrParty party = party(customer);
            if (move) {
                lr.setConsignor(withPlace(copy(party), q.getFromAddress(), q.getFromCity(), q.getFromStateCode(), q.getFromPincode()));
                lr.setConsignee(withPlace(copy(party), q.getToAddress(), q.getToCity(), q.getToStateCode(), q.getToPincode()));
                lr.setBillingParty("CONSIGNOR");
            } else if (customer.getRoles().contains("CONSIGNEE") && !customer.getRoles().contains("CONSIGNOR")) {
                lr.setConsignee(party);
                lr.setBillingParty("CONSIGNEE");
            } else {
                lr.setConsignor(party);
                lr.setBillingParty("CONSIGNOR");
            }
        }
        if (StringUtils.hasText(q.getFromCity())) {
            lr.setFromCity(q.getFromCity());
            lr.setFromStateCode(q.getFromStateCode());
        }
        if (StringUtils.hasText(q.getToCity())) {
            lr.setToCity(q.getToCity());
            lr.setToStateCode(q.getToStateCode());
        }
        lr.setDeclaredValue(q.getDeclaredValue());
        if (StringUtils.hasText(q.getLrPaymentTerm()) && options.isValid(OptionLists.LR_PAYMENT_TERM, q.getLrPaymentTerm())) {
            lr.setPaymentTerm(q.getLrPaymentTerm());
        } else if (customer != null && StringUtils.hasText(customer.getDefaultLrPaymentTerm())) {
            lr.setPaymentTerm(customer.getDefaultLrPaymentTerm());
        }
        if (!move) {
            LrPackage p = new LrPackage();
            p.setPackingType(options.defaultCode(OptionLists.PACKING_TYPE));
            p.setDescription(q.getMaterial());
            p.setActualWeight(q.getWeightKg());
            p.setChargedWeight(q.getWeightKg());
            lr.replacePackages(new ArrayList<>(List.of(p)));
        }
        boolean discounted = q.getDiscountAmount() != null && q.getDiscountAmount().signum() > 0;
        List<LrCharge> charges = new ArrayList<>();
        for (QuotationLine l : q.getLines()) {
            LrCharge c = new LrCharge();
            c.setChargeCode(lrChargeCode(l.getChargeCode()));
            c.setDescription(l.getDescription());
            boolean lump = discounted || "PERCENT".equals(l.getRateBasis()) || l.getRate() == null;
            if (lump) {
                c.setRateBasis("LUMP_SUM");
                c.setQuantity(BigDecimal.ONE);
                c.setRate(l.getTaxableValue() != null ? l.getTaxableValue() : l.getAmount());
            } else {
                c.setRateBasis(l.getRateBasis());
                c.setQuantity(l.getQuantity());
                c.setRate(l.getRate());
            }
            charges.add(c);
        }
        if (!charges.isEmpty()) lr.replaceCharges(charges);
    }

    /** Quotation charge heads mapped to LR charges: transport becomes freight, loading/unloading hamali. */
    private String lrChargeCode(String quoteCode) {
        if (quoteCode != null && options.isValid(OptionLists.LR_CHARGE, quoteCode)) return quoteCode;
        if ("TRANSPORT".equals(quoteCode) || "CAR_TRANSPORT".equals(quoteCode)) return "FREIGHT";
        if ("LOADING".equals(quoteCode) || "UNLOADING".equals(quoteCode)) return "HAMALI";
        return options.isValid(OptionLists.LR_CHARGE, "OTHER") ? "OTHER" : options.defaultCode(OptionLists.LR_CHARGE);
    }

    /** Household move: consignor and consignee are the customer; packages and value come from the inventory. */
    private void fromShifting(LorryReceipt lr, Shifting s, boolean fillParties) {
        lr.setShiftingId(s.getShiftingId());
        Customer customer = s.getCustomer();
        if (fillParties && customer != null) {
            lr.setCustomerId(customer.getCustomerId());
            LrParty party = party(customer);
            lr.setConsignor(withPlace(copy(party), s.getFromAddress(), s.getShiftFromCity(), s.getFromStateCode(), s.getFromPincode()));
            lr.setConsignee(withPlace(copy(party), s.getToAddress(), s.getShiftToCity(), s.getToStateCode(), s.getToPincode()));
            lr.setBillingParty("CONSIGNOR");
            if (StringUtils.hasText(s.getShiftFromCity())) {
                lr.setFromCity(s.getShiftFromCity());
                lr.setFromStateCode(s.getFromStateCode());
            }
            lr.setToCity(s.getShiftToCity());
            lr.setToStateCode(s.getToStateCode());
        }
        List<ShiftInventoryItem> items = inventoryRepository.findByShifting_ShiftingIdOrderByIdAsc(s.getShiftingId());
        int count = 0;
        BigDecimal value = BigDecimal.ZERO;
        for (ShiftInventoryItem i : items) {
            int qty = i.getQuantity() == null || i.getQuantity() < 1 ? 1 : i.getQuantity();
            count += qty;
            if (i.getDeclaredValue() != null) value = value.add(BigDecimal.valueOf(i.getDeclaredValue()).multiply(BigDecimal.valueOf(qty)));
        }
        LrPackage p = new LrPackage();
        p.setPackageCount(count > 0 ? count : null);
        p.setPackingType(options.isValid(OptionLists.PACKING_TYPE, "HOUSEHOLD") ? "HOUSEHOLD" : options.defaultCode(OptionLists.PACKING_TYPE));
        p.setDescription("Used household goods and personal effects");
        lr.replacePackages(new ArrayList<>(List.of(p)));
        if (value.signum() > 0 && lr.getDeclaredValue() == null) lr.setDeclaredValue(value.setScale(2, RoundingMode.HALF_UP));
    }

    // ── Writing ─────────────────────────────────────────────────────

    @Transactional
    public LrData create(LoggedInUser user, LrData data) {
        Company company = company(user);
        checkModule(company);
        LorryReceipt lr = new LorryReceipt();
        lr.setUuid(UUID.randomUUID().toString());
        lr.setCompanyId(company.getCompanyId());
        lr.setStatus(LrStatus.DRAFT);
        lr.setCreatedBy(user.getStaffId());
        lr.setCreatedAt(LocalDateTime.now());
        apply(data, lr, user);
        lr.setUpdatedAt(LocalDateTime.now());
        return toData(repository.save(lr));
    }

    /** Edits a draft or a booked LR that has not left yet. A booked LR keeps its number. */
    @Transactional
    public LrData update(LoggedInUser user, String uuid, LrData data) {
        LorryReceipt lr = load(user, uuid);
        requireEditable(lr);
        apply(data, lr, user);
        lr.setUpdatedAt(LocalDateTime.now());
        return toData(repository.save(lr));
    }

    @Transactional
    public void delete(LoggedInUser user, String uuid) {
        LorryReceipt lr = load(user, uuid);
        requireStatus(lr, "delete", LrStatus.DRAFT);
        detachFromChallan(lr);
        lr.setIsDelete(true);
        lr.setUpdatedAt(LocalDateTime.now());
        repository.save(lr);
    }

    /** Checks the LR is complete, gives it its number and locks in the company details. */
    @Transactional
    public LrData book(LoggedInUser user, String uuid) {
        LorryReceipt lr = load(user, uuid);
        if (LrStatus.BOOKED.equals(lr.getStatus())) return toData(lr);
        requireStatus(lr, "book", LrStatus.DRAFT);
        List<String> missing = new ArrayList<>();
        if (!StringUtils.hasText(lr.getConsignor().getName())) missing.add("consignor");
        if (!StringUtils.hasText(lr.getConsignee().getName())) missing.add("consignee");
        if (!StringUtils.hasText(lr.getFromCity())) missing.add("from city");
        if (!StringUtils.hasText(lr.getToCity())) missing.add("to city");
        if (lr.getTotalPackages() == null || lr.getTotalPackages() < 1) missing.add("number of packages");
        if ("OTHER".equals(lr.getBillingParty()) && !StringUtils.hasText(lr.getBilling().getName())) missing.add("billing party");
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("Add the " + String.join(", ", missing) + " before booking.");
        }
        Company company = company(user);
        if (!StringUtils.hasText(lr.getLrNo())) lr.setLrNo(numberService.nextNumber(company.getCompanyId(), DOC_TYPE));
        if (lr.getLrDate() == null) lr.setLrDate(LocalDate.now());
        lr.setStatus(LrStatus.BOOKED);
        lr.setBookedAt(LocalDateTime.now());
        lr.setCompanySnapshot(json(companySnapshot(company)));
        lr.setUpdatedAt(LocalDateTime.now());
        return toData(repository.save(lr));
    }

    /** Marks a booked LR as on its way, for LRs that travel without a challan (e.g. a shifting's own truck). */
    @Transactional
    public LrData dispatch(LoggedInUser user, String uuid) {
        LorryReceipt lr = load(user, uuid);
        if (LrStatus.IN_TRANSIT.equals(lr.getStatus())) return toData(lr);
        requireStatus(lr, "dispatch", LrStatus.BOOKED);
        if (lr.getChallanId() != null) {
            throw new IllegalArgumentException("This LR is on a challan. Dispatch the challan instead.");
        }
        markInTransit(lr, LocalDateTime.now());
        return toData(repository.save(lr));
    }

    /**
     * Sets the design (template) this LR's PDFs use, in any status: the design changes only the
     * look, not the content. Null goes back to the company's default design.
     */
    @Transactional
    public LrData setTemplate(LoggedInUser user, String uuid, Long templateId) {
        LorryReceipt lr = load(user, uuid);
        lr.setTemplateId(templateId);
        lr.setUpdatedAt(LocalDateTime.now());
        return toData(repository.save(lr));
    }

    void markInTransit(LorryReceipt lr, LocalDateTime when) {
        lr.setStatus(LrStatus.IN_TRANSIT);
        lr.setDispatchedAt(when);
        lr.setUpdatedAt(when);
    }

    @Transactional
    public LrData cancel(LoggedInUser user, String uuid, String reason, String note) {
        LorryReceipt lr = load(user, uuid);
        if (LrStatus.DRAFT.equals(lr.getStatus())) {
            throw new IllegalArgumentException("A draft has no number yet. Delete it instead.");
        }
        requireStatus(lr, "cancel", LrStatus.BOOKED);
        if (lr.getChallanId() != null) {
            Challan c = challanRepository.findById(lr.getChallanId()).orElse(null);
            if (c != null && !LrStatus.CHALLAN_DRAFT.equals(c.getStatus())) {
                throw new IllegalArgumentException("This LR is on a dispatched challan and can't be cancelled.");
            }
        }
        String code = StringUtils.hasText(reason) ? reason : options.defaultCode(OptionLists.LR_CANCEL_REASON);
        if (!options.isValid(OptionLists.LR_CANCEL_REASON, code)) throw new IllegalArgumentException("Unknown reason " + reason);
        detachFromChallan(lr);
        lr.setStatus(LrStatus.CANCELLED);
        lr.setCancelledAt(LocalDateTime.now());
        lr.setCancelReason(code);
        lr.setCancelNote(StringUtils.hasText(note) ? note.trim() : null);
        lr.setUpdatedAt(LocalDateTime.now());
        return toData(repository.save(lr));
    }

    /**
     * Records proof of delivery and marks the LR delivered. When every LR on a dispatched
     * challan is delivered or cancelled, the challan is marked arrived.
     */
    @Transactional
    public LrData recordPod(LoggedInUser user, String uuid, PodData pod, MultipartFile photo, MultipartFile signature) {
        LorryReceipt lr = load(user, uuid);
        requireStatus(lr, "record delivery for", LrStatus.BOOKED, LrStatus.IN_TRANSIT, LrStatus.DELIVERED);
        if (pod == null || !StringUtils.hasText(pod.getReceivedBy())) {
            throw new IllegalArgumentException("Enter who received the goods.");
        }
        String condition = StringUtils.hasText(pod.getCondition()) ? pod.getCondition() : options.defaultCode(OptionLists.POD_CONDITION);
        if (!options.isValid(OptionLists.POD_CONDITION, condition)) throw new IllegalArgumentException("Unknown condition " + condition);
        if (options.meta(OptionLists.POD_CONDITION, condition).path("needsRemarks").asBoolean(false)
                && !StringUtils.hasText(pod.getRemarks())) {
            throw new IllegalArgumentException("Describe the shortage or damage in the remarks.");
        }
        String folder = "lr-pod/" + lr.getCompanyId() + "/" + lr.getUuid() + "/";
        try {
            if (photo != null && !photo.isEmpty()) {
                checkImage(photo);
                lr.setPodPhotoKey(storage.uploadFile(photo, POD_STORAGE, folder).getS3Key());
            }
            if (signature != null && !signature.isEmpty()) {
                checkImage(signature);
                lr.setPodSignatureKey(storage.uploadFile(signature, POD_STORAGE, folder).getS3Key());
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.error("POD upload failed for LR {}: {}", uuid, e.getMessage(), e);
            throw new IllegalStateException("Could not save the POD photo or signature. Please try again.");
        }
        LocalDateTime when = pod.getDeliveredAt() != null ? pod.getDeliveredAt() : LocalDateTime.now();
        if (lr.getDispatchedAt() == null) lr.setDispatchedAt(when);
        lr.setPodReceivedBy(pod.getReceivedBy().trim());
        lr.setPodReceiverPhone(trim(pod.getReceiverPhone()));
        lr.setPodCondition(condition);
        lr.setPodRemarks(trim(pod.getRemarks()));
        lr.setPodRecordedBy(user.getStaffId());
        lr.setDeliveredAt(when);
        lr.setStatus(LrStatus.DELIVERED);
        lr.setUpdatedAt(LocalDateTime.now());
        repository.save(lr);
        closeChallanIfDone(lr.getChallanId());
        return toData(lr);
    }

    private void closeChallanIfDone(Long challanId) {
        if (challanId == null) return;
        Challan c = challanRepository.findById(challanId).orElse(null);
        if (c == null || !LrStatus.CHALLAN_DISPATCHED.equals(c.getStatus())) return;
        boolean done = repository.findByLrIdIn(c.getLrIds()).stream()
                .allMatch(l -> LrStatus.DELIVERED.equals(l.getStatus()) || LrStatus.CANCELLED.equals(l.getStatus()));
        if (done) {
            c.setStatus(LrStatus.CHALLAN_ARRIVED);
            c.setArrivedAt(LocalDateTime.now());
            c.setUpdatedAt(LocalDateTime.now());
            challanRepository.save(c);
        }
    }

    /** POD photo or signature bytes, for the apps to show. */
    @Transactional(readOnly = true)
    public byte[] podImage(LoggedInUser user, String uuid, String kind) {
        LorryReceipt lr = load(user, uuid);
        String key = "signature".equalsIgnoreCase(kind) ? lr.getPodSignatureKey() : lr.getPodPhotoKey();
        if (!StringUtils.hasText(key)) throw new NoSuchElementException("No POD " + kind + " for this LR");
        return storage.downloadFile(key, POD_STORAGE);
    }

    // ── PDF data ────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public LorryReceipt entity(LoggedInUser user, String uuid) {
        return load(user, uuid);
    }

    /**
     * Variables the LR templates read: lr, packages, charges, copies (one page each) and the POD
     * images. {@code copyCodes} picks LR_COPY codes; empty means the list's default copies.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> templateVariables(LorryReceipt lr, List<String> copyCodes) {
        LrData d = toData(lr);
        Map<String, Object> m = mapper.convertValue(d, Map.class);
        for (String k : List.of("goodsValue", "declaredValue", "insuranceAmount", "totalActualWeight",
                "totalChargedWeight", "freightTotal", "advanceReceived", "balanceDue")) {
            m.put(k, readField(d, k));
        }
        m.put("lrDate", fmt(lr.getLrDate()));
        m.put("goodsInvoiceDate", fmt(lr.getGoodsInvoiceDate()));
        m.put("ewayBillValidTill", fmt(lr.getEwayBillValidTill()));
        m.put("deliveredAt", lr.getDeliveredAt() == null ? null : lr.getDeliveredAt().format(DATE_TIME));
        m.put("fromStateName", options.stateName(lr.getFromStateCode()));
        m.put("toStateName", options.stateName(lr.getToStateCode()));
        m.put("gstPayerLabel", label(OptionLists.GST_PAYER, lr.getGstPayer()));
        m.put("riskTypeLabel", label(OptionLists.RISK_TYPE, lr.getRiskType()));
        m.put("cancelled", LrStatus.CANCELLED.equals(lr.getStatus()));
        m.put("delivered", LrStatus.DELIVERED.equals(lr.getStatus()));
        m.put("consignor", partyView(lr.getConsignor()));
        m.put("consignee", partyView(lr.getConsignee()));
        m.put("payer", partyView(lr.payer()));
        m.put("billingPartyLabel", label(OptionLists.LR_BILLING_PARTY, lr.getBillingParty()));
        // Phase G3: barcode of the LR number and the demurrage line.
        m.put("barcodeBase64", lr.getLrNo() == null ? null : com.cargosetu.utils.QrCodes.code128Base64(lr.getLrNo(), 360, 60));
        m.put("demurragePerDay", lr.getDemurragePerDay());
        m.put("demurrageFreeDays", lr.getDemurrageFreeDays());

        List<Map<String, Object>> packages = new ArrayList<>();
        for (LrPackage p : lr.getPackages()) {
            Map<String, Object> row = new HashMap<>();
            row.put("packageCount", p.getPackageCount());
            row.put("packingType", label(OptionLists.PACKING_TYPE, p.getPackingType()));
            row.put("description", p.getDescription());
            row.put("hsnCode", p.getHsnCode());
            row.put("actualWeight", p.getActualWeight());
            row.put("chargedWeight", p.getChargedWeight());
            packages.add(row);
        }
        List<Map<String, Object>> charges = new ArrayList<>();
        for (LrCharge c : lr.getCharges()) {
            Map<String, Object> row = new HashMap<>();
            row.put("description", StringUtils.hasText(c.getDescription()) ? c.getDescription() : label(OptionLists.LR_CHARGE, c.getChargeCode()));
            row.put("amount", c.getAmount());
            row.put("quantityText", quantityText(c));
            charges.add(row);
        }
        List<Map<String, Object>> copies = new ArrayList<>();
        List<OptionItem> all = options.list(OptionLists.LR_COPY);
        for (OptionItem o : all) {
            boolean wanted = copyCodes == null || copyCodes.isEmpty() ? Boolean.TRUE.equals(o.getIsDefault()) : copyCodes.contains(o.getCode());
            if (!wanted) continue;
            var meta = OptionListService.parseMeta(o);
            Map<String, Object> c = new HashMap<>();
            c.put("code", o.getCode());
            c.put("label", o.getLabel());
            c.put("color", meta.path("color").asText("#444444"));
            c.put("hideFreight", meta.path("hideFreight").asBoolean(false));
            c.put("paper", meta.path("paper").asText("#ffffff"));
            copies.add(c);
        }
        if (copies.isEmpty()) copies.add(Map.of("code", "ORIGINAL", "label", "Original", "color", "#444444", "hideFreight", false, "paper", "#ffffff"));

        Map<String, Object> vars = new HashMap<>();
        vars.put("lr", m);
        vars.put("packages", packages);
        vars.put("charges", charges);
        vars.put("copies", copies);
        vars.put("podSignatureBase64", imageBase64(lr.getPodSignatureKey()));
        return vars;
    }

    private String imageBase64(String key) {
        if (!StringUtils.hasText(key)) return null;
        try {
            return Base64.getEncoder().encodeToString(storage.downloadFile(key, POD_STORAGE));
        } catch (Exception e) {
            log.warn("Could not load POD image {}: {}", key, e.getMessage());
            return null;
        }
    }

    // ── Mapping ─────────────────────────────────────────────────────

    private void apply(LrData d, LorryReceipt lr, LoggedInUser user) {
        Integer companyId = lr.getCompanyId() != null ? lr.getCompanyId() : user.getCompanyId();
        if (d.getQuotationId() != null && !Objects.equals(d.getQuotationId(), lr.getQuotationId())) {
            Quotation q = quotationRepository.findById(d.getQuotationId())
                    .filter(x -> Objects.equals(x.getCompanyId(), companyId))
                    .orElseThrow(() -> new IllegalArgumentException("Quotation not found"));
            lr.setQuotationId(q.getQuotationId());
        }
        if (d.getShiftingId() != null && !Objects.equals(d.getShiftingId(), lr.getShiftingId())) {
            lr.setShiftingId(shifting(user, d.getShiftingId()).getShiftingId());
        }
        if (d.getTripId() != null) {
            Trip t = tripRepository.findById(d.getTripId())
                    .filter(x -> Objects.equals(x.getCompanyId(), companyId))
                    .orElseThrow(() -> new IllegalArgumentException("Trip not found"));
            lr.setTripId(t.getTripId());
            if (d.getVehicleId() == null && !StringUtils.hasText(d.getVehicleNo()) && t.getVehicle() != null) {
                d.setVehicleId(t.getVehicle().getId());
            }
            if (d.getDriverId() == null && !StringUtils.hasText(d.getDriverName()) && t.getDriver() != null) {
                d.setDriverId(t.getDriver().getId());
            }
        } else {
            lr.setTripId(null);
        }
        lr.setBranchId(d.getBranchId());
        lr.setLrDate(d.getLrDate() != null ? d.getLrDate() : (lr.getLrDate() != null ? lr.getLrDate() : LocalDate.now()));

        lr.setConsignor(party(d.getConsignor(), companyId, "Consignor"));
        lr.setConsignee(party(d.getConsignee(), companyId, "Consignee"));
        String billing = StringUtils.hasText(d.getBillingParty()) ? d.getBillingParty() : options.defaultCode(OptionLists.LR_BILLING_PARTY);
        checkOption(OptionLists.LR_BILLING_PARTY, billing, "billing party");
        lr.setBillingParty(billing);
        lr.setBilling("OTHER".equals(billing) ? party(d.getBilling(), companyId, "Billing party") : new LrParty());
        Long payerCustomer = lr.payer().getCustomerId();
        lr.setCustomerId(payerCustomer != null ? payerCustomer
                : (d.getCustomerId() != null ? customer(companyId, d.getCustomerId()).getCustomerId()
                : firstNonNull(lr.getConsignor().getCustomerId(), lr.getConsignee().getCustomerId())));

        lr.setFromCity(trim(d.getFromCity()));
        lr.setFromStateCode(stateCode(d.getFromStateCode(), "from state"));
        lr.setToCity(trim(d.getToCity()));
        lr.setToStateCode(stateCode(d.getToStateCode(), "to state"));

        applyVehicle(d, lr, companyId);

        lr.setGoodsInvoiceNo(trim(d.getGoodsInvoiceNo()));
        lr.setGoodsInvoiceDate(d.getGoodsInvoiceDate());
        lr.setGoodsValue(nonNegative(d.getGoodsValue(), "Goods value"));
        String eway = trim(d.getEwayBillNo());
        if (eway != null) {
            eway = eway.replaceAll("\\s", "");
            if (!eway.matches("\\d{12}")) throw new IllegalArgumentException("An e-way bill number has 12 digits.");
        }
        lr.setEwayBillNo(eway);
        lr.setEwayBillValidTill(d.getEwayBillValidTill());
        lr.setDeclaredValue(nonNegative(d.getDeclaredValue(), "Declared value"));

        String term = StringUtils.hasText(d.getPaymentTerm()) ? d.getPaymentTerm() : options.defaultCode(OptionLists.LR_PAYMENT_TERM);
        checkOption(OptionLists.LR_PAYMENT_TERM, term, "payment term");
        lr.setPaymentTerm(term);
        String payer = StringUtils.hasText(d.getGstPayer()) ? d.getGstPayer() : options.defaultCode(OptionLists.GST_PAYER);
        checkOption(OptionLists.GST_PAYER, payer, "GST payer");
        lr.setGstPayer(payer);
        String risk = StringUtils.hasText(d.getRiskType()) ? d.getRiskType() : options.defaultCode(OptionLists.RISK_TYPE);
        checkOption(OptionLists.RISK_TYPE, risk, "risk type");
        lr.setRiskType(risk);
        lr.setInsuranceCompany(trim(d.getInsuranceCompany()));
        lr.setInsurancePolicyNo(trim(d.getInsurancePolicyNo()));
        lr.setInsuranceAmount(nonNegative(d.getInsuranceAmount(), "Insurance amount"));

        List<LrPackage> packages = new ArrayList<>();
        int order = 0;
        for (LrPackageData p : Optional.ofNullable(d.getPackages()).orElse(List.of())) {
            if (p == null) continue;
            boolean blank = p.getPackageCount() == null && !StringUtils.hasText(p.getDescription())
                    && p.getActualWeight() == null && p.getChargedWeight() == null;
            if (blank) continue;
            if (p.getPackageCount() != null && p.getPackageCount() < 0) throw new IllegalArgumentException("Package count can't be negative.");
            LrPackage e = new LrPackage();
            e.setSortOrder(order++);
            e.setPackageCount(p.getPackageCount());
            String type = StringUtils.hasText(p.getPackingType()) ? p.getPackingType() : options.defaultCode(OptionLists.PACKING_TYPE);
            checkOption(OptionLists.PACKING_TYPE, type, "packing type");
            e.setPackingType(type);
            e.setDescription(trim(p.getDescription()));
            e.setHsnCode(trim(p.getHsnCode()));
            e.setActualWeight(nonNegative(p.getActualWeight(), "Actual weight"));
            e.setChargedWeight(nonNegative(p.getChargedWeight() != null ? p.getChargedWeight() : p.getActualWeight(), "Charged weight"));
            packages.add(e);
        }
        lr.replacePackages(packages);

        List<LrCharge> charges = new ArrayList<>();
        order = 0;
        for (LrChargeData c : Optional.ofNullable(d.getCharges()).orElse(List.of())) {
            if (c == null || (c.getRate() == null && !StringUtils.hasText(c.getChargeCode()))) continue;
            LrCharge e = new LrCharge();
            e.setSortOrder(order++);
            String code = StringUtils.hasText(c.getChargeCode()) ? c.getChargeCode() : options.defaultCode(OptionLists.LR_CHARGE);
            checkOption(OptionLists.LR_CHARGE, code, "charge");
            e.setChargeCode(code);
            e.setDescription(StringUtils.hasText(c.getDescription()) ? c.getDescription().trim() : label(OptionLists.LR_CHARGE, code));
            String basis = StringUtils.hasText(c.getRateBasis()) ? c.getRateBasis()
                    : options.meta(OptionLists.LR_CHARGE, code).path("basis").asText(options.defaultCode(OptionLists.RATE_BASIS));
            checkOption(OptionLists.RATE_BASIS, basis, "rate basis");
            e.setRateBasis(basis);
            e.setQuantity(nonNegative(c.getQuantity() != null ? c.getQuantity() : BigDecimal.ONE, "Quantity"));
            e.setRate(nonNegative(c.getRate(), "Rate"));
            charges.add(e);
        }
        lr.replaceCharges(charges);
        lr.setAdvanceReceived(nonNegative(d.getAdvanceReceived(), "Advance"));
        lr.setRemarks(trim(d.getRemarks()));
        lr.setTerms(d.getTerms() != null ? trim(d.getTerms()) : (lr.getTerms() != null ? lr.getTerms() : defaultTerms(lr.getShiftingId() != null)));
        lr.setTemplateId(d.getTemplateId());
        totals(lr);
        if (lr.getAdvanceReceived() != null && lr.getAdvanceReceived().compareTo(lr.getFreightTotal()) > 0) {
            throw new IllegalArgumentException("The advance can't be more than the freight.");
        }
    }

    private void applyVehicle(LrData d, LorryReceipt lr, Integer companyId) {
        if (d.getVehicleId() != null) {
            Vehicle v = vehicleRepository.findById(d.getVehicleId())
                    .filter(x -> Objects.equals(x.getCompanyId(), companyId))
                    .orElseThrow(() -> new IllegalArgumentException("Vehicle not found"));
            lr.setVehicleId(v.getId());
            lr.setVehicleNo(StringUtils.hasText(v.getRegistrationNumber()) ? v.getRegistrationNumber() : v.getVehicleNo());
        } else {
            lr.setVehicleId(null);
            lr.setVehicleNo(vehicleNo(d.getVehicleNo()));
        }
        if (d.getDriverId() != null) {
            Driver dr = driverRepository.findById(d.getDriverId())
                    .filter(x -> Objects.equals(x.getCompanyId(), companyId))
                    .orElseThrow(() -> new IllegalArgumentException("Driver not found"));
            lr.setDriverId(dr.getId());
            lr.setDriverName(dr.getName());
            lr.setDriverPhone(phone(dr.getPhoneCountryCode(), dr.getPhoneNumber()));
            lr.setDriverLicenseNo(StringUtils.hasText(d.getDriverLicenseNo()) ? licence(d.getDriverLicenseNo()) : licence(dr.getLicenseNumber()));
        } else {
            lr.setDriverId(null);
            lr.setDriverName(trim(d.getDriverName()));
            lr.setDriverPhone(trim(d.getDriverPhone()));
            lr.setDriverLicenseNo(licence(d.getDriverLicenseNo()));
        }
        if (d.getDemurrageFreeDays() != null && (d.getDemurrageFreeDays() < 0 || d.getDemurrageFreeDays() > 90)) {
            throw new IllegalArgumentException("Free days before demurrage must be 0 to 90.");
        }
        lr.setDemurrageFreeDays(d.getDemurrageFreeDays());
        lr.setDemurragePerDay(nonNegative(d.getDemurragePerDay(), "Demurrage per day"));
    }

    /** Amounts per charge and the LR's totals. */
    static void totals(LorryReceipt lr) {
        int count = 0;
        BigDecimal actual = BigDecimal.ZERO;
        BigDecimal charged = BigDecimal.ZERO;
        for (LrPackage p : lr.getPackages()) {
            if (p.getPackageCount() != null) count += p.getPackageCount();
            if (p.getActualWeight() != null) actual = actual.add(p.getActualWeight());
            if (p.getChargedWeight() != null) charged = charged.add(p.getChargedWeight());
        }
        BigDecimal freight = BigDecimal.ZERO;
        for (LrCharge c : lr.getCharges()) {
            BigDecimal qty = c.getQuantity() == null ? BigDecimal.ONE : c.getQuantity();
            BigDecimal amount = c.getRate() == null ? BigDecimal.ZERO : c.getRate().multiply(qty).setScale(2, RoundingMode.HALF_UP);
            c.setAmount(amount);
            freight = freight.add(amount);
        }
        lr.setTotalPackages(count);
        lr.setTotalActualWeight(actual.setScale(2, RoundingMode.HALF_UP));
        lr.setTotalChargedWeight(charged.setScale(2, RoundingMode.HALF_UP));
        lr.setFreightTotal(freight.setScale(2, RoundingMode.HALF_UP));
    }

    LrData toData(LorryReceipt lr) {
        LrData d = new LrData();
        d.setLrId(lr.getLrId());
        d.setUuid(lr.getUuid());
        d.setLrNo(lr.getLrNo());
        d.setDisplayNo(StringUtils.hasText(lr.getLrNo()) ? lr.getLrNo() : "Draft");
        d.setLrDate(lr.getLrDate());
        d.setStatus(lr.getStatus());
        d.setStatusLabel(label(OptionLists.LR_STATUS, lr.getStatus()));
        d.setBranchId(lr.getBranchId());
        d.setQuotationId(lr.getQuotationId());
        if (lr.getQuotationId() != null) {
            quotationRepository.findById(lr.getQuotationId()).ifPresent(q -> {
                d.setQuotationUuid(q.getUuid());
                d.setQuotationNo(q.getQuotationNo());
            });
        }
        d.setShiftingId(lr.getShiftingId());
        d.setTripId(lr.getTripId());
        d.setChallanId(lr.getChallanId());
        if (lr.getChallanId() != null) {
            challanRepository.findById(lr.getChallanId()).ifPresent(c -> {
                d.setChallanUuid(c.getUuid());
                d.setChallanNo(StringUtils.hasText(c.getChallanNo()) ? c.getChallanNo() : "Draft challan");
            });
        }
        d.setCustomerId(lr.getCustomerId());
        d.setConsignor(copy(lr.getConsignor()));
        d.setConsignee(copy(lr.getConsignee()));
        d.setBillingParty(lr.getBillingParty());
        d.setBilling(copy(lr.getBilling()));
        d.setPayerName(lr.payer() == null ? null : lr.payer().getName());
        d.setFromCity(lr.getFromCity());
        d.setFromStateCode(lr.getFromStateCode());
        d.setToCity(lr.getToCity());
        d.setToStateCode(lr.getToStateCode());
        d.setVehicleId(lr.getVehicleId());
        d.setVehicleNo(lr.getVehicleNo());
        d.setDriverId(lr.getDriverId());
        d.setDriverName(lr.getDriverName());
        d.setDriverPhone(lr.getDriverPhone());
        d.setDriverLicenseNo(lr.getDriverLicenseNo());
        d.setDemurrageFreeDays(lr.getDemurrageFreeDays());
        d.setDemurragePerDay(lr.getDemurragePerDay());
        d.setGoodsInvoiceNo(lr.getGoodsInvoiceNo());
        d.setGoodsInvoiceDate(lr.getGoodsInvoiceDate());
        d.setGoodsValue(lr.getGoodsValue());
        d.setEwayBillNo(lr.getEwayBillNo());
        d.setEwayBillValidTill(lr.getEwayBillValidTill());
        d.setDeclaredValue(lr.getDeclaredValue());
        d.setPaymentTerm(lr.getPaymentTerm());
        d.setPaymentTermLabel(label(OptionLists.LR_PAYMENT_TERM, lr.getPaymentTerm()));
        d.setGstPayer(lr.getGstPayer());
        d.setRiskType(lr.getRiskType());
        d.setInsuranceCompany(lr.getInsuranceCompany());
        d.setInsurancePolicyNo(lr.getInsurancePolicyNo());
        d.setInsuranceAmount(lr.getInsuranceAmount());
        List<LrPackageData> packages = new ArrayList<>();
        for (LrPackage p : lr.getPackages()) {
            LrPackageData x = new LrPackageData();
            x.setPackageId(p.getPackageId());
            x.setPackageCount(p.getPackageCount());
            x.setPackingType(p.getPackingType());
            x.setPackingTypeLabel(label(OptionLists.PACKING_TYPE, p.getPackingType()));
            x.setDescription(p.getDescription());
            x.setHsnCode(p.getHsnCode());
            x.setActualWeight(p.getActualWeight());
            x.setChargedWeight(p.getChargedWeight());
            packages.add(x);
        }
        d.setPackages(packages);
        List<LrChargeData> charges = new ArrayList<>();
        for (LrCharge c : lr.getCharges()) {
            LrChargeData x = new LrChargeData();
            x.setChargeId(c.getChargeId());
            x.setChargeCode(c.getChargeCode());
            x.setDescription(c.getDescription());
            x.setRateBasis(c.getRateBasis());
            x.setQuantity(c.getQuantity());
            x.setRate(c.getRate());
            x.setAmount(c.getAmount());
            charges.add(x);
        }
        d.setCharges(charges);
        d.setTotalPackages(lr.getTotalPackages());
        d.setTotalActualWeight(lr.getTotalActualWeight());
        d.setTotalChargedWeight(lr.getTotalChargedWeight());
        d.setFreightTotal(lr.getFreightTotal());
        d.setAdvanceReceived(lr.getAdvanceReceived());
        if (lr.getFreightTotal() != null) {
            d.setBalanceDue(lr.getFreightTotal().subtract(nz(lr.getAdvanceReceived())));
        }
        d.setRemarks(lr.getRemarks());
        d.setTerms(lr.getTerms());
        d.setTemplateId(lr.getTemplateId());
        d.setBookedAt(lr.getBookedAt());
        d.setDispatchedAt(lr.getDispatchedAt());
        d.setDeliveredAt(lr.getDeliveredAt());
        d.setCancelledAt(lr.getCancelledAt());
        d.setCancelReason(lr.getCancelReason());
        d.setCancelNote(lr.getCancelNote());
        d.setPodReceivedBy(lr.getPodReceivedBy());
        d.setPodReceiverPhone(lr.getPodReceiverPhone());
        d.setPodCondition(lr.getPodCondition());
        d.setPodConditionLabel(label(OptionLists.POD_CONDITION, lr.getPodCondition()));
        d.setPodRemarks(lr.getPodRemarks());
        d.setHasPodPhoto(StringUtils.hasText(lr.getPodPhotoKey()));
        d.setHasPodSignature(StringUtils.hasText(lr.getPodSignatureKey()));
        d.setCreatedAt(lr.getCreatedAt());
        d.setUpdatedAt(lr.getUpdatedAt());
        return d;
    }

    // ── Parties ─────────────────────────────────────────────────────

    /** A party from the app: a picked customer is checked and fills any blank printed field. */
    private LrParty party(LrParty in, Integer companyId, String what) {
        LrParty p = new LrParty();
        if (in == null) return p;
        if (in.getCustomerId() != null) {
            Customer c = customer(companyId, in.getCustomerId());
            LrParty fromCustomer = party(c);
            p.setCustomerId(c.getCustomerId());
            p.setName(firstText(in.getName(), fromCustomer.getName()));
            p.setAddress(firstText(in.getAddress(), fromCustomer.getAddress()));
            p.setCity(firstText(in.getCity(), fromCustomer.getCity()));
            p.setStateCode(firstText(in.getStateCode(), fromCustomer.getStateCode()));
            p.setPincode(firstText(in.getPincode(), fromCustomer.getPincode()));
            p.setGstin(firstText(in.getGstin(), fromCustomer.getGstin()));
            p.setPhone(firstText(in.getPhone(), fromCustomer.getPhone()));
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
            if (!GSTIN.matcher(p.getGstin()).matches()) throw new IllegalArgumentException(what + " GSTIN is not valid.");
            if (p.getStateCode() == null) p.setStateCode(options.stateCodeFromGstin(p.getGstin()));
        }
        p.setStateCode(stateCode(p.getStateCode(), what + " state"));
        if (p.getPincode() != null && !p.getPincode().matches("\\d{6}")) {
            throw new IllegalArgumentException(what + " pincode must have 6 digits.");
        }
        return p;
    }

    /** A customer as a party: billing address, or the default billing/delivery address. */
    LrParty party(Customer c) {
        return Parties.fromCustomer(c);
    }

    private static LrParty withPlace(LrParty p, String address, String city, String stateCode, String pincode) {
        if (StringUtils.hasText(address)) p.setAddress(address);
        if (StringUtils.hasText(city)) p.setCity(city);
        if (StringUtils.hasText(stateCode)) p.setStateCode(stateCode);
        if (pincode != null && pincode.matches("\\d{6}")) p.setPincode(pincode);
        return p;
    }

    static LrParty copy(LrParty in) {
        return Parties.copy(in);
    }

    private Map<String, Object> partyView(LrParty p) {
        Map<String, Object> m = new HashMap<>();
        if (p == null) return m;
        m.put("name", p.getName());
        m.put("address", p.getAddress());
        m.put("city", p.getCity());
        m.put("stateName", options.stateName(p.getStateCode()));
        m.put("pincode", p.getPincode());
        m.put("gstin", p.getGstin());
        m.put("phone", p.getPhone());
        return m;
    }

    // ── Helpers ─────────────────────────────────────────────────────

    private void detachFromChallan(LorryReceipt lr) {
        if (lr.getChallanId() == null) return;
        challanRepository.findById(lr.getChallanId()).ifPresent(c -> {
            c.getLrIds().remove(lr.getLrId());
            c.setUpdatedAt(LocalDateTime.now());
            challanRepository.save(c);
        });
        lr.setChallanId(null);
    }

    private void requireEditable(LorryReceipt lr) {
        requireStatus(lr, "edit", LrStatus.DRAFT, LrStatus.BOOKED);
        if (lr.getChallanId() != null) {
            Challan c = challanRepository.findById(lr.getChallanId()).orElse(null);
            if (c != null && !LrStatus.CHALLAN_DRAFT.equals(c.getStatus())) {
                throw new IllegalArgumentException("This LR has been dispatched and can no longer be edited.");
            }
        }
    }

    private void requireStatus(LorryReceipt lr, String action, String... allowed) {
        for (String s : allowed) if (s.equals(lr.getStatus())) return;
        throw new IllegalArgumentException("A " + label(OptionLists.LR_STATUS, lr.getStatus()).toLowerCase()
                + " LR can't " + action + ".");
    }

    LorryReceipt load(LoggedInUser user, String uuid) {
        LorryReceipt lr = repository.findByUuidAndIsDeleteFalse(uuid)
                .orElseThrow(() -> new NoSuchElementException("LR not found"));
        if (!Objects.equals(lr.getCompanyId(), user.getCompanyId())) throw new NoSuchElementException("LR not found");
        return lr;
    }

    private Company company(LoggedInUser user) {
        if (user == null || user.getCompanyId() == null) throw new IllegalStateException("Create your company first.");
        return companyRepository.findById(user.getCompanyId())
                .orElseThrow(() -> new IllegalStateException("Company not found"));
    }

    private void checkModule(Company company) {
        if (StringUtils.hasText(company.getBusinessType())
                && !options.modulesFor(company.getBusinessType()).contains(MODULE)) {
            throw new IllegalArgumentException("LRs are not turned on for your company type.");
        }
    }

    private Customer customer(Integer companyId, Long customerId) {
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

    private String defaultTerms() {
        return defaultTerms(false);
    }

    /** LR_RULE terms; household moves use DEFAULT_TERMS_HOUSEHOLD when it exists. */
    private String defaultTerms(boolean household) {
        String t = household ? options.meta(OptionLists.LR_RULE, "DEFAULT_TERMS_HOUSEHOLD").path("value").asText(null) : null;
        if (!StringUtils.hasText(t)) t = options.meta(OptionLists.LR_RULE, "DEFAULT_TERMS").path("value").asText(null);
        return StringUtils.hasText(t) ? t : null;
    }

    private static String licence(String no) {
        String v = trim(no);
        if (v == null) return null;
        v = v.toUpperCase(java.util.Locale.ROOT);
        if (v.length() > 30) throw new IllegalArgumentException("Driving licence number is too long.");
        return v;
    }

    private void checkOption(String list, String code, String what) {
        if (!options.isValid(list, code)) throw new IllegalArgumentException("Unknown " + what + " " + code);
    }

    private String label(String list, String code) {
        if (code == null) return null;
        return options.find(list, code).map(OptionItem::getLabel).orElse(code);
    }

    private String stateCode(String code, String what) {
        String c = trim(code);
        if (c == null) return null;
        if (!options.isValid(OptionLists.INDIAN_STATE, c)) throw new IllegalArgumentException("Unknown " + what + " " + code);
        return c;
    }

    private static String vehicleNo(String no) {
        String v = trim(no);
        if (v == null) return null;
        v = v.toUpperCase();
        if (!VEHICLE_NO.matcher(v).matches()) throw new IllegalArgumentException("Vehicle number " + no + " is not valid.");
        return v;
    }

    private void checkImage(MultipartFile f) {
        String type = f.getContentType();
        if (type == null || !type.startsWith("image/")) throw new IllegalArgumentException("POD photo and signature must be images.");
        if (f.getSize() > 8L * 1024 * 1024) throw new IllegalArgumentException("POD images must be under 8 MB.");
    }

    private String quantityText(LrCharge c) {
        if (c.getRateBasis() == null || "LUMP_SUM".equals(c.getRateBasis())) return "";
        String unit = options.meta(OptionLists.RATE_BASIS, c.getRateBasis()).path("unit").asText("");
        String qty = c.getQuantity() == null ? "1" : c.getQuantity().stripTrailingZeros().toPlainString();
        return qty + (unit.isEmpty() ? "" : " " + unit) + " x " + (c.getRate() == null ? "0" : c.getRate().stripTrailingZeros().toPlainString());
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

    private Map<String, Object> companySnapshot(Company c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("companyName", c.getCompanyName());
        m.put("legalName", c.getLegalName());
        m.put("tradeName", c.getTradeName());
        m.put("gstNumber", c.getGstNumber());
        m.put("panNumber", c.getPanNumber());
        m.put("address", c.getAddress());
        m.put("city", c.getCity());
        m.put("stateCode", c.getStateCode());
        m.put("pincode", c.getPincode());
        return m;
    }

    private String json(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            return null;
        }
    }

    static String phone(String countryCode, String number) {
        if (!StringUtils.hasText(number)) return null;
        return (StringUtils.hasText(countryCode) && !"+91".equals(countryCode) ? countryCode + " " : "") + number;
    }

    static String fmt(LocalDate d) {
        return d == null ? null : d.format(DATE);
    }

    static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String firstText(String a, String b) {
        return StringUtils.hasText(a) ? a.trim() : trim(b);
    }

    private static Long firstNonNull(Long a, Long b) {
        return a != null ? a : b;
    }

    static BigDecimal nonNegative(BigDecimal v, String what) {
        if (v != null && v.signum() < 0) throw new IllegalArgumentException(what + " can't be negative.");
        return v;
    }

    static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
