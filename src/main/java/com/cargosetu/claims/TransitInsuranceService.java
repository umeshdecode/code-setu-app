package com.cargosetu.claims;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.links.DocRef;
import com.cargosetu.links.DocRefResolver;
import com.cargosetu.links.DocType;
import com.cargosetu.links.DocumentLinkService;
import com.cargosetu.movedocs.GoodsDeclaration;
import com.cargosetu.movedocs.GoodsDeclarationRepository;
import com.cargosetu.movedocs.MoveDocSupport;
import com.cargosetu.quotation.entity.Quotation;
import com.cargosetu.quotation.repository.QuotationRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.shifting.entity.ShiftInventoryItem;
import com.cargosetu.shifting.repository.ShiftInventoryItemRepository;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.JsonNode;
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
 * Transit insurance certificate (Phase G6). Filled from the move: insured customer, route, dates and
 * the declared value (goods declaration, else the quotation, else the packing list). The premium is
 * the cover type's rate (TRANSIT_COVER_TYPE meta {@code rate}) on that value, plus GST (meta {@code gst}).
 */
@Service
public class TransitInsuranceService implements DocRefResolver {

    static final String DOC_TYPE = "TRANSIT_INSURANCE";
    static final BigDecimal MAX_VALUE = new BigDecimal("1000000000");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");

    private final TransitInsuranceRepository repository;
    private final GoodsDeclarationRepository declarations;
    private final QuotationRepository quotations;
    private final ShiftInventoryItemRepository inventory;
    private final MoveDocSupport support;
    private final OptionListService options;
    private final DocumentNumberService numbers;
    private final DocumentLinkService links;

    public TransitInsuranceService(TransitInsuranceRepository repository, GoodsDeclarationRepository declarations, QuotationRepository quotations,
                                   ShiftInventoryItemRepository inventory, MoveDocSupport support, OptionListService options,
                                   DocumentNumberService numbers, DocumentLinkService links) {
        this.repository = repository;
        this.declarations = declarations;
        this.quotations = quotations;
        this.inventory = inventory;
        this.support = support;
        this.options = options;
        this.numbers = numbers;
        this.links = links;
    }

    @Transactional(readOnly = true)
    public List<TransitInsuranceData> forShifting(LoggedInUser user, Long shiftingId) {
        Shifting s = support.shifting(user.getCompanyId(), shiftingId);
        return repository.findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(user.getCompanyId(), s.getShiftingId()).stream().map(this::toData).toList();
    }

    /** A new certificate filled from the move, not saved. */
    @Transactional(readOnly = true)
    public TransitInsuranceData draft(LoggedInUser user, Long shiftingId) {
        Shifting s = support.shifting(user.getCompanyId(), shiftingId);
        TransitInsuranceData d = new TransitInsuranceData();
        d.setShiftingId(s.getShiftingId());
        d.setIssueDate(LocalDate.now());
        repository.findFirstByCompanyIdOrderByInsuranceIdDesc(user.getCompanyId()).ifPresent(last -> {
            d.setInsurerName(last.getInsurerName());
            d.setPolicyNo(last.getPolicyNo());
        });
        d.setCoverType(options.defaultCode(OptionLists.TRANSIT_COVER_TYPE));
        d.setCoverTypeLabel(options.labelOf(OptionLists.TRANSIT_COVER_TYPE, d.getCoverType()));
        d.setInsuredName(MoveDocSupport.customerName(s));
        d.setInsuredPhone(MoveDocSupport.customerPhone(s));
        d.setInsuredAddress(s.getFromAddress());
        d.setFromCity(s.getShiftFromCity());
        d.setToCity(s.getShiftToCity());
        d.setTransitStart(s.getShiftingStartDate() != null ? s.getShiftingStartDate() : LocalDate.now());
        LocalDate end = s.getShiftReachedDate() != null ? s.getShiftReachedDate() : d.getTransitStart().plusDays(15);
        d.setValidTill(end.isBefore(d.getTransitStart()) ? d.getTransitStart().plusDays(15) : end.plusDays(7));
        d.setGoodsDescription("Used household goods and personal effects");
        int pieces = 0;
        BigDecimal listValue = BigDecimal.ZERO;
        for (ShiftInventoryItem i : inventory.findByShifting_ShiftingIdOrderByIdAsc(s.getShiftingId())) {
            int q = i.getQuantity() == null || i.getQuantity() < 1 ? 1 : i.getQuantity();
            pieces += q;
            if (i.getDeclaredValue() != null) listValue = listValue.add(BigDecimal.valueOf(i.getDeclaredValue()).multiply(BigDecimal.valueOf(q)));
        }
        d.setPackages(pieces == 0 ? null : pieces);
        GoodsDeclaration decl = declarations.findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(user.getCompanyId(), s.getShiftingId()).stream()
                .filter(g -> GoodsDeclaration.ACTIVE.equals(g.getStatus())).findFirst().orElse(null);
        Quotation q = s.getAcceptedQuotationId() == null ? null : quotations.findById(s.getAcceptedQuotationId()).orElse(null);
        if (decl != null && decl.getTotalValue() != null && decl.getTotalValue().signum() > 0) {
            d.setDeclaredValue(decl.getTotalValue());
            d.setValueSource("GOODS_DECLARATION");
        } else if (q != null && q.getDeclaredValue() != null && q.getDeclaredValue().signum() > 0) {
            d.setDeclaredValue(q.getDeclaredValue());
            d.setValueSource("QUOTATION");
        } else if (listValue.signum() > 0) {
            d.setDeclaredValue(listValue);
            d.setValueSource("PACKING_LIST");
        }
        premium(d);
        return d;
    }

    @Transactional(readOnly = true)
    public TransitInsuranceData get(LoggedInUser user, String uuid) {
        return toData(load(user, uuid));
    }

    @Transactional(readOnly = true)
    public TransitInsurance entity(LoggedInUser user, String uuid) {
        return load(user, uuid);
    }

    /** Loads a certificate of the company by uuid (for claims). */
    @Transactional(readOnly = true)
    public Optional<TransitInsurance> find(Integer companyId, String uuid) {
        return repository.findByUuid(uuid).filter(t -> Objects.equals(t.getCompanyId(), companyId));
    }

    @Transactional
    public TransitInsuranceData create(LoggedInUser user, Long shiftingId, TransitInsuranceData d) {
        if (d == null) throw new IllegalArgumentException("Enter the insurance details.");
        Shifting s = support.shifting(user.getCompanyId(), shiftingId);
        TransitInsurance t = new TransitInsurance();
        t.setUuid(UUID.randomUUID().toString());
        t.setCompanyId(s.getCompanyId());
        t.setShiftingId(s.getShiftingId());
        t.setIssueDate(d.getIssueDate() != null ? d.getIssueDate() : LocalDate.now());
        t.setInsurerName(trim(d.getInsurerName(), 150, "Insurer"));
        if (t.getInsurerName() == null) throw new IllegalArgumentException("Enter the insurance company.");
        t.setPolicyNo(trim(d.getPolicyNo(), 60, "Policy number"));
        if (t.getPolicyNo() == null) throw new IllegalArgumentException("Enter the policy number.");
        String cover = StringUtils.hasText(d.getCoverType()) ? d.getCoverType().trim() : options.defaultCode(OptionLists.TRANSIT_COVER_TYPE);
        if (cover == null || !options.isValid(OptionLists.TRANSIT_COVER_TYPE, cover)) throw new IllegalArgumentException("Choose the cover.");
        t.setCoverType(cover);
        String insured = trim(d.getInsuredName(), 150, "Insured name");
        t.setInsuredName(insured != null ? insured : MoveDocSupport.customerName(s));
        if (t.getInsuredName() == null) throw new IllegalArgumentException("Enter the insured person's name.");
        String phone = trim(d.getInsuredPhone(), 20, "Phone");
        t.setInsuredPhone(phone != null ? phone : MoveDocSupport.customerPhone(s));
        t.setInsuredAddress(trim(d.getInsuredAddress(), 500, "Address"));
        String from = trim(d.getFromCity(), 100, "From");
        String to = trim(d.getToCity(), 100, "To");
        t.setFromCity(from != null ? from : s.getShiftFromCity());
        t.setToCity(to != null ? to : s.getShiftToCity());
        t.setTransitStart(d.getTransitStart() != null ? d.getTransitStart() : LocalDate.now());
        if (d.getValidTill() == null) throw new IllegalArgumentException("Enter the valid till date.");
        if (d.getValidTill().isBefore(t.getTransitStart())) throw new IllegalArgumentException("Valid till can't be before the transit date.");
        t.setValidTill(d.getValidTill());
        String vehicle = trim(d.getVehicleNo(), 20, "Vehicle number");
        t.setVehicleNo(vehicle == null ? null : vehicle.replace(" ", "").toUpperCase(Locale.ROOT));
        t.setGoodsDescription(trim(d.getGoodsDescription(), 500, "Goods description"));
        if (d.getPackages() != null && (d.getPackages() < 0 || d.getPackages() > 100000)) throw new IllegalArgumentException("Check the number of packages.");
        t.setPackages(d.getPackages());
        if (d.getDeclaredValue() == null || d.getDeclaredValue().signum() <= 0) throw new IllegalArgumentException("Enter the declared value of the goods.");
        if (d.getDeclaredValue().compareTo(MAX_VALUE) >= 0) throw new IllegalArgumentException("The declared value is too large.");
        if (d.getPremiumRate() != null && (d.getPremiumRate().signum() < 0 || d.getPremiumRate().compareTo(HUNDRED) > 0)) {
            throw new IllegalArgumentException("Check the premium rate.");
        }
        TransitInsuranceData calc = new TransitInsuranceData();
        calc.setCoverType(cover);
        calc.setDeclaredValue(d.getDeclaredValue());
        calc.setPremiumRate(d.getPremiumRate());
        calc.setPremium(d.getPremium());
        calc.setGstRate(d.getGstRate());
        premium(calc);
        t.setDeclaredValue(calc.getDeclaredValue().setScale(2, RoundingMode.HALF_UP));
        t.setPremiumRate(calc.getPremiumRate());
        t.setPremium(calc.getPremium());
        t.setGstRate(calc.getGstRate());
        t.setGstAmount(calc.getGstAmount());
        t.setTotalPremium(calc.getTotalPremium());
        t.setRemarks(trim(d.getRemarks(), 1000, "Remarks"));
        t.setStatus(TransitInsurance.ACTIVE);
        t.setCreatedBy(user.getStaffId());
        t.setCreatedAt(LocalDateTime.now());
        t.setUpdatedAt(LocalDateTime.now());
        t.setCertificateNo(numbers.nextNumber(s.getCompanyId(), DOC_TYPE));
        repository.save(t);
        if (s.getAcceptedQuotationId() != null) {
            links.link(s.getCompanyId(), DocType.QUOTATION, s.getAcceptedQuotationId(), DocType.TRANSIT_INSURANCE, t.getInsuranceId());
        }
        return toData(t);
    }

    @Transactional
    public TransitInsuranceData cancel(LoggedInUser user, String uuid, String note) {
        TransitInsurance t = load(user, uuid);
        if (TransitInsurance.CANCELLED.equals(t.getStatus())) throw new IllegalArgumentException("This certificate is already cancelled.");
        t.setStatus(TransitInsurance.CANCELLED);
        t.setCancelNote(trim(note, 500, "Note"));
        t.setUpdatedAt(LocalDateTime.now());
        repository.save(t);
        return toData(t);
    }

    /** Variables for templates/documents/transit-insurance.html. */
    @Transactional(readOnly = true)
    public Map<String, Object> templateVariables(TransitInsurance t) {
        Map<String, Object> m = new HashMap<>();
        m.put("certificateNo", t.getCertificateNo());
        m.put("date", fmt(t.getIssueDate()));
        m.put("insurer", t.getInsurerName());
        m.put("policyNo", t.getPolicyNo());
        m.put("cover", options.labelOf(OptionLists.TRANSIT_COVER_TYPE, t.getCoverType()));
        m.put("coverText", options.find(OptionLists.TRANSIT_COVER_TYPE, t.getCoverType()).map(o -> o.getDescription()).orElse(null));
        m.put("insuredName", t.getInsuredName());
        m.put("insuredPhone", t.getInsuredPhone());
        m.put("insuredAddress", t.getInsuredAddress());
        m.put("fromCity", t.getFromCity());
        m.put("toCity", t.getToCity());
        m.put("transitStart", fmt(t.getTransitStart()));
        m.put("validTill", fmt(t.getValidTill()));
        m.put("vehicleNo", t.getVehicleNo());
        m.put("goods", t.getGoodsDescription());
        m.put("packages", t.getPackages());
        m.put("declaredValue", t.getDeclaredValue());
        m.put("premiumRate", t.getPremiumRate() == null ? null : t.getPremiumRate().stripTrailingZeros().toPlainString());
        m.put("premium", t.getPremium());
        m.put("gstRate", t.getGstRate() == null ? null : t.getGstRate().stripTrailingZeros().toPlainString());
        m.put("gstAmount", t.getGstAmount());
        m.put("totalPremium", t.getTotalPremium());
        m.put("remarks", t.getRemarks());
        Map<String, Object> vars = new HashMap<>();
        vars.put("ins", m);
        return vars;
    }

    // ── Links ───────────────────────────────────────────────────────

    @Override
    public Set<String> types() {
        return Set.of(DocType.TRANSIT_INSURANCE);
    }

    @Override
    public Map<Long, DocRef> find(String type, Integer companyId, Collection<Long> ids) {
        Map<Long, DocRef> out = new HashMap<>();
        for (TransitInsurance t : repository.findByCompanyIdAndInsuranceIdIn(companyId, ids)) {
            out.put(t.getInsuranceId(), new DocRef(DocType.TRANSIT_INSURANCE, null, t.getInsuranceId(), t.getUuid(), t.getCertificateNo(),
                    t.getIssueDate(), t.getStatus(), null, t.getDeclaredValue()));
        }
        return out;
    }

    @Override
    public Optional<Long> idOf(String type, Integer companyId, String uuid) {
        return find(companyId, uuid).map(TransitInsurance::getInsuranceId);
    }

    // ── Helpers ─────────────────────────────────────────────────────

    /** Fills premium, GST and total from the value, rate and cover type defaults. */
    void premium(TransitInsuranceData d) {
        JsonNode meta = options.meta(OptionLists.TRANSIT_COVER_TYPE, d.getCoverType());
        if (d.getPremiumRate() == null && meta.has("rate")) d.setPremiumRate(meta.path("rate").decimalValue());
        if (d.getGstRate() == null) d.setGstRate(meta.has("gst") ? meta.path("gst").decimalValue() : BigDecimal.valueOf(18));
        BigDecimal value = d.getDeclaredValue();
        if (value == null) return;
        BigDecimal premium = d.getPremiumRate() == null ? BigDecimal.ZERO
                : value.multiply(d.getPremiumRate()).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal minimum = meta.has("minPremium") ? meta.path("minPremium").decimalValue() : BigDecimal.ZERO;
        if (premium.compareTo(minimum) < 0) premium = minimum.setScale(2, RoundingMode.HALF_UP);
        d.setPremium(premium);
        d.setGstAmount(premium.multiply(d.getGstRate()).divide(HUNDRED, 2, RoundingMode.HALF_UP));
        d.setTotalPremium(premium.add(d.getGstAmount()));
    }

    private static String fmt(LocalDate d) {
        return d == null ? null : d.format(DATE);
    }

    private TransitInsurance load(LoggedInUser user, String uuid) {
        return find(user.getCompanyId(), uuid).orElseThrow(() -> new NoSuchElementException("Certificate not found"));
    }

    static String trim(String s, int max, String what) {
        if (!StringUtils.hasText(s)) return null;
        String t = s.trim();
        if (t.length() > max) throw new IllegalArgumentException(what + " is too long (max " + max + " characters).");
        return t;
    }

    TransitInsuranceData toData(TransitInsurance t) {
        TransitInsuranceData d = new TransitInsuranceData();
        d.setUuid(t.getUuid());
        d.setCertificateNo(t.getCertificateNo());
        d.setShiftingId(t.getShiftingId());
        d.setIssueDate(t.getIssueDate());
        d.setInsurerName(t.getInsurerName());
        d.setPolicyNo(t.getPolicyNo());
        d.setCoverType(t.getCoverType());
        d.setCoverTypeLabel(options.labelOf(OptionLists.TRANSIT_COVER_TYPE, t.getCoverType()));
        d.setInsuredName(t.getInsuredName());
        d.setInsuredPhone(t.getInsuredPhone());
        d.setInsuredAddress(t.getInsuredAddress());
        d.setFromCity(t.getFromCity());
        d.setToCity(t.getToCity());
        d.setTransitStart(t.getTransitStart());
        d.setValidTill(t.getValidTill());
        d.setVehicleNo(t.getVehicleNo());
        d.setGoodsDescription(t.getGoodsDescription());
        d.setPackages(t.getPackages());
        d.setDeclaredValue(t.getDeclaredValue());
        d.setPremiumRate(t.getPremiumRate());
        d.setPremium(t.getPremium());
        d.setGstRate(t.getGstRate());
        d.setGstAmount(t.getGstAmount());
        d.setTotalPremium(t.getTotalPremium());
        d.setRemarks(t.getRemarks());
        d.setStatus(t.getStatus());
        d.setCancelNote(t.getCancelNote());
        d.setCreatedAt(t.getCreatedAt());
        return d;
    }
}
