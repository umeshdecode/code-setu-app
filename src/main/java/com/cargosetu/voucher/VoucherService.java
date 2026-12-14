package com.cargosetu.voucher;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.links.DocRef;
import com.cargosetu.links.DocRefResolver;
import com.cargosetu.links.DocType;
import com.cargosetu.links.DocumentLinkService;
import com.cargosetu.lr.entity.Challan;
import com.cargosetu.lr.entity.LorryReceipt;
import com.cargosetu.lr.repository.ChallanRepository;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.repo.TripRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.criteria.Predicate;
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
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Payment vouchers (Phase G4): driver advance, diesel, toll, hamali, broker payments and other
 * money paid out, optionally against an LR, challan, trip or shifting. Numbered from the VOUCHER
 * series on save; a voucher is never edited, only cancelled with a note.
 */
@Service
public class VoucherService implements DocRefResolver {

    static final String DOC_TYPE = "VOUCHER";
    static final BigDecimal MAX_AMOUNT = new BigDecimal("100000000");
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private final VoucherRepository repository;
    private final LorryReceiptRepository lrRepository;
    private final ChallanRepository challanRepository;
    private final TripRepository tripRepository;
    private final OptionListService options;
    private final DocumentNumberService numberService;
    private final DocumentLinkService links;

    public VoucherService(VoucherRepository repository, LorryReceiptRepository lrRepository, ChallanRepository challanRepository,
                          TripRepository tripRepository, OptionListService options, DocumentNumberService numberService,
                          DocumentLinkService links) {
        this.repository = repository;
        this.lrRepository = lrRepository;
        this.challanRepository = challanRepository;
        this.tripRepository = tripRepository;
        this.options = options;
        this.numberService = numberService;
        this.links = links;
    }

    /** Vouchers, newest first. Cancelled ones show only when asked for with status=CANCELLED. */
    @Transactional(readOnly = true)
    public Page<VoucherData> list(LoggedInUser user, String type, String status, String lrUuid, String challanUuid, Long tripId,
                                  Long shiftingId, String q, LocalDate from, LocalDate to, int page, int size) {
        Integer companyId = user.getCompanyId();
        Long lrId = StringUtils.hasText(lrUuid) ? lr(companyId, lrUuid).getLrId() : null;
        Long challanId = StringUtils.hasText(challanUuid) ? challan(companyId, challanUuid).getChallanId() : null;
        Specification<Voucher> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("companyId"), companyId));
            p.add(StringUtils.hasText(status) ? cb.equal(root.get("status"), status) : cb.notEqual(root.get("status"), Voucher.CANCELLED));
            if (StringUtils.hasText(type)) p.add(root.get("voucherType").in(Arrays.asList(type.split(","))));
            if (lrId != null) p.add(cb.equal(root.get("lrId"), lrId));
            if (challanId != null) p.add(cb.equal(root.get("challanId"), challanId));
            if (tripId != null) p.add(cb.equal(root.get("tripId"), tripId));
            if (shiftingId != null) p.add(cb.equal(root.get("shiftingId"), shiftingId));
            if (from != null) p.add(cb.greaterThanOrEqualTo(root.get("voucherDate"), from));
            if (to != null) p.add(cb.lessThanOrEqualTo(root.get("voucherDate"), to));
            if (StringUtils.hasText(q)) {
                String like = "%" + q.trim().toLowerCase() + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("voucherNo")), like), cb.like(cb.lower(root.get("paidTo")), like),
                        cb.like(cb.lower(root.get("vehicleNo")), like), cb.like(cb.lower(root.get("narration")), like)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        return repository.findAll(spec, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.DESC, "voucherDate", "voucherId"))).map(this::toData);
    }

    @Transactional(readOnly = true)
    public VoucherData get(LoggedInUser user, String uuid) {
        return toData(load(user, uuid));
    }

    @Transactional(readOnly = true)
    public Voucher entity(LoggedInUser user, String uuid) {
        return load(user, uuid);
    }

    /** Saves and numbers a voucher. */
    @Transactional
    public VoucherData create(LoggedInUser user, VoucherData d) {
        if (d == null) throw new IllegalArgumentException("Enter the voucher details.");
        Integer companyId = user.getCompanyId();
        Voucher v = new Voucher();
        v.setUuid(UUID.randomUUID().toString());
        v.setCompanyId(companyId);
        LocalDate today = LocalDate.now(INDIA);
        v.setVoucherDate(d.getVoucherDate() != null ? d.getVoucherDate() : today);
        if (v.getVoucherDate().isAfter(today)) throw new IllegalArgumentException("The voucher date can't be in the future.");
        String type = StringUtils.hasText(d.getVoucherType()) ? d.getVoucherType().trim() : options.defaultCode(OptionLists.VOUCHER_TYPE);
        if (type == null || !options.isValid(OptionLists.VOUCHER_TYPE, type)) throw new IllegalArgumentException("Choose what the payment is for.");
        v.setVoucherType(type);
        v.setPaidTo(text(d.getPaidTo(), 150));
        if (v.getPaidTo() == null) throw new IllegalArgumentException("Enter who was paid.");
        v.setPaidToPhone(text(d.getPaidToPhone(), 20));
        if (d.getAmount() == null || d.getAmount().signum() <= 0) throw new IllegalArgumentException("Enter the amount paid.");
        if (d.getAmount().compareTo(MAX_AMOUNT) >= 0) throw new IllegalArgumentException("The amount is too large.");
        v.setAmount(d.getAmount().setScale(2, RoundingMode.HALF_UP));
        String mode = StringUtils.hasText(d.getPaymentMode()) ? d.getPaymentMode().trim() : options.defaultCode(OptionLists.PAYMENT_MODE);
        if (mode == null || !options.isValid(OptionLists.PAYMENT_MODE, mode)) throw new IllegalArgumentException("Choose how the money was paid.");
        v.setPaymentMode(mode);
        JsonNode modeMeta = options.meta(OptionLists.PAYMENT_MODE, mode);
        v.setReferenceNo(text(d.getReferenceNo(), 60));
        if (modeMeta.path("needsReference").asBoolean(false) && v.getReferenceNo() == null) {
            throw new IllegalArgumentException("Enter the " + modeMeta.path("referenceLabel").asText("reference number") + ".");
        }
        v.setNarration(text(d.getNarration(), 500));
        if (options.meta(OptionLists.VOUCHER_TYPE, type).path("needsNarration").asBoolean(false) && v.getNarration() == null) {
            throw new IllegalArgumentException("Write what the payment was for.");
        }
        LorryReceipt lr = StringUtils.hasText(d.getLrUuid()) ? lr(companyId, d.getLrUuid()) : null;
        Challan ch = StringUtils.hasText(d.getChallanUuid()) ? challan(companyId, d.getChallanUuid()) : null;
        v.setLrId(lr == null ? null : lr.getLrId());
        v.setChallanId(ch == null ? null : ch.getChallanId());
        if (d.getTripId() != null) {
            tripRepository.findById(d.getTripId()).filter(t -> Objects.equals(t.getCompanyId(), companyId))
                    .orElseThrow(() -> new IllegalArgumentException("Trip not found"));
            v.setTripId(d.getTripId());
        }
        v.setShiftingId(d.getShiftingId());
        String vehicle = text(d.getVehicleNo(), 20);
        if (vehicle == null && lr != null) vehicle = lr.getVehicleNo();
        v.setVehicleNo(vehicle == null ? null : vehicle.replace(" ", "").toUpperCase(Locale.ROOT));
        v.setStatus(Voucher.ACTIVE);
        v.setCreatedBy(user.getStaffId());
        v.setCreatedAt(LocalDateTime.now());
        v.setUpdatedAt(LocalDateTime.now());
        v.setVoucherNo(numberService.nextNumber(companyId, DOC_TYPE));
        repository.save(v);
        if (lr != null) links.link(companyId, DocType.LR, lr.getLrId(), DocType.VOUCHER, v.getVoucherId());
        if (ch != null) links.link(companyId, DocType.CHALLAN, ch.getChallanId(), DocType.VOUCHER, v.getVoucherId());
        return toData(v);
    }

    /** Cancels a voucher entered by mistake. The number is kept. */
    @Transactional
    public VoucherData cancel(LoggedInUser user, String uuid, String note) {
        Voucher v = load(user, uuid);
        if (Voucher.CANCELLED.equals(v.getStatus())) throw new IllegalArgumentException("This voucher is already cancelled.");
        String why = text(note, 500);
        if (why == null) throw new IllegalArgumentException("Add a note on why the voucher is cancelled.");
        v.setStatus(Voucher.CANCELLED);
        v.setCancelNote(why);
        v.setCancelledAt(LocalDateTime.now());
        v.setUpdatedAt(LocalDateTime.now());
        return toData(repository.save(v));
    }

    /** Variables for templates/documents/voucher.html. Every key is present (null when empty). */
    @Transactional(readOnly = true)
    public Map<String, Object> templateVariables(Voucher v) {
        VoucherData d = toData(v);
        Map<String, Object> m = new HashMap<>();
        m.put("voucherNo", d.getVoucherNo());
        m.put("voucherDate", v.getVoucherDate() == null ? null : v.getVoucherDate().format(DateTimeFormatter.ofPattern("dd MMM yyyy")));
        m.put("typeLabel", d.getVoucherTypeLabel());
        m.put("paidTo", d.getPaidTo());
        m.put("paidToPhone", d.getPaidToPhone());
        m.put("amount", d.getAmount());
        m.put("modeLabel", d.getPaymentModeLabel());
        m.put("referenceNo", d.getReferenceNo());
        m.put("lrNo", d.getLrNo());
        m.put("challanNo", d.getChallanNo());
        m.put("tripId", d.getTripId());
        m.put("vehicleNo", d.getVehicleNo());
        m.put("narration", d.getNarration());
        m.put("cancelled", Voucher.CANCELLED.equals(v.getStatus()));
        m.put("cancelNote", v.getCancelNote());
        return Map.of("voucher", m);
    }

    // ── Links ───────────────────────────────────────────────────────

    @Override
    public Set<String> types() {
        return Set.of(DocType.VOUCHER);
    }

    @Override
    public Map<Long, DocRef> find(String type, Integer companyId, Collection<Long> ids) {
        Map<Long, DocRef> out = new HashMap<>();
        for (Voucher v : repository.findByCompanyIdAndVoucherIdIn(companyId, ids)) {
            out.put(v.getVoucherId(), new DocRef(DocType.VOUCHER, null, v.getVoucherId(), v.getUuid(), v.getVoucherNo(),
                    v.getVoucherDate(), v.getStatus(), options.labelOf(OptionLists.VOUCHER_TYPE, v.getVoucherType()), v.getAmount()));
        }
        return out;
    }

    @Override
    public Optional<Long> idOf(String type, Integer companyId, String uuid) {
        return repository.findByUuid(uuid).filter(v -> Objects.equals(v.getCompanyId(), companyId)).map(Voucher::getVoucherId);
    }

    // ── Helpers ─────────────────────────────────────────────────────

    private Voucher load(LoggedInUser user, String uuid) {
        return repository.findByUuid(uuid).filter(v -> Objects.equals(v.getCompanyId(), user.getCompanyId()))
                .orElseThrow(() -> new NoSuchElementException("Voucher not found"));
    }

    private LorryReceipt lr(Integer companyId, String uuid) {
        return lrRepository.findByUuidAndIsDeleteFalse(uuid).filter(l -> Objects.equals(l.getCompanyId(), companyId))
                .orElseThrow(() -> new IllegalArgumentException("LR not found"));
    }

    private Challan challan(Integer companyId, String uuid) {
        return challanRepository.findByUuidAndIsDeleteFalse(uuid).filter(c -> Objects.equals(c.getCompanyId(), companyId))
                .orElseThrow(() -> new IllegalArgumentException("Challan not found"));
    }

    VoucherData toData(Voucher v) {
        VoucherData d = new VoucherData();
        d.setUuid(v.getUuid());
        d.setVoucherNo(v.getVoucherNo());
        d.setVoucherDate(v.getVoucherDate());
        d.setVoucherType(v.getVoucherType());
        d.setVoucherTypeLabel(options.labelOf(OptionLists.VOUCHER_TYPE, v.getVoucherType()));
        d.setPaidTo(v.getPaidTo());
        d.setPaidToPhone(v.getPaidToPhone());
        d.setAmount(v.getAmount());
        d.setPaymentMode(v.getPaymentMode());
        d.setPaymentModeLabel(options.labelOf(OptionLists.PAYMENT_MODE, v.getPaymentMode()));
        d.setReferenceNo(v.getReferenceNo());
        if (v.getLrId() != null) lrRepository.findById(v.getLrId()).ifPresent(l -> {
            d.setLrUuid(l.getUuid());
            d.setLrNo(l.getLrNo());
        });
        if (v.getChallanId() != null) challanRepository.findById(v.getChallanId()).ifPresent(c -> {
            d.setChallanUuid(c.getUuid());
            d.setChallanNo(c.getChallanNo());
        });
        d.setTripId(v.getTripId());
        d.setShiftingId(v.getShiftingId());
        d.setVehicleNo(v.getVehicleNo());
        d.setNarration(v.getNarration());
        d.setStatus(v.getStatus());
        d.setCancelNote(v.getCancelNote());
        d.setCreatedAt(v.getCreatedAt());
        return d;
    }

    private static String text(String s, int max) {
        if (!StringUtils.hasText(s)) return null;
        String t = s.trim();
        if (t.length() > max) throw new IllegalArgumentException("Text is too long (max " + max + " characters).");
        return t;
    }
}
