package com.cargosetu.movedocs;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.links.DocRef;
import com.cargosetu.links.DocRefResolver;
import com.cargosetu.links.DocType;
import com.cargosetu.links.DocumentLinkService;
import com.cargosetu.lr.entity.LorryReceipt;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static com.cargosetu.movedocs.MoveDocSupport.trim;

/**
 * Vehicle condition report (Phase G4c) for a car or bike being moved: checklist, damage marks on a
 * drawing, odometer, fuel, photos and both signatures. Made at pickup and again at delivery.
 */
@Service
public class VehicleConditionService implements DocRefResolver {

    static final String DOC_TYPE = "VEHICLE_CONDITION";
    static final int MAX_MARKS = 60;
    static final int MAX_PHOTOS = 12;
    /** Photos printed on the PDF; the rest stay in the app. */
    static final int PDF_PHOTOS = 6;
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd MMM yyyy, hh:mm a");

    private final VehicleConditionRepository repository;
    private final LorryReceiptRepository lrs;
    private final MoveDocSupport support;
    private final OptionListService options;
    private final DocumentNumberService numbers;
    private final DocumentLinkService links;

    public VehicleConditionService(VehicleConditionRepository repository, LorryReceiptRepository lrs, MoveDocSupport support,
                                   OptionListService options, DocumentNumberService numbers, DocumentLinkService links) {
        this.repository = repository;
        this.lrs = lrs;
        this.support = support;
        this.options = options;
        this.numbers = numbers;
        this.links = links;
    }

    /** Reports of a move or of an LR, newest first. */
    @Transactional(readOnly = true)
    public List<VehicleConditionData> list(LoggedInUser user, Long shiftingId, String lrUuid) {
        List<VehicleCondition> found;
        if (StringUtils.hasText(lrUuid)) {
            found = repository.findByCompanyIdAndLrIdOrderByCreatedAtDesc(user.getCompanyId(), lr(user, lrUuid).getLrId());
        } else if (shiftingId != null) {
            found = repository.findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(user.getCompanyId(),
                    support.shifting(user.getCompanyId(), shiftingId).getShiftingId());
        } else {
            throw new IllegalArgumentException("Choose the move or the LR.");
        }
        return found.stream().map(this::toData).toList();
    }

    @Transactional(readOnly = true)
    public VehicleConditionData get(LoggedInUser user, String uuid) {
        return toData(load(user, uuid));
    }

    @Transactional
    public VehicleConditionData create(LoggedInUser user, VehicleConditionData d, List<MultipartFile> photos,
                                       MultipartFile customerSignature, MultipartFile staffSignature) {
        if (d == null) throw new IllegalArgumentException("Enter the vehicle details.");
        Shifting s = d.getShiftingId() == null ? null : support.shifting(user.getCompanyId(), d.getShiftingId());
        LorryReceipt lr = StringUtils.hasText(d.getLrUuid()) ? lr(user, d.getLrUuid()) : null;
        if (s == null && lr == null) throw new IllegalArgumentException("Choose the move or the LR this vehicle belongs to.");
        if (s == null && lr.getShiftingId() != null) {
            s = support.shifting(user.getCompanyId(), lr.getShiftingId());
        }

        VehicleCondition v = new VehicleCondition();
        v.setUuid(UUID.randomUUID().toString());
        v.setCompanyId(user.getCompanyId());
        v.setShiftingId(s == null ? null : s.getShiftingId());
        v.setLrId(lr == null ? null : lr.getLrId());
        v.setInspectedAt(d.getInspectedAt() != null ? d.getInspectedAt() : LocalDateTime.now());
        v.setStage(code(OptionLists.VEHICLE_REPORT_STAGE, d.getStage(), "stage"));
        v.setVehicleType(code(OptionLists.MOVED_VEHICLE_TYPE, d.getVehicleType(), "vehicle type"));
        v.setMakeModel(trim(d.getMakeModel(), 120, "Make and model"));
        String reg = trim(d.getRegistrationNo(), 20, "Registration no.");
        if (reg == null) throw new IllegalArgumentException("Enter the registration number.");
        v.setRegistrationNo(reg.toUpperCase(Locale.ROOT));
        v.setColour(trim(d.getColour(), 40, "Colour"));
        v.setChassisNo(trim(d.getChassisNo(), 40, "Chassis no."));
        if (d.getOdometerKm() != null && (d.getOdometerKm() < 0 || d.getOdometerKm() > 9_999_999)) {
            throw new IllegalArgumentException("Check the odometer reading.");
        }
        v.setOdometerKm(d.getOdometerKm());
        if (StringUtils.hasText(d.getFuelLevel())) v.setFuelLevel(code(OptionLists.FUEL_LEVEL, d.getFuelLevel(), "fuel level"));
        if (d.getKeysCount() != null && (d.getKeysCount() < 0 || d.getKeysCount() > 20)) throw new IllegalArgumentException("Check the number of keys.");
        v.setKeysCount(d.getKeysCount());
        v.setPlace(trim(d.getPlace(), 150, "Place"));
        v.setRemarks(trim(d.getRemarks(), 1000, "Remarks"));
        String customer = trim(d.getCustomerName(), 150, "Customer name");
        if (customer == null) customer = s != null ? MoveDocSupport.customerName(s) : lr.getConsignor() == null ? null : lr.getConsignor().getName();
        v.setCustomerName(customer);
        String phone = trim(d.getCustomerPhone(), 20, "Phone");
        if (phone == null) phone = s != null ? MoveDocSupport.customerPhone(s) : lr.getConsignor() == null ? null : lr.getConsignor().getPhone();
        v.setCustomerPhone(phone);
        String staff = trim(d.getStaffName(), 150, "Staff name");
        if (staff == null) staff = (Objects.toString(user.getFirstName(), "") + " " + Objects.toString(user.getLastName(), "")).trim();
        v.setStaffName(staff.isEmpty() ? null : staff);
        checks(v, d.getChecks());
        marks(v, d.getMarks());
        v.setStatus(VehicleCondition.ACTIVE);
        v.setCreatedBy(user.getStaffId());
        v.setCreatedAt(LocalDateTime.now());
        v.setUpdatedAt(LocalDateTime.now());

        List<MultipartFile> files = photos == null ? List.of() : photos.stream().filter(f -> f != null && !f.isEmpty()).toList();
        if (files.size() > MAX_PHOTOS) throw new IllegalArgumentException("Add at most " + MAX_PHOTOS + " photos.");
        String folder = "vehicle-condition/" + v.getCompanyId() + "/" + v.getUuid() + "/";
        int order = 0;
        for (MultipartFile f : files) {
            VehicleConditionPhoto p = new VehicleConditionPhoto();
            p.setSortOrder(++order);
            p.setPhotoKey(support.upload(f, folder, "Photo"));
            String caption = d.getPhotoCaptions() != null && d.getPhotoCaptions().size() >= order ? d.getPhotoCaptions().get(order - 1) : null;
            p.setCaption(trim(caption, 150, "Photo caption"));
            v.getPhotos().add(p);
        }
        v.setCustomerSignatureKey(support.upload(customerSignature, folder, "Customer signature"));
        v.setStaffSignatureKey(support.upload(staffSignature, folder, "Staff signature"));
        v.setReportNo(numbers.nextNumber(v.getCompanyId(), DOC_TYPE));
        repository.save(v);
        if (lr != null) {
            links.link(v.getCompanyId(), DocType.LR, lr.getLrId(), DocType.VEHICLE_CONDITION, v.getReportId());
        } else if (s.getAcceptedQuotationId() != null) {
            links.link(v.getCompanyId(), DocType.QUOTATION, s.getAcceptedQuotationId(), DocType.VEHICLE_CONDITION, v.getReportId());
        }
        return toData(v);
    }

    @Transactional
    public VehicleConditionData cancel(LoggedInUser user, String uuid, String note) {
        VehicleCondition v = load(user, uuid);
        if (VehicleCondition.CANCELLED.equals(v.getStatus())) throw new IllegalArgumentException("This report is already cancelled.");
        v.setStatus(VehicleCondition.CANCELLED);
        v.setCancelNote(trim(note, 500, "Note"));
        v.setUpdatedAt(LocalDateTime.now());
        repository.save(v);
        return toData(v);
    }

    /** Photo bytes by position (0 = first), or a signature: "customer" / "staff". */
    @Transactional(readOnly = true)
    public byte[] image(LoggedInUser user, String uuid, String which) {
        VehicleCondition v = load(user, uuid);
        if ("customer".equalsIgnoreCase(which)) return support.download(v.getCustomerSignatureKey());
        if ("staff".equalsIgnoreCase(which)) return support.download(v.getStaffSignatureKey());
        int index;
        try {
            index = Integer.parseInt(which);
        } catch (NumberFormatException e) {
            throw new NoSuchElementException("Image not found");
        }
        if (index < 0 || index >= v.getPhotos().size()) throw new NoSuchElementException("Photo not found");
        return support.download(v.getPhotos().get(index).getPhotoKey());
    }

    @Transactional(readOnly = true)
    public VehicleCondition entity(LoggedInUser user, String uuid) {
        return load(user, uuid);
    }

    // ── PDF ─────────────────────────────────────────────────────────

    /** Variables for templates/documents/vehicle-condition.html. */
    @Transactional(readOnly = true)
    public Map<String, Object> templateVariables(VehicleCondition v) {
        Map<String, Object> m = new HashMap<>();
        m.put("reportNo", v.getReportNo());
        m.put("inspectedAt", v.getInspectedAt() == null ? null : v.getInspectedAt().format(WHEN));
        m.put("stage", options.labelOf(OptionLists.VEHICLE_REPORT_STAGE, v.getStage()));
        m.put("delivery", "DELIVERY".equals(v.getStage()));
        m.put("vehicleType", options.labelOf(OptionLists.MOVED_VEHICLE_TYPE, v.getVehicleType()));
        m.put("diagram", diagram(v.getVehicleType()));
        m.put("makeModel", v.getMakeModel());
        m.put("registrationNo", v.getRegistrationNo());
        m.put("colour", v.getColour());
        m.put("chassisNo", v.getChassisNo());
        m.put("odometerKm", v.getOdometerKm());
        m.put("fuel", v.getFuelLevel() == null ? null : options.labelOf(OptionLists.FUEL_LEVEL, v.getFuelLevel()));
        m.put("fuelPercent", v.getFuelLevel() == null ? null
                : Math.round(options.meta(OptionLists.FUEL_LEVEL, v.getFuelLevel()).path("fraction").asDouble(0) * 100));
        m.put("keysCount", v.getKeysCount());
        m.put("place", v.getPlace());
        m.put("remarks", v.getRemarks());
        m.put("customerName", v.getCustomerName());
        m.put("customerPhone", v.getCustomerPhone());
        m.put("staffName", v.getStaffName());
        m.put("customerSignature", support.base64(v.getCustomerSignatureKey()));
        m.put("staffSignature", support.base64(v.getStaffSignatureKey()));
        LorryReceipt lr = v.getLrId() == null ? null : lrs.findById(v.getLrId()).orElse(null);
        m.put("lrNo", lr == null ? null : lr.getLrNo());
        m.put("route", lr != null ? route(lr.getFromCity(), lr.getToCity()) : null);
        List<Map<String, Object>> checks = new ArrayList<>();
        int damaged = 0;
        for (VehicleConditionCheck c : v.getChecks()) {
            Map<String, Object> x = new HashMap<>();
            x.put("item", options.labelOf(OptionLists.VEHICLE_CHECKLIST_ITEM, c.getItemCode()));
            x.put("result", options.labelOf(OptionLists.VEHICLE_CHECK_RESULT, c.getResult()));
            x.put("color", options.meta(OptionLists.VEHICLE_CHECK_RESULT, c.getResult()).path("color").asText("#555555"));
            x.put("ok", "OK".equals(c.getResult()));
            x.put("note", c.getNote());
            if (!"OK".equals(c.getResult()) && !"NA".equals(c.getResult())) damaged++;
            checks.add(x);
        }
        m.put("checks", checks);
        m.put("problemCount", damaged + v.getMarks().size());
        List<Map<String, Object>> marks = new ArrayList<>();
        int n = 0;
        for (VehicleConditionMark k : v.getMarks()) {
            JsonNode meta = options.meta(OptionLists.VEHICLE_DAMAGE_TYPE, k.getDamageType());
            Map<String, Object> x = new HashMap<>();
            x.put("serial", ++n);
            x.put("left", percent(k.getPosX()));
            x.put("top", percent(k.getPosY()));
            x.put("label", options.labelOf(OptionLists.VEHICLE_DAMAGE_TYPE, k.getDamageType()));
            x.put("short", meta.path("short").asText("X"));
            x.put("color", meta.path("color").asText("#b91c1c"));
            x.put("note", k.getNote());
            marks.add(x);
        }
        m.put("marks", marks);
        List<Map<String, Object>> photos = new ArrayList<>();
        for (VehicleConditionPhoto p : v.getPhotos()) {
            if (photos.size() >= PDF_PHOTOS) break;
            String b64 = support.base64(p.getPhotoKey());
            if (b64 == null) continue;
            Map<String, Object> x = new HashMap<>();
            x.put("image", b64);
            x.put("caption", p.getCaption());
            photos.add(x);
        }
        m.put("photos", photos);
        m.put("morePhotos", Math.max(0, v.getPhotos().size() - PDF_PHOTOS));
        Map<String, Object> vars = new HashMap<>();
        vars.put("vc", m);
        return vars;
    }

    /** Adds the move's cities when the report is not on an LR. */
    public void addMove(Map<String, Object> vars, Shifting s) {
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) vars.get("vc");
        if (m.get("route") == null && s != null) m.put("route", route(s.getShiftFromCity(), s.getShiftToCity()));
    }

    // ── Links ───────────────────────────────────────────────────────

    @Override
    public Set<String> types() {
        return Set.of(DocType.VEHICLE_CONDITION);
    }

    @Override
    public Map<Long, DocRef> find(String type, Integer companyId, Collection<Long> ids) {
        Map<Long, DocRef> out = new HashMap<>();
        for (VehicleCondition v : repository.findByCompanyIdAndReportIdIn(companyId, ids)) {
            out.put(v.getReportId(), new DocRef(DocType.VEHICLE_CONDITION, null, v.getReportId(), v.getUuid(), v.getReportNo(),
                    v.getInspectedAt() == null ? null : v.getInspectedAt().toLocalDate(), v.getStatus(), null, null));
        }
        return out;
    }

    @Override
    public Optional<Long> idOf(String type, Integer companyId, String uuid) {
        return repository.findByUuid(uuid).filter(v -> Objects.equals(v.getCompanyId(), companyId)).map(VehicleCondition::getReportId);
    }

    // ── Helpers ─────────────────────────────────────────────────────

    /** Checklist rows: every item sent, in the order sent; items not for this vehicle type are refused. */
    private void checks(VehicleCondition v, List<VehicleConditionData.Check> in) {
        if (in == null) return;
        Set<String> seen = new HashSet<>();
        int order = 0;
        for (VehicleConditionData.Check c : in) {
            if (c == null || !StringUtils.hasText(c.getItem())) continue;
            String item = c.getItem().trim();
            if (!options.isValid(OptionLists.VEHICLE_CHECKLIST_ITEM, item)) throw new IllegalArgumentException("Unknown checklist item " + item);
            if (!seen.add(item)) continue;
            String result = StringUtils.hasText(c.getResult()) ? c.getResult().trim() : options.defaultCode(OptionLists.VEHICLE_CHECK_RESULT);
            if (!options.isValid(OptionLists.VEHICLE_CHECK_RESULT, result)) throw new IllegalArgumentException("Unknown result " + result);
            String note = trim(c.getNote(), 300, "Note");
            if (options.meta(OptionLists.VEHICLE_CHECK_RESULT, result).path("needsNote").asBoolean(false) && note == null) {
                throw new IllegalArgumentException("Describe the damage to the " + options.labelOf(OptionLists.VEHICLE_CHECKLIST_ITEM, item).toLowerCase() + ".");
            }
            VehicleConditionCheck e = new VehicleConditionCheck();
            e.setSortOrder(++order);
            e.setItemCode(item);
            e.setResult(result);
            e.setNote(note);
            v.getChecks().add(e);
        }
    }

    private void marks(VehicleCondition v, List<VehicleConditionData.Mark> in) {
        if (in == null) return;
        if (in.size() > MAX_MARKS) throw new IllegalArgumentException("Mark at most " + MAX_MARKS + " damages.");
        int order = 0;
        for (VehicleConditionData.Mark k : in) {
            if (k == null) continue;
            if (k.getX() == null || k.getY() == null || !unit(k.getX()) || !unit(k.getY())) {
                throw new IllegalArgumentException("A damage mark is outside the drawing.");
            }
            VehicleConditionMark e = new VehicleConditionMark();
            e.setSortOrder(++order);
            e.setPosX(k.getX().setScale(4, RoundingMode.HALF_UP));
            e.setPosY(k.getY().setScale(4, RoundingMode.HALF_UP));
            e.setDamageType(code(OptionLists.VEHICLE_DAMAGE_TYPE, k.getDamageType(), "damage type"));
            e.setNote(trim(k.getNote(), 300, "Note"));
            v.getMarks().add(e);
        }
    }

    private static boolean unit(BigDecimal b) {
        return b.signum() >= 0 && b.compareTo(BigDecimal.ONE) <= 0;
    }

    private static String percent(BigDecimal b) {
        return b == null ? "0%" : b.multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
    }

    private String code(String list, String value, String what) {
        String c = StringUtils.hasText(value) ? value.trim() : options.defaultCode(list);
        if (c == null || !options.isValid(list, c)) throw new IllegalArgumentException("Choose the " + what + ".");
        return c;
    }

    private String diagram(String vehicleType) {
        return options.meta(OptionLists.MOVED_VEHICLE_TYPE, vehicleType).path("diagram").asText("CAR");
    }

    private static String route(String from, String to) {
        if (!StringUtils.hasText(from) && !StringUtils.hasText(to)) return null;
        return Objects.toString(from, "-") + " → " + Objects.toString(to, "-");
    }

    private LorryReceipt lr(LoggedInUser user, String uuid) {
        return lrs.findByUuidAndIsDeleteFalse(uuid)
                .filter(l -> Objects.equals(l.getCompanyId(), user.getCompanyId()))
                .orElseThrow(() -> new NoSuchElementException("LR not found"));
    }

    private VehicleCondition load(LoggedInUser user, String uuid) {
        return repository.findByUuid(uuid)
                .filter(v -> Objects.equals(v.getCompanyId(), user.getCompanyId()))
                .orElseThrow(() -> new NoSuchElementException("Vehicle condition report not found"));
    }

    VehicleConditionData toData(VehicleCondition v) {
        VehicleConditionData d = new VehicleConditionData();
        d.setUuid(v.getUuid());
        d.setReportNo(v.getReportNo());
        d.setShiftingId(v.getShiftingId());
        if (v.getLrId() != null) {
            lrs.findById(v.getLrId()).ifPresent(l -> {
                d.setLrUuid(l.getUuid());
                d.setLrNo(l.getLrNo());
            });
        }
        d.setInspectedAt(v.getInspectedAt());
        d.setStage(v.getStage());
        d.setStageLabel(options.labelOf(OptionLists.VEHICLE_REPORT_STAGE, v.getStage()));
        d.setVehicleType(v.getVehicleType());
        d.setVehicleTypeLabel(options.labelOf(OptionLists.MOVED_VEHICLE_TYPE, v.getVehicleType()));
        d.setDiagram(diagram(v.getVehicleType()));
        d.setMakeModel(v.getMakeModel());
        d.setRegistrationNo(v.getRegistrationNo());
        d.setColour(v.getColour());
        d.setChassisNo(v.getChassisNo());
        d.setOdometerKm(v.getOdometerKm());
        d.setFuelLevel(v.getFuelLevel());
        d.setFuelLevelLabel(v.getFuelLevel() == null ? null : options.labelOf(OptionLists.FUEL_LEVEL, v.getFuelLevel()));
        d.setKeysCount(v.getKeysCount());
        d.setPlace(v.getPlace());
        d.setRemarks(v.getRemarks());
        d.setCustomerName(v.getCustomerName());
        d.setCustomerPhone(v.getCustomerPhone());
        d.setCustomerSigned(StringUtils.hasText(v.getCustomerSignatureKey()));
        d.setStaffName(v.getStaffName());
        d.setStaffSigned(StringUtils.hasText(v.getStaffSignatureKey()));
        d.setStatus(v.getStatus());
        d.setCancelNote(v.getCancelNote());
        d.setCreatedAt(v.getCreatedAt());
        for (VehicleConditionCheck c : v.getChecks()) {
            VehicleConditionData.Check x = new VehicleConditionData.Check();
            x.setItem(c.getItemCode());
            x.setItemLabel(options.labelOf(OptionLists.VEHICLE_CHECKLIST_ITEM, c.getItemCode()));
            x.setResult(c.getResult());
            x.setResultLabel(options.labelOf(OptionLists.VEHICLE_CHECK_RESULT, c.getResult()));
            x.setNote(c.getNote());
            d.getChecks().add(x);
        }
        for (VehicleConditionMark k : v.getMarks()) {
            VehicleConditionData.Mark x = new VehicleConditionData.Mark();
            x.setX(k.getPosX());
            x.setY(k.getPosY());
            x.setDamageType(k.getDamageType());
            x.setDamageTypeLabel(options.labelOf(OptionLists.VEHICLE_DAMAGE_TYPE, k.getDamageType()));
            x.setNote(k.getNote());
            d.getMarks().add(x);
        }
        d.setPhotoCount(v.getPhotos().size());
        for (VehicleConditionPhoto p : v.getPhotos()) d.getPhotoCaptions().add(p.getCaption());
        return d;
    }
}
