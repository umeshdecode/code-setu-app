package com.cargosetu.lr.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.links.DocRef;
import com.cargosetu.links.DocRefResolver;
import com.cargosetu.links.DocType;
import com.cargosetu.links.DocumentLinkService;
import com.cargosetu.lr.dto.DeliveryReceiptData;
import com.cargosetu.lr.dto.PodData;
import com.cargosetu.lr.entity.DeliveryReceipt;
import com.cargosetu.lr.entity.DeliveryReceiptItem;
import com.cargosetu.lr.entity.LorryReceipt;
import com.cargosetu.lr.entity.LrPackage;
import com.cargosetu.lr.entity.LrParty;
import com.cargosetu.lr.repository.DeliveryReceiptRepository;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Delivery receipts (Phase G4): the consignee signs for an LR's goods and notes any shortage or
 * damage per item. Creating one records the LR's proof of delivery (photo, signature, delivered).
 */
@Service
@Slf4j
public class DeliveryReceiptService implements DocRefResolver {

    static final String DOC_TYPE = "DELIVERY_RECEIPT";
    static final int MAX_ITEMS = 100;
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a");

    private final DeliveryReceiptRepository repository;
    private final LorryReceiptRepository lrRepository;
    private final LrService lrService;
    private final OptionListService options;
    private final DocumentNumberService numberService;
    private final DocumentLinkService links;

    public DeliveryReceiptService(DeliveryReceiptRepository repository, LorryReceiptRepository lrRepository, LrService lrService,
                                  OptionListService options, DocumentNumberService numberService, DocumentLinkService links) {
        this.repository = repository;
        this.lrRepository = lrRepository;
        this.lrService = lrService;
        this.options = options;
        this.numberService = numberService;
        this.links = links;
    }

    /** Receipts of one LR, newest first. */
    @Transactional(readOnly = true)
    public List<DeliveryReceiptData> forLr(LoggedInUser user, String lrUuid) {
        LorryReceipt lr = lrService.entity(user, lrUuid);
        return repository.findByCompanyIdAndLrIdOrderByCreatedAtDesc(lr.getCompanyId(), lr.getLrId()).stream()
                .map(r -> toData(r, lr)).toList();
    }

    @Transactional(readOnly = true)
    public DeliveryReceiptData get(LoggedInUser user, String uuid) {
        DeliveryReceipt r = load(user, uuid);
        LorryReceipt lr = lrRepository.findById(r.getLrId()).orElse(null);
        DeliveryReceiptData d = toData(r, lr);
        if (lr != null) d.setCustomerLanguage(lrService.customerLanguage(lr.getCustomerId()));
        return d;
    }

    /**
     * Records delivery of the LR (as POD) and saves the numbered receipt with its item remarks.
     * An LR has at most one receipt that is not cancelled.
     */
    @Transactional
    public DeliveryReceiptData create(LoggedInUser user, String lrUuid, DeliveryReceiptData d, MultipartFile photo,
                                      MultipartFile signature) {
        if (d == null) throw new IllegalArgumentException("Enter who received the goods.");
        LorryReceipt lr = lrService.entity(user, lrUuid);
        boolean exists = repository.findByCompanyIdAndLrIdOrderByCreatedAtDesc(lr.getCompanyId(), lr.getLrId()).stream()
                .anyMatch(r -> !DeliveryReceipt.CANCELLED.equals(r.getStatus()));
        if (exists) throw new IllegalArgumentException("This LR already has a delivery receipt.");
        List<DeliveryReceiptItem> items = items(d.getItems());
        String condition = d.getCondition();
        if (!StringUtils.hasText(condition) && !items.isEmpty()) condition = damagedCondition(items);

        PodData pod = new PodData();
        pod.setReceivedBy(d.getReceivedBy());
        pod.setReceiverPhone(d.getReceiverPhone());
        pod.setCondition(condition);
        pod.setRemarks(StringUtils.hasText(d.getRemarks()) ? d.getRemarks() : itemSummary(items));
        pod.setDeliveredAt(d.getDeliveredAt());
        lrService.recordPod(user, lrUuid, pod, photo, signature);
        LorryReceipt delivered = lrRepository.findById(lr.getLrId()).orElse(lr);

        DeliveryReceipt r = new DeliveryReceipt();
        r.setUuid(UUID.randomUUID().toString());
        r.setCompanyId(lr.getCompanyId());
        r.setLrId(lr.getLrId());
        r.setDeliveredAt(delivered.getDeliveredAt());
        r.setReceivedBy(delivered.getPodReceivedBy());
        r.setReceiverPhone(delivered.getPodReceiverPhone());
        r.setPodCondition(delivered.getPodCondition());
        r.setRemarks(trim(d.getRemarks(), 1000));
        r.setStatus(DeliveryReceipt.ACTIVE);
        r.getItems().addAll(items);
        r.setCreatedBy(user.getStaffId());
        r.setCreatedAt(LocalDateTime.now());
        r.setUpdatedAt(LocalDateTime.now());
        r.setReceiptNo(numberService.nextNumber(lr.getCompanyId(), DOC_TYPE));
        repository.save(r);
        links.link(lr.getCompanyId(), DocType.LR, lr.getLrId(), DocType.DELIVERY_RECEIPT, r.getReceiptId());
        return toData(r, delivered);
    }

    /** A POD_CONDITION that needs remarks (damage or shortage), for receipts with item remarks. */
    /**
     * The POD condition for a delivery with damage lines: the most serious POD_CONDITION (latest in the
     * list) whose code matches an item's damage type, else the first condition that needs remarks.
     */
    private String damagedCondition(List<DeliveryReceiptItem> items) {
        List<String> needing = options.list(OptionLists.POD_CONDITION).stream()
                .map(o -> o.getCode())
                .filter(c -> options.meta(OptionLists.POD_CONDITION, c).path("needsRemarks").asBoolean(false))
                .toList();
        java.util.Set<String> damage = new java.util.HashSet<>();
        for (DeliveryReceiptItem i : items) if (i.getDamageType() != null) damage.add(i.getDamageType());
        for (int k = needing.size() - 1; k >= 0; k--) if (damage.contains(needing.get(k))) return needing.get(k);
        return needing.isEmpty() ? null : needing.get(0);
    }

    private List<DeliveryReceiptItem> items(List<DeliveryReceiptData.Item> in) {
        List<DeliveryReceiptItem> out = new ArrayList<>();
        if (in == null) return out;
        if (in.size() > MAX_ITEMS) throw new IllegalArgumentException("A delivery receipt can list at most " + MAX_ITEMS + " items.");
        int order = 0;
        for (DeliveryReceiptData.Item i : in) {
            if (i == null) continue;
            String desc = trim(i.getDescription(), 255);
            String type = StringUtils.hasText(i.getDamageType()) ? i.getDamageType().trim() : options.defaultCode(OptionLists.DAMAGE_TYPE);
            if (desc == null && !StringUtils.hasText(i.getRemark())) continue;
            if (desc == null) throw new IllegalArgumentException("Name the item for each shortage or damage.");
            if (type == null || !options.isValid(OptionLists.DAMAGE_TYPE, type)) throw new IllegalArgumentException("Choose what happened to " + desc + ".");
            String remark = trim(i.getRemark(), 500);
            if (options.meta(OptionLists.DAMAGE_TYPE, type).path("needsRemark").asBoolean(false) && remark == null) {
                throw new IllegalArgumentException("Describe what happened to " + desc + ".");
            }
            if (i.getQuantity() != null && (i.getQuantity() < 0 || i.getQuantity() > 100000)) {
                throw new IllegalArgumentException("Check the quantity for " + desc + ".");
            }
            DeliveryReceiptItem e = new DeliveryReceiptItem();
            e.setSortOrder(++order);
            e.setDescription(desc);
            e.setDamageType(type);
            e.setQuantity(i.getQuantity());
            e.setRemark(remark);
            out.add(e);
        }
        return out;
    }

    private String itemSummary(List<DeliveryReceiptItem> items) {
        if (items.isEmpty()) return null;
        StringJoiner j = new StringJoiner("; ");
        for (DeliveryReceiptItem i : items) {
            j.add((i.getQuantity() != null ? i.getQuantity() + " x " : "") + i.getDescription() + ": "
                    + options.labelOf(OptionLists.DAMAGE_TYPE, i.getDamageType()));
        }
        String s = j.toString();
        return s.length() > 500 ? s.substring(0, 497) + "..." : s;
    }

    // ── PDF ─────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public DeliveryReceipt entity(LoggedInUser user, String uuid) {
        return load(user, uuid);
    }

    /** Variables for templates/documents/delivery-receipt.html. Every key is present (null when empty). */
    @Transactional(readOnly = true)
    public Map<String, Object> templateVariables(LoggedInUser user, DeliveryReceipt r) {
        LorryReceipt lr = lrRepository.findById(r.getLrId()).orElseThrow(() -> new NoSuchElementException("LR not found"));
        Map<String, Object> m = new HashMap<>();
        m.put("receiptNo", r.getReceiptNo());
        m.put("deliveredAt", r.getDeliveredAt() == null ? null : r.getDeliveredAt().format(WHEN));
        m.put("receivedBy", r.getReceivedBy());
        m.put("receiverPhone", r.getReceiverPhone());
        m.put("conditionLabel", r.getPodCondition() == null ? null : options.labelOf(OptionLists.POD_CONDITION, r.getPodCondition()));
        m.put("clean", r.getItems().isEmpty());
        m.put("remarks", r.getRemarks());
        m.put("lrNo", lr.getLrNo());
        m.put("lrDate", lr.getLrDate() == null ? null : lr.getLrDate().format(DateTimeFormatter.ofPattern("dd MMM yyyy")));
        m.put("fromCity", lr.getFromCity());
        m.put("toCity", lr.getToCity());
        m.put("vehicleNo", lr.getVehicleNo());
        m.put("totalPackages", lr.getTotalPackages());
        m.put("consignor", party(lr.getConsignor()));
        m.put("consignee", party(lr.getConsignee()));
        List<Map<String, Object>> pkgs = new ArrayList<>();
        for (LrPackage p : lr.getPackages()) {
            Map<String, Object> x = new HashMap<>();
            x.put("count", p.getPackageCount());
            x.put("type", p.getPackingType() == null ? null : options.labelOf(OptionLists.PACKING_TYPE, p.getPackingType()));
            x.put("description", p.getDescription());
            pkgs.add(x);
        }
        m.put("packages", pkgs);
        List<Map<String, Object>> items = new ArrayList<>();
        int n = 0;
        for (DeliveryReceiptItem i : r.getItems()) {
            Map<String, Object> x = new HashMap<>();
            x.put("serial", ++n);
            x.put("description", i.getDescription());
            x.put("damage", options.labelOf(OptionLists.DAMAGE_TYPE, i.getDamageType()));
            x.put("color", options.meta(OptionLists.DAMAGE_TYPE, i.getDamageType()).path("color").asText("#b91c1c"));
            x.put("quantity", i.getQuantity());
            x.put("remark", i.getRemark());
            items.add(x);
        }
        m.put("items", items);
        String sig = null;
        if (StringUtils.hasText(lr.getPodSignatureKey())) {
            try {
                sig = Base64.getEncoder().encodeToString(lrService.podImage(user, lr.getUuid(), "signature"));
            } catch (Exception e) {
                log.warn("Delivery receipt {}: signature not loaded: {}", r.getUuid(), e.getMessage());
            }
        }
        m.put("signatureBase64", sig);
        Map<String, Object> vars = new HashMap<>();
        vars.put("receipt", m);
        return vars;
    }

    private Map<String, Object> party(LrParty p) {
        Map<String, Object> m = new HashMap<>();
        m.put("name", p == null ? null : p.getName());
        m.put("city", p == null ? null : p.getCity());
        m.put("phone", p == null ? null : p.getPhone());
        return m;
    }

    // ── Links ───────────────────────────────────────────────────────

    @Override
    public Set<String> types() {
        return Set.of(DocType.DELIVERY_RECEIPT);
    }

    @Override
    public Map<Long, DocRef> find(String type, Integer companyId, Collection<Long> ids) {
        Map<Long, DocRef> out = new HashMap<>();
        for (DeliveryReceipt r : repository.findByCompanyIdAndReceiptIdIn(companyId, ids)) {
            out.put(r.getReceiptId(), new DocRef(DocType.DELIVERY_RECEIPT, null, r.getReceiptId(), r.getUuid(), r.getReceiptNo(),
                    r.getDeliveredAt() == null ? null : r.getDeliveredAt().toLocalDate(), r.getStatus(), null, null));
        }
        return out;
    }

    @Override
    public Optional<Long> idOf(String type, Integer companyId, String uuid) {
        return repository.findByUuid(uuid).filter(r -> Objects.equals(r.getCompanyId(), companyId)).map(DeliveryReceipt::getReceiptId);
    }

    // ── Helpers ─────────────────────────────────────────────────────

    private DeliveryReceipt load(LoggedInUser user, String uuid) {
        return repository.findByUuid(uuid)
                .filter(r -> Objects.equals(r.getCompanyId(), user.getCompanyId()))
                .orElseThrow(() -> new NoSuchElementException("Delivery receipt not found"));
    }

    DeliveryReceiptData toData(DeliveryReceipt r, LorryReceipt lr) {
        DeliveryReceiptData d = new DeliveryReceiptData();
        d.setUuid(r.getUuid());
        d.setReceiptNo(r.getReceiptNo());
        if (lr != null) {
            d.setLrUuid(lr.getUuid());
            d.setLrNo(lr.getLrNo());
        }
        d.setDeliveredAt(r.getDeliveredAt());
        d.setReceivedBy(r.getReceivedBy());
        d.setReceiverPhone(r.getReceiverPhone());
        d.setCondition(r.getPodCondition());
        d.setConditionLabel(r.getPodCondition() == null ? null : options.labelOf(OptionLists.POD_CONDITION, r.getPodCondition()));
        d.setRemarks(r.getRemarks());
        d.setStatus(r.getStatus());
        for (DeliveryReceiptItem i : r.getItems()) {
            DeliveryReceiptData.Item x = new DeliveryReceiptData.Item();
            x.setDescription(i.getDescription());
            x.setDamageType(i.getDamageType());
            x.setDamageTypeLabel(options.labelOf(OptionLists.DAMAGE_TYPE, i.getDamageType()));
            x.setQuantity(i.getQuantity());
            x.setRemark(i.getRemark());
            d.getItems().add(x);
        }
        d.setCreatedAt(r.getCreatedAt());
        return d;
    }

    private static String trim(String s, int max) {
        if (!StringUtils.hasText(s)) return null;
        String t = s.trim();
        if (t.length() > max) throw new IllegalArgumentException("Text is too long (max " + max + " characters).");
        return t;
    }
}
