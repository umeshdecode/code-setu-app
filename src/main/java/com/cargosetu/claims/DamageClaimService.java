package com.cargosetu.claims;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.links.DocRef;
import com.cargosetu.links.DocRefResolver;
import com.cargosetu.links.DocType;
import com.cargosetu.links.DocumentLinkService;
import com.cargosetu.lr.entity.DeliveryReceipt;
import com.cargosetu.lr.entity.DeliveryReceiptItem;
import com.cargosetu.lr.entity.LorryReceipt;
import com.cargosetu.lr.entity.LrParty;
import com.cargosetu.lr.repository.DeliveryReceiptRepository;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.movedocs.MoveDocSupport;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import com.cargosetu.voucher.VoucherData;
import com.cargosetu.voucher.VoucherRepository;
import com.cargosetu.voucher.VoucherService;
import jakarta.persistence.criteria.Predicate;
import org.springframework.beans.factory.ObjectProvider;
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
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Damage and shortage claims (Phase G6). A claim is filed against an LR (consignee or billing party)
 * or a move (the customer), item by item; the office then settles it (approved amount per item, the
 * payment, optionally a CLAIM_SETTLEMENT voucher) or rejects it. Both print a letter.
 */
@Service
public class DamageClaimService implements DocRefResolver {

    static final String DOC_TYPE = "DAMAGE_CLAIM";
    static final String VOUCHER_TYPE = "CLAIM_SETTLEMENT";
    static final int MAX_ITEMS = 100;
    static final BigDecimal MAX_AMOUNT = new BigDecimal("100000000");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");

    private final DamageClaimRepository repository;
    private final LorryReceiptRepository lrs;
    private final DeliveryReceiptRepository receipts;
    private final TransitInsuranceRepository insurances;
    private final VoucherRepository vouchers;
    private final ObjectProvider<VoucherService> voucherService;
    private final MoveDocSupport moves;
    private final OptionListService options;
    private final DocumentNumberService numbers;
    private final DocumentLinkService links;

    public DamageClaimService(DamageClaimRepository repository, LorryReceiptRepository lrs, DeliveryReceiptRepository receipts,
                              TransitInsuranceRepository insurances, VoucherRepository vouchers, ObjectProvider<VoucherService> voucherService,
                              MoveDocSupport moves, OptionListService options, DocumentNumberService numbers, DocumentLinkService links) {
        this.repository = repository;
        this.lrs = lrs;
        this.receipts = receipts;
        this.insurances = insurances;
        this.vouchers = vouchers;
        this.voucherService = voucherService;
        this.moves = moves;
        this.options = options;
        this.numbers = numbers;
        this.links = links;
    }

    @Transactional(readOnly = true)
    public Page<DamageClaimData> list(LoggedInUser user, String status, String lrUuid, Long shiftingId, String q, int page, int size) {
        Integer companyId = user.getCompanyId();
        Long lrId = StringUtils.hasText(lrUuid) ? lr(companyId, lrUuid).getLrId() : null;
        Specification<DamageClaim> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("companyId"), companyId));
            p.add(StringUtils.hasText(status) ? root.get("status").in(Arrays.asList(status.split(",")))
                    : cb.notEqual(root.get("status"), DamageClaim.CANCELLED));
            if (lrId != null) p.add(cb.equal(root.get("lrId"), lrId));
            if (shiftingId != null) p.add(cb.equal(root.get("shiftingId"), shiftingId));
            if (StringUtils.hasText(q)) {
                String like = "%" + q.trim().toLowerCase() + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("claimNo")), like), cb.like(cb.lower(root.get("claimantName")), like),
                        cb.like(cb.lower(root.get("claimantPhone")), like)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        return repository.findAll(spec, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.DESC, "claimDate", "claimId"))).map(this::toData);
    }

    /**
     * A new claim filled from the LR (consignee, and the damaged items of its delivery receipt) or the
     * move (the customer), not saved.
     */
    @Transactional(readOnly = true)
    public DamageClaimData draft(LoggedInUser user, String lrUuid, Long shiftingId) {
        Integer companyId = user.getCompanyId();
        DamageClaimData d = new DamageClaimData();
        d.setClaimDate(LocalDate.now());
        if (StringUtils.hasText(lrUuid)) {
            LorryReceipt lr = lr(companyId, lrUuid);
            d.setLrUuid(lr.getUuid());
            d.setLrNo(lr.getLrNo());
            d.setShiftingId(lr.getShiftingId());
            LrParty p = lr.getConsignee();
            if (p != null) {
                d.setClaimantName(p.getName());
                d.setClaimantPhone(p.getPhone());
                d.setClaimantAddress(join(p.getAddress(), p.getCity(), p.getPincode()));
            }
            d.setIncidentPlace(lr.getToCity());
            d.setIncidentDate(lr.getDeliveredAt() == null ? null : lr.getDeliveredAt().toLocalDate());
            receipts.findByCompanyIdAndLrIdOrderByCreatedAtDesc(companyId, lr.getLrId()).stream()
                    .filter(r -> DeliveryReceipt.ACTIVE.equals(r.getStatus())).findFirst()
                    .ifPresent(r -> {
                        for (DeliveryReceiptItem i : r.getItems()) {
                            DamageClaimData.Item x = new DamageClaimData.Item();
                            x.setDescription(i.getDescription());
                            x.setDamageType(i.getDamageType());
                            x.setDamageTypeLabel(options.labelOf(OptionLists.DAMAGE_TYPE, i.getDamageType()));
                            x.setQuantity(i.getQuantity());
                            x.setClaimedAmount(BigDecimal.ZERO);
                            x.setNote(i.getRemark());
                            d.getItems().add(x);
                        }
                    });
        } else {
            Shifting s = moves.shifting(companyId, shiftingId);
            d.setShiftingId(s.getShiftingId());
            d.setClaimantName(MoveDocSupport.customerName(s));
            d.setClaimantPhone(MoveDocSupport.customerPhone(s));
            d.setClaimantAddress(s.getToAddress());
            d.setIncidentPlace(s.getShiftToCity());
            d.setIncidentDate(s.getShiftActualReachedDate() != null ? s.getShiftActualReachedDate() : s.getShiftReachedDate());
            insurances.findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(companyId, s.getShiftingId()).stream()
                    .filter(t -> TransitInsurance.ACTIVE.equals(t.getStatus())).findFirst()
                    .ifPresent(t -> {
                        d.setInsuranceUuid(t.getUuid());
                        d.setInsuranceNo(t.getCertificateNo());
                    });
        }
        totals(d);
        return d;
    }

    @Transactional(readOnly = true)
    public DamageClaimData get(LoggedInUser user, String uuid) {
        return toData(load(user, uuid));
    }

    @Transactional(readOnly = true)
    public DamageClaim entity(LoggedInUser user, String uuid) {
        return load(user, uuid);
    }

    @Transactional
    public DamageClaimData create(LoggedInUser user, DamageClaimData d) {
        if (d == null) throw new IllegalArgumentException("Enter the claim.");
        Integer companyId = user.getCompanyId();
        DamageClaim c = new DamageClaim();
        c.setUuid(UUID.randomUUID().toString());
        c.setCompanyId(companyId);
        if (StringUtils.hasText(d.getLrUuid())) {
            LorryReceipt lr = lr(companyId, d.getLrUuid());
            c.setLrId(lr.getLrId());
            c.setShiftingId(lr.getShiftingId());
        } else if (d.getShiftingId() != null) {
            c.setShiftingId(moves.shifting(companyId, d.getShiftingId()).getShiftingId());
        } else {
            throw new IllegalArgumentException("Choose the LR or the move this claim is for.");
        }
        c.setCreatedBy(user.getStaffId());
        c.setCreatedAt(LocalDateTime.now());
        fill(c, d);
        c.setStatus(DamageClaim.FILED);
        c.setUpdatedAt(LocalDateTime.now());
        c.setClaimNo(numbers.nextNumber(companyId, DOC_TYPE));
        repository.save(c);
        link(c);
        return toData(c);
    }

    /** Corrects a claim that is not decided yet. */
    @Transactional
    public DamageClaimData update(LoggedInUser user, String uuid, DamageClaimData d) {
        if (d == null) throw new IllegalArgumentException("Enter the claim.");
        DamageClaim c = load(user, uuid);
        if (!DamageClaim.FILED.equals(c.getStatus())) throw new IllegalArgumentException("Only an open claim can be changed.");
        fill(c, d);
        c.setUpdatedAt(LocalDateTime.now());
        repository.save(c);
        link(c);
        return toData(c);
    }

    @Transactional
    public DamageClaimData settle(LoggedInUser user, String uuid, DamageClaimData.Settlement body) {
        DamageClaim c = load(user, uuid);
        if (!DamageClaim.FILED.equals(c.getStatus())) throw new IllegalArgumentException("Only an open claim can be settled.");
        DamageClaimData.Settlement s = body == null ? new DamageClaimData.Settlement() : body;
        List<BigDecimal> approved = s.getApprovedAmounts() == null ? List.of() : s.getApprovedAmounts();
        BigDecimal approvedTotal = BigDecimal.ZERO;
        for (int i = 0; i < c.getItems().size(); i++) {
            DamageClaimItem item = c.getItems().get(i);
            BigDecimal a = i < approved.size() && approved.get(i) != null ? approved.get(i) : item.getClaimedAmount();
            if (a.signum() < 0) throw new IllegalArgumentException("Approved amount can't be negative.");
            if (a.compareTo(MAX_AMOUNT) >= 0) throw new IllegalArgumentException("The amount is too large.");
            item.setApprovedAmount(a.setScale(2, RoundingMode.HALF_UP));
            approvedTotal = approvedTotal.add(item.getApprovedAmount());
        }
        BigDecimal paid = s.getSettledAmount() != null ? s.getSettledAmount() : approvedTotal;
        if (paid.signum() < 0) throw new IllegalArgumentException("Settled amount can't be negative.");
        if (paid.compareTo(MAX_AMOUNT) >= 0) throw new IllegalArgumentException("The amount is too large.");
        String mode = StringUtils.hasText(s.getPaymentMode()) ? s.getPaymentMode().trim() : options.defaultCode(OptionLists.PAYMENT_MODE);
        if (paid.signum() > 0 && (mode == null || !options.isValid(OptionLists.PAYMENT_MODE, mode))) {
            throw new IllegalArgumentException("Choose how the money was paid.");
        }
        LocalDate on = s.getSettledOn() != null ? s.getSettledOn() : LocalDate.now();
        if (on.isAfter(LocalDate.now().plusDays(1))) throw new IllegalArgumentException("The settlement date can't be in the future.");
        c.setApprovedTotal(approvedTotal);
        c.setSettledAmount(paid.setScale(2, RoundingMode.HALF_UP));
        c.setSettlementMode(paid.signum() > 0 ? mode : null);
        c.setSettlementRef(trim(s.getReferenceNo(), 60, "Reference"));
        c.setSettledOn(on);
        c.setSettlementNote(trim(s.getNote(), 1000, "Note"));
        boolean voucher = s.getCreateVoucher() == null || s.getCreateVoucher();
        if (voucher && paid.signum() > 0 && options.isValid(OptionLists.VOUCHER_TYPE, VOUCHER_TYPE)) {
            VoucherData v = new VoucherData();
            v.setVoucherDate(on.isAfter(LocalDate.now()) ? LocalDate.now() : on);
            v.setVoucherType(VOUCHER_TYPE);
            v.setPaidTo(c.getClaimantName());
            v.setPaidToPhone(c.getClaimantPhone());
            v.setAmount(c.getSettledAmount());
            v.setPaymentMode(mode);
            v.setReferenceNo(c.getSettlementRef());
            v.setLrUuid(c.getLrId() == null ? null : lrs.findById(c.getLrId()).map(LorryReceipt::getUuid).orElse(null));
            v.setShiftingId(c.getShiftingId());
            v.setNarration("Claim " + c.getClaimNo() + " settlement");
            VoucherData saved = voucherService.getObject().create(user, v);
            vouchers.findByUuid(saved.getUuid()).ifPresent(x -> {
                c.setVoucherId(x.getVoucherId());
                links.link(c.getCompanyId(), DocType.DAMAGE_CLAIM, c.getClaimId(), DocType.VOUCHER, x.getVoucherId());
            });
        }
        c.setStatus(DamageClaim.SETTLED);
        c.setUpdatedAt(LocalDateTime.now());
        repository.save(c);
        return toData(c);
    }

    @Transactional
    public DamageClaimData reject(LoggedInUser user, String uuid, String reason) {
        DamageClaim c = load(user, uuid);
        if (!DamageClaim.FILED.equals(c.getStatus())) throw new IllegalArgumentException("Only an open claim can be rejected.");
        String r = trim(reason, 1000, "Reason");
        if (r == null) throw new IllegalArgumentException("Write why the claim is rejected.");
        c.setRejectReason(r);
        c.setSettledOn(LocalDate.now());
        c.setStatus(DamageClaim.REJECTED);
        c.setUpdatedAt(LocalDateTime.now());
        repository.save(c);
        return toData(c);
    }

    @Transactional
    public DamageClaimData cancel(LoggedInUser user, String uuid, String note) {
        DamageClaim c = load(user, uuid);
        if (!DamageClaim.FILED.equals(c.getStatus())) throw new IllegalArgumentException("Only an open claim can be cancelled.");
        c.setStatus(DamageClaim.CANCELLED);
        c.setCancelNote(trim(note, 500, "Note"));
        c.setUpdatedAt(LocalDateTime.now());
        repository.save(c);
        return toData(c);
    }

    // ── PDF ─────────────────────────────────────────────────────────

    /** Variables for templates/documents/damage-claim.html (claim form) and claim-settlement.html (letter). */
    @Transactional(readOnly = true)
    public Map<String, Object> templateVariables(DamageClaim c) {
        DamageClaimData d = toData(c);
        Map<String, Object> m = new HashMap<>();
        m.put("claimNo", c.getClaimNo());
        m.put("date", fmt(c.getClaimDate()));
        m.put("lrNo", d.getLrNo());
        m.put("insuranceNo", d.getInsuranceNo());
        m.put("claimant", c.getClaimantName());
        m.put("claimantPhone", c.getClaimantPhone());
        m.put("claimantAddress", c.getClaimantAddress());
        m.put("incidentDate", fmt(c.getIncidentDate()));
        m.put("incidentPlace", c.getIncidentPlace());
        m.put("description", c.getDescription());
        m.put("claimedTotal", nz(c.getClaimedTotal()));
        m.put("approvedTotal", c.getApprovedTotal());
        m.put("settledAmount", c.getSettledAmount());
        m.put("mode", d.getSettlementModeLabel());
        m.put("reference", c.getSettlementRef());
        m.put("settledOn", fmt(c.getSettledOn()));
        m.put("note", c.getSettlementNote());
        m.put("voucherNo", d.getVoucherNo());
        m.put("rejectReason", c.getRejectReason());
        m.put("settled", DamageClaim.SETTLED.equals(c.getStatus()));
        m.put("rejected", DamageClaim.REJECTED.equals(c.getStatus()));
        m.put("decided", DamageClaim.SETTLED.equals(c.getStatus()) || DamageClaim.REJECTED.equals(c.getStatus()));
        List<Map<String, Object>> items = new ArrayList<>();
        int n = 0;
        for (DamageClaimData.Item i : d.getItems()) {
            Map<String, Object> x = new HashMap<>();
            x.put("serial", ++n);
            x.put("description", i.getDescription());
            x.put("damage", i.getDamageTypeLabel());
            x.put("quantity", i.getQuantity());
            x.put("claimed", nz(i.getClaimedAmount()));
            x.put("approved", i.getApprovedAmount());
            x.put("note", i.getNote());
            items.add(x);
        }
        m.put("items", items);
        if (c.getShiftingId() != null) {
            try {
                Shifting s = moves.shifting(c.getCompanyId(), c.getShiftingId());
                m.put("route", (s.getShiftFromCity() == null ? "" : s.getShiftFromCity()) + " → " + (s.getShiftToCity() == null ? "" : s.getShiftToCity()));
            } catch (NoSuchElementException e) {
                m.put("route", null);
            }
        } else {
            m.put("route", null);
        }
        if (c.getLrId() != null) {
            lrs.findById(c.getLrId()).ifPresent(lr -> m.put("route", (lr.getFromCity() == null ? "" : lr.getFromCity()) + " → "
                    + (lr.getToCity() == null ? "" : lr.getToCity())));
        }
        Map<String, Object> vars = new HashMap<>();
        vars.put("claim", m);
        return vars;
    }

    // ── Links ───────────────────────────────────────────────────────

    @Override
    public Set<String> types() {
        return Set.of(DocType.DAMAGE_CLAIM);
    }

    @Override
    public Map<Long, DocRef> find(String type, Integer companyId, Collection<Long> ids) {
        Map<Long, DocRef> out = new HashMap<>();
        for (DamageClaim c : repository.findByCompanyIdAndClaimIdIn(companyId, ids)) {
            out.put(c.getClaimId(), new DocRef(DocType.DAMAGE_CLAIM, null, c.getClaimId(), c.getUuid(), c.getClaimNo(), c.getClaimDate(),
                    c.getStatus(), null, DamageClaim.SETTLED.equals(c.getStatus()) ? c.getSettledAmount() : c.getClaimedTotal()));
        }
        return out;
    }

    @Override
    public Optional<Long> idOf(String type, Integer companyId, String uuid) {
        return repository.findByUuid(uuid).filter(c -> Objects.equals(c.getCompanyId(), companyId)).map(DamageClaim::getClaimId);
    }

    // ── Helpers ─────────────────────────────────────────────────────

    private void fill(DamageClaim c, DamageClaimData d) {
        c.setClaimDate(d.getClaimDate() != null ? d.getClaimDate() : (c.getClaimDate() != null ? c.getClaimDate() : LocalDate.now()));
        c.setClaimantName(trim(d.getClaimantName(), 150, "Claimant name"));
        if (c.getClaimantName() == null) throw new IllegalArgumentException("Enter who is claiming.");
        c.setClaimantPhone(trim(d.getClaimantPhone(), 20, "Phone"));
        c.setClaimantAddress(trim(d.getClaimantAddress(), 500, "Address"));
        c.setIncidentDate(d.getIncidentDate());
        c.setIncidentPlace(trim(d.getIncidentPlace(), 150, "Place"));
        c.setDescription(trim(d.getDescription(), 1000, "Description"));
        if (StringUtils.hasText(d.getInsuranceUuid())) {
            TransitInsurance t = insurances.findByUuid(d.getInsuranceUuid()).filter(x -> Objects.equals(x.getCompanyId(), c.getCompanyId()))
                    .orElseThrow(() -> new NoSuchElementException("Certificate not found"));
            c.setInsuranceId(t.getInsuranceId());
        } else {
            c.setInsuranceId(null);
        }
        List<DamageClaimItem> items = items(d.getItems());
        if (items.isEmpty()) throw new IllegalArgumentException("List at least one damaged or missing item.");
        c.getItems().clear();
        c.getItems().addAll(items);
        c.setClaimedTotal(items.stream().map(DamageClaimItem::getClaimedAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    private List<DamageClaimItem> items(List<DamageClaimData.Item> in) {
        List<DamageClaimItem> out = new ArrayList<>();
        if (in == null) return out;
        if (in.size() > MAX_ITEMS) throw new IllegalArgumentException("A claim can list at most " + MAX_ITEMS + " items.");
        int order = 0;
        for (DamageClaimData.Item i : in) {
            if (i == null) continue;
            String desc = trim(i.getDescription(), 255, "Item");
            if (desc == null) continue;
            String type = StringUtils.hasText(i.getDamageType()) ? i.getDamageType().trim() : options.defaultCode(OptionLists.DAMAGE_TYPE);
            if (type == null || !options.isValid(OptionLists.DAMAGE_TYPE, type)) throw new IllegalArgumentException("Choose the damage for " + desc + ".");
            String note = trim(i.getNote(), 300, "Note");
            if (options.meta(OptionLists.DAMAGE_TYPE, type).path("needsRemark").asBoolean(false) && note == null) {
                throw new IllegalArgumentException("Describe the damage to " + desc + ".");
            }
            int qty = i.getQuantity() == null ? 1 : i.getQuantity();
            if (qty < 1 || qty > 10000) throw new IllegalArgumentException("Check the quantity of " + desc + ".");
            BigDecimal amount = i.getClaimedAmount() == null ? BigDecimal.ZERO : i.getClaimedAmount();
            if (amount.signum() < 0) throw new IllegalArgumentException("The amount for " + desc + " can't be negative.");
            if (amount.compareTo(MAX_AMOUNT) >= 0) throw new IllegalArgumentException("The amount is too large.");
            DamageClaimItem e = new DamageClaimItem();
            e.setSortOrder(++order);
            e.setDescription(desc);
            e.setDamageType(type);
            e.setQuantity(qty);
            e.setClaimedAmount(amount.setScale(2, RoundingMode.HALF_UP));
            e.setNote(note);
            out.add(e);
        }
        return out;
    }

    private void link(DamageClaim c) {
        if (c.getLrId() != null) links.link(c.getCompanyId(), DocType.LR, c.getLrId(), DocType.DAMAGE_CLAIM, c.getClaimId());
        if (c.getInsuranceId() != null) {
            links.link(c.getCompanyId(), DocType.TRANSIT_INSURANCE, c.getInsuranceId(), DocType.DAMAGE_CLAIM, c.getClaimId());
        }
        if (c.getLrId() == null && c.getShiftingId() != null) {
            try {
                Shifting s = moves.shifting(c.getCompanyId(), c.getShiftingId());
                if (s.getAcceptedQuotationId() != null) {
                    links.link(c.getCompanyId(), DocType.QUOTATION, s.getAcceptedQuotationId(), DocType.DAMAGE_CLAIM, c.getClaimId());
                }
            } catch (NoSuchElementException ignored) {
                // move deleted: no link
            }
        }
    }

    private LorryReceipt lr(Integer companyId, String uuid) {
        return lrs.findByUuidAndIsDeleteFalse(uuid).filter(l -> Objects.equals(l.getCompanyId(), companyId))
                .orElseThrow(() -> new NoSuchElementException("LR not found"));
    }

    private DamageClaim load(LoggedInUser user, String uuid) {
        return repository.findByUuid(uuid)
                .filter(c -> Objects.equals(c.getCompanyId(), user.getCompanyId()))
                .orElseThrow(() -> new NoSuchElementException("Claim not found"));
    }

    private static String join(String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (!StringUtils.hasText(p)) continue;
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(p.trim());
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    private static String fmt(LocalDate d) {
        return d == null ? null : d.format(DATE);
    }

    private static BigDecimal nz(BigDecimal b) {
        return b == null ? BigDecimal.ZERO : b;
    }

    static String trim(String s, int max, String what) {
        if (!StringUtils.hasText(s)) return null;
        String t = s.trim();
        if (t.length() > max) throw new IllegalArgumentException(what + " is too long (max " + max + " characters).");
        return t;
    }

    private static void totals(DamageClaimData d) {
        d.setClaimedTotal(d.getItems().stream().map(i -> nz(i.getClaimedAmount())).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    DamageClaimData toData(DamageClaim c) {
        DamageClaimData d = new DamageClaimData();
        d.setUuid(c.getUuid());
        d.setClaimNo(c.getClaimNo());
        d.setClaimDate(c.getClaimDate());
        if (c.getLrId() != null) {
            lrs.findById(c.getLrId()).ifPresent(l -> {
                d.setLrUuid(l.getUuid());
                d.setLrNo(l.getLrNo());
            });
        }
        d.setShiftingId(c.getShiftingId());
        if (c.getInsuranceId() != null) {
            insurances.findById(c.getInsuranceId()).ifPresent(t -> {
                d.setInsuranceUuid(t.getUuid());
                d.setInsuranceNo(t.getCertificateNo());
            });
        }
        d.setClaimantName(c.getClaimantName());
        d.setClaimantPhone(c.getClaimantPhone());
        d.setClaimantAddress(c.getClaimantAddress());
        d.setIncidentDate(c.getIncidentDate());
        d.setIncidentPlace(c.getIncidentPlace());
        d.setDescription(c.getDescription());
        for (DamageClaimItem i : c.getItems()) {
            DamageClaimData.Item x = new DamageClaimData.Item();
            x.setDescription(i.getDescription());
            x.setDamageType(i.getDamageType());
            x.setDamageTypeLabel(options.labelOf(OptionLists.DAMAGE_TYPE, i.getDamageType()));
            x.setQuantity(i.getQuantity());
            x.setClaimedAmount(i.getClaimedAmount());
            x.setApprovedAmount(i.getApprovedAmount());
            x.setNote(i.getNote());
            d.getItems().add(x);
        }
        d.setClaimedTotal(c.getClaimedTotal());
        d.setApprovedTotal(c.getApprovedTotal());
        d.setSettledAmount(c.getSettledAmount());
        d.setSettlementMode(c.getSettlementMode());
        d.setSettlementModeLabel(options.labelOf(OptionLists.PAYMENT_MODE, c.getSettlementMode()));
        d.setSettlementRef(c.getSettlementRef());
        d.setSettledOn(c.getSettledOn());
        d.setSettlementNote(c.getSettlementNote());
        if (c.getVoucherId() != null) {
            vouchers.findById(c.getVoucherId()).ifPresent(v -> {
                d.setVoucherUuid(v.getUuid());
                d.setVoucherNo(v.getVoucherNo());
            });
        }
        d.setRejectReason(c.getRejectReason());
        d.setStatus(c.getStatus());
        d.setStatusLabel(options.labelOf(OptionLists.CLAIM_STATUS, c.getStatus()));
        d.setCancelNote(c.getCancelNote());
        d.setCreatedAt(c.getCreatedAt());
        return d;
    }
}
