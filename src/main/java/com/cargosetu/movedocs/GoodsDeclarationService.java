package com.cargosetu.movedocs;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.links.DocRef;
import com.cargosetu.links.DocRefResolver;
import com.cargosetu.links.DocType;
import com.cargosetu.links.DocumentLinkService;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.shifting.entity.ShiftInventoryItem;
import com.cargosetu.shifting.repository.ShiftInventoryItemRepository;
import com.cargosetu.utils.OptionLists;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.cargosetu.movedocs.MoveDocSupport.trim;

/**
 * Household goods declaration (Phase G4c). The customer of a move lists the goods with their value
 * (prefilled from the packing list), chooses owner's or carrier's risk, and signs.
 */
@Service
public class GoodsDeclarationService implements DocRefResolver {

    static final String DOC_TYPE = "GOODS_DECLARATION";
    static final int MAX_ITEMS = 300;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a");

    private final GoodsDeclarationRepository repository;
    private final ShiftInventoryItemRepository inventory;
    private final MoveDocSupport support;
    private final OptionListService options;
    private final DocumentNumberService numbers;
    private final DocumentLinkService links;

    public GoodsDeclarationService(GoodsDeclarationRepository repository, ShiftInventoryItemRepository inventory, MoveDocSupport support,
                                   OptionListService options, DocumentNumberService numbers, DocumentLinkService links) {
        this.repository = repository;
        this.inventory = inventory;
        this.support = support;
        this.options = options;
        this.numbers = numbers;
        this.links = links;
    }

    /** Declarations of one move, newest first. */
    @Transactional(readOnly = true)
    public List<GoodsDeclarationData> forShifting(LoggedInUser user, Long shiftingId) {
        Shifting s = support.shifting(user.getCompanyId(), shiftingId);
        return repository.findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(user.getCompanyId(), s.getShiftingId()).stream()
                .map(this::toData).toList();
    }

    /** A new declaration filled from the move and its packing list, not saved. */
    @Transactional(readOnly = true)
    public GoodsDeclarationData draft(LoggedInUser user, Long shiftingId) {
        Shifting s = support.shifting(user.getCompanyId(), shiftingId);
        GoodsDeclarationData d = new GoodsDeclarationData();
        d.setShiftingId(s.getShiftingId());
        d.setDeclarationDate(LocalDate.now());
        d.setCustomerName(MoveDocSupport.customerName(s));
        d.setCustomerPhone(MoveDocSupport.customerPhone(s));
        d.setFromCity(s.getShiftFromCity());
        d.setToCity(s.getShiftToCity());
        d.setRiskType(options.isValid(OptionLists.RISK_TYPE, "OWNER") ? "OWNER" : options.defaultCode(OptionLists.RISK_TYPE));
        d.setRiskTypeLabel(options.labelOf(OptionLists.RISK_TYPE, d.getRiskType()));
        d.setSignedPlace(s.getShiftFromCity());
        for (ShiftInventoryItem i : inventory.findByShifting_ShiftingIdOrderByIdAsc(s.getShiftingId())) {
            GoodsDeclarationData.Item x = new GoodsDeclarationData.Item();
            x.setRoomName(i.getRoomName());
            x.setItemName(i.getItemName());
            x.setQuantity(i.getQuantity() == null || i.getQuantity() < 1 ? 1 : i.getQuantity());
            x.setDeclaredValue(i.getDeclaredValue() == null ? BigDecimal.ZERO : BigDecimal.valueOf(i.getDeclaredValue()));
            x.setAmount(x.getDeclaredValue().multiply(BigDecimal.valueOf(x.getQuantity())));
            x.setCondition(i.getConditionStatus());
            x.setConditionLabel(conditionLabel(i.getConditionStatus()));
            x.setRemarks(i.getRemarks() == null || i.getRemarks().length() > 300 ? null : i.getRemarks());
            d.getItems().add(x);
        }
        totals(d);
        return d;
    }

    @Transactional(readOnly = true)
    public GoodsDeclarationData get(LoggedInUser user, String uuid) {
        return toData(load(user, uuid));
    }

    /** Saves the signed declaration with its number. Signature is optional (paper copy signed by hand). */
    @Transactional
    public GoodsDeclarationData create(LoggedInUser user, Long shiftingId, GoodsDeclarationData d, MultipartFile signature) {
        if (d == null) throw new IllegalArgumentException("Enter the declaration.");
        Shifting s = support.shifting(user.getCompanyId(), shiftingId);
        String name = trim(d.getCustomerName(), 150, "Customer name");
        if (name == null) name = MoveDocSupport.customerName(s);
        if (name == null) throw new IllegalArgumentException("Enter the customer's name.");
        String risk = StringUtils.hasText(d.getRiskType()) ? d.getRiskType().trim() : "OWNER";
        if (!options.isValid(OptionLists.RISK_TYPE, risk)) throw new IllegalArgumentException("Choose owner's or carrier's risk.");
        List<GoodsDeclarationItem> items = items(d.getItems());
        if (items.isEmpty()) throw new IllegalArgumentException("List at least one item.");

        GoodsDeclaration g = new GoodsDeclaration();
        g.setUuid(UUID.randomUUID().toString());
        g.setCompanyId(s.getCompanyId());
        g.setShiftingId(s.getShiftingId());
        g.setDeclarationDate(d.getDeclarationDate() != null ? d.getDeclarationDate() : LocalDate.now());
        g.setCustomerName(name);
        String phone = trim(d.getCustomerPhone(), 20, "Phone");
        g.setCustomerPhone(phone != null ? phone : MoveDocSupport.customerPhone(s));
        g.setFromCity(s.getShiftFromCity());
        g.setToCity(s.getShiftToCity());
        g.setRiskType(risk);
        g.getItems().addAll(items);
        g.setTotalValue(items.stream().map(i -> i.getDeclaredValue().multiply(BigDecimal.valueOf(i.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        g.setSignedPlace(trim(d.getSignedPlace(), 100, "Place"));
        g.setRemarks(trim(d.getRemarks(), 1000, "Remarks"));
        g.setStatus(GoodsDeclaration.ACTIVE);
        g.setCreatedBy(user.getStaffId());
        g.setCreatedAt(LocalDateTime.now());
        g.setUpdatedAt(LocalDateTime.now());
        String key = support.upload(signature, "goods-declaration/" + s.getCompanyId() + "/" + g.getUuid() + "/", "Signature");
        if (key != null) {
            g.setSignatureKey(key);
            g.setSignedAt(LocalDateTime.now());
        }
        g.setDeclarationNo(numbers.nextNumber(s.getCompanyId(), DOC_TYPE));
        repository.save(g);
        if (s.getAcceptedQuotationId() != null) {
            links.link(s.getCompanyId(), DocType.QUOTATION, s.getAcceptedQuotationId(), DocType.GOODS_DECLARATION, g.getDeclarationId());
        }
        return toData(g);
    }

    @Transactional
    public GoodsDeclarationData cancel(LoggedInUser user, String uuid, String note) {
        GoodsDeclaration g = load(user, uuid);
        if (GoodsDeclaration.CANCELLED.equals(g.getStatus())) throw new IllegalArgumentException("This declaration is already cancelled.");
        g.setStatus(GoodsDeclaration.CANCELLED);
        g.setCancelNote(trim(note, 500, "Note"));
        g.setUpdatedAt(LocalDateTime.now());
        repository.save(g);
        return toData(g);
    }

    @Transactional(readOnly = true)
    public byte[] signature(LoggedInUser user, String uuid) {
        return support.download(load(user, uuid).getSignatureKey());
    }

    @Transactional(readOnly = true)
    public GoodsDeclaration entity(LoggedInUser user, String uuid) {
        return load(user, uuid);
    }

    // ── PDF ─────────────────────────────────────────────────────────

    /** Variables for templates/documents/goods-declaration.html. */
    @Transactional(readOnly = true)
    public Map<String, Object> templateVariables(GoodsDeclaration g, Shifting s) {
        Map<String, Object> m = new HashMap<>();
        m.put("declarationNo", g.getDeclarationNo());
        m.put("date", g.getDeclarationDate() == null ? null : g.getDeclarationDate().format(DATE));
        m.put("customerName", g.getCustomerName());
        m.put("customerPhone", g.getCustomerPhone());
        m.put("fromCity", g.getFromCity());
        m.put("toCity", g.getToCity());
        m.put("fromAddress", s == null ? null : s.getFromAddress());
        m.put("toAddress", s == null ? null : s.getToAddress());
        m.put("moveDate", s == null || s.getShiftingStartDate() == null ? null : s.getShiftingStartDate().format(DATE));
        m.put("ownerRisk", !"CARRIER".equals(g.getRiskType()));
        m.put("riskLabel", options.labelOf(OptionLists.RISK_TYPE, g.getRiskType()));
        m.put("totalValue", g.getTotalValue() == null ? BigDecimal.ZERO : g.getTotalValue());
        int pieces = 0;
        List<Map<String, Object>> items = new ArrayList<>();
        int n = 0;
        for (GoodsDeclarationItem i : g.getItems()) {
            Map<String, Object> x = new HashMap<>();
            x.put("serial", ++n);
            x.put("room", i.getRoomName());
            x.put("item", i.getItemName());
            x.put("quantity", i.getQuantity());
            x.put("value", i.getDeclaredValue());
            x.put("amount", i.getDeclaredValue().multiply(BigDecimal.valueOf(i.getQuantity())));
            x.put("condition", conditionLabel(i.getItemCondition()));
            x.put("remarks", i.getRemarks());
            items.add(x);
            pieces += i.getQuantity();
        }
        m.put("items", items);
        m.put("totalPieces", pieces);
        m.put("signedPlace", g.getSignedPlace());
        m.put("signedAt", g.getSignedAt() == null ? null : g.getSignedAt().format(WHEN));
        m.put("signatureBase64", support.base64(g.getSignatureKey()));
        m.put("remarks", g.getRemarks());
        Map<String, Object> vars = new HashMap<>();
        vars.put("decl", m);
        return vars;
    }

    // ── Links ───────────────────────────────────────────────────────

    @Override
    public Set<String> types() {
        return Set.of(DocType.GOODS_DECLARATION);
    }

    @Override
    public Map<Long, DocRef> find(String type, Integer companyId, Collection<Long> ids) {
        Map<Long, DocRef> out = new HashMap<>();
        for (GoodsDeclaration g : repository.findByCompanyIdAndDeclarationIdIn(companyId, ids)) {
            out.put(g.getDeclarationId(), new DocRef(DocType.GOODS_DECLARATION, null, g.getDeclarationId(), g.getUuid(), g.getDeclarationNo(),
                    g.getDeclarationDate(), g.getStatus(), null, g.getTotalValue()));
        }
        return out;
    }

    @Override
    public Optional<Long> idOf(String type, Integer companyId, String uuid) {
        return repository.findByUuid(uuid).filter(g -> Objects.equals(g.getCompanyId(), companyId)).map(GoodsDeclaration::getDeclarationId);
    }

    // ── Helpers ─────────────────────────────────────────────────────

    private List<GoodsDeclarationItem> items(List<GoodsDeclarationData.Item> in) {
        List<GoodsDeclarationItem> out = new ArrayList<>();
        if (in == null) return out;
        if (in.size() > MAX_ITEMS) throw new IllegalArgumentException("A declaration can list at most " + MAX_ITEMS + " items.");
        int order = 0;
        for (GoodsDeclarationData.Item i : in) {
            if (i == null) continue;
            String name = trim(i.getItemName(), 255, "Item name");
            if (name == null) continue;
            int qty = i.getQuantity() == null ? 1 : i.getQuantity();
            if (qty < 1 || qty > 10000) throw new IllegalArgumentException("Check the quantity of " + name + ".");
            BigDecimal value = i.getDeclaredValue() == null ? BigDecimal.ZERO : i.getDeclaredValue();
            if (value.signum() < 0) throw new IllegalArgumentException("The value of " + name + " can't be negative.");
            GoodsDeclarationItem e = new GoodsDeclarationItem();
            e.setSortOrder(++order);
            e.setRoomName(trim(i.getRoomName(), 100, "Room"));
            e.setItemName(name);
            e.setQuantity(qty);
            e.setDeclaredValue(value);
            e.setItemCondition(trim(i.getCondition(), 40, "Condition"));
            e.setRemarks(trim(i.getRemarks(), 300, "Remarks"));
            out.add(e);
        }
        return out;
    }

    private String conditionLabel(String condition) {
        return StringUtils.hasText(condition) ? options.labelOf(OptionLists.PACKING_CONDITION, condition) : null;
    }

    private GoodsDeclaration load(LoggedInUser user, String uuid) {
        return repository.findByUuid(uuid)
                .filter(g -> Objects.equals(g.getCompanyId(), user.getCompanyId()))
                .orElseThrow(() -> new NoSuchElementException("Declaration not found"));
    }

    private static void totals(GoodsDeclarationData d) {
        BigDecimal total = BigDecimal.ZERO;
        int pieces = 0;
        for (GoodsDeclarationData.Item i : d.getItems()) {
            total = total.add(i.getAmount() == null ? BigDecimal.ZERO : i.getAmount());
            pieces += i.getQuantity() == null ? 0 : i.getQuantity();
        }
        d.setTotalValue(total);
        d.setTotalPieces(pieces);
    }

    GoodsDeclarationData toData(GoodsDeclaration g) {
        GoodsDeclarationData d = new GoodsDeclarationData();
        d.setUuid(g.getUuid());
        d.setDeclarationNo(g.getDeclarationNo());
        d.setShiftingId(g.getShiftingId());
        d.setDeclarationDate(g.getDeclarationDate());
        d.setCustomerName(g.getCustomerName());
        d.setCustomerPhone(g.getCustomerPhone());
        d.setFromCity(g.getFromCity());
        d.setToCity(g.getToCity());
        d.setRiskType(g.getRiskType());
        d.setRiskTypeLabel(options.labelOf(OptionLists.RISK_TYPE, g.getRiskType()));
        d.setSignedPlace(g.getSignedPlace());
        d.setSignedAt(g.getSignedAt());
        d.setSigned(StringUtils.hasText(g.getSignatureKey()));
        d.setRemarks(g.getRemarks());
        d.setStatus(g.getStatus());
        d.setCancelNote(g.getCancelNote());
        d.setCreatedAt(g.getCreatedAt());
        for (GoodsDeclarationItem i : g.getItems()) {
            GoodsDeclarationData.Item x = new GoodsDeclarationData.Item();
            x.setRoomName(i.getRoomName());
            x.setItemName(i.getItemName());
            x.setQuantity(i.getQuantity());
            x.setDeclaredValue(i.getDeclaredValue());
            x.setAmount(i.getDeclaredValue().multiply(BigDecimal.valueOf(i.getQuantity())));
            x.setCondition(i.getItemCondition());
            x.setConditionLabel(conditionLabel(i.getItemCondition()));
            x.setRemarks(i.getRemarks());
            d.getItems().add(x);
        }
        totals(d);
        return d;
    }
}
