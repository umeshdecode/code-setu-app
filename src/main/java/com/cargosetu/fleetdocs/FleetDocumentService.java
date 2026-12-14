package com.cargosetu.fleetdocs;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.model.Driver;
import com.cargosetu.model.OptionItem;
import com.cargosetu.model.Vehicle;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.repo.VehicleRepository;
import com.cargosetu.service.OptionListService;
import com.cargosetu.service.S3StorageService;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * Fleet documents and the expiry sheet (Phase G6). Each vehicle paper (FLEET_DOC_TYPE) is saved with
 * its validity; the sheet lists every paper with the days left, papers marked {@code required} that
 * were never added as MISSING, and driver licences from the driver form.
 */
@Service
@Slf4j
public class FleetDocumentService {

    static final String STORAGE = "TRIP_DOCUMENTS";
    static final int DEFAULT_WARN_DAYS = 30;
    public static final String EXPIRED = "EXPIRED";
    public static final String DUE_SOON = "DUE_SOON";
    public static final String VALID = "VALID";
    public static final String NO_EXPIRY = "NO_EXPIRY";
    public static final String MISSING = "MISSING";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");

    private final FleetDocumentRepository repository;
    private final VehicleRepository vehicles;
    private final DriverRepository drivers;
    private final OptionListService options;
    private final S3StorageService storage;

    public FleetDocumentService(FleetDocumentRepository repository, VehicleRepository vehicles, DriverRepository drivers,
                                OptionListService options, S3StorageService storage) {
        this.repository = repository;
        this.vehicles = vehicles;
        this.drivers = drivers;
        this.options = options;
        this.storage = storage;
    }

    /** Papers of one vehicle, or of the whole fleet. */
    @Transactional(readOnly = true)
    public List<FleetDocumentData> list(LoggedInUser user, Long vehicleId) {
        Integer companyId = user.getCompanyId();
        Map<Long, Vehicle> fleet = fleet(companyId);
        List<FleetDocument> docs = vehicleId == null ? repository.findByCompanyIdAndDeletedFalseOrderByValidTillAsc(companyId)
                : repository.findByCompanyIdAndVehicleIdAndDeletedFalseOrderByValidTillAsc(companyId, vehicle(companyId, vehicleId).getId());
        LocalDate today = LocalDate.now();
        return docs.stream().map(d -> toData(d, fleet.get(d.getVehicleId()), today)).toList();
    }

    @Transactional(readOnly = true)
    public FleetDocumentData get(LoggedInUser user, String uuid) {
        FleetDocument d = load(user, uuid);
        return toData(d, vehicles.findById(d.getVehicleId()).orElse(null), LocalDate.now());
    }

    @Transactional
    public FleetDocumentData create(LoggedInUser user, FleetDocumentData in, MultipartFile file) {
        if (in == null) throw new IllegalArgumentException("Enter the document.");
        Vehicle v = vehicle(user.getCompanyId(), in.getVehicleId());
        FleetDocument d = new FleetDocument();
        d.setUuid(UUID.randomUUID().toString());
        d.setCompanyId(user.getCompanyId());
        d.setVehicleId(v.getId());
        d.setCreatedBy(user.getStaffId());
        d.setCreatedAt(LocalDateTime.now());
        apply(d, in);
        upload(d, file);
        d.setUpdatedAt(LocalDateTime.now());
        repository.save(d);
        return toData(d, v, LocalDate.now());
    }

    /** Renewal or correction. A new file replaces the old one; no file keeps it. */
    @Transactional
    public FleetDocumentData update(LoggedInUser user, String uuid, FleetDocumentData in, MultipartFile file) {
        if (in == null) throw new IllegalArgumentException("Enter the document.");
        FleetDocument d = load(user, uuid);
        if (in.getVehicleId() != null && !in.getVehicleId().equals(d.getVehicleId())) {
            d.setVehicleId(vehicle(user.getCompanyId(), in.getVehicleId()).getId());
        }
        apply(d, in);
        upload(d, file);
        d.setUpdatedAt(LocalDateTime.now());
        repository.save(d);
        return toData(d, vehicles.findById(d.getVehicleId()).orElse(null), LocalDate.now());
    }

    @Transactional
    public void delete(LoggedInUser user, String uuid) {
        FleetDocument d = load(user, uuid);
        d.setDeleted(true);
        d.setUpdatedAt(LocalDateTime.now());
        repository.save(d);
    }

    @Transactional(readOnly = true)
    public FileBytes file(LoggedInUser user, String uuid) {
        FleetDocument d = load(user, uuid);
        if (!StringUtils.hasText(d.getFileKey())) throw new NoSuchElementException("No file for this document");
        return new FileBytes(storage.downloadFile(d.getFileKey(), STORAGE), d.getFileType());
    }

    public record FileBytes(byte[] bytes, String contentType) {
    }

    /**
     * Every paper of the fleet with its state, soonest expiry first. {@code withinDays} > 0 keeps only
     * expired, missing and due within that many days; 0 or null keeps everything.
     */
    @Transactional(readOnly = true)
    public FleetDocumentData.Sheet expirySheet(LoggedInUser user, Integer withinDays, Long vehicleId) {
        Integer companyId = user.getCompanyId();
        LocalDate today = LocalDate.now();
        int within = withinDays == null ? 0 : Math.max(0, Math.min(withinDays, 3650));
        Map<Long, Vehicle> fleet = fleet(companyId);
        if (vehicleId != null) {
            Vehicle only = vehicle(companyId, vehicleId);
            fleet = Map.of(only.getId(), only);
        }
        List<OptionItem> types = options.list(OptionLists.FLEET_DOC_TYPE);
        Map<Long, Map<String, FleetDocument>> latest = new HashMap<>();
        for (FleetDocument d : repository.findByCompanyIdAndDeletedFalseOrderByValidTillAsc(companyId)) {
            if (!fleet.containsKey(d.getVehicleId())) continue;
            latest.computeIfAbsent(d.getVehicleId(), k -> new HashMap<>()).merge(d.getDocType(), d,
                    (a, b) -> later(a.getValidTill(), b.getValidTill()) ? a : b);
        }
        List<FleetDocumentData.Row> rows = new ArrayList<>();
        for (Vehicle v : fleet.values()) {
            Map<String, FleetDocument> mine = latest.getOrDefault(v.getId(), Map.of());
            for (OptionItem t : types) {
                JsonNode meta = OptionListService.parseMeta(t);
                if (meta.path("driver").asBoolean(false)) continue;
                FleetDocumentData.Row r = new FleetDocumentData.Row();
                r.setKind("VEHICLE");
                r.setVehicleId(v.getId());
                r.setVehicleNo(vehicleNo(v));
                r.setDocType(t.getCode());
                r.setDocTypeLabel(t.getLabel());
                FleetDocument d = mine.get(t.getCode());
                if (d != null) {
                    r.setUuid(d.getUuid());
                    r.setDocNo(d.getDocNo());
                    r.setValidTill(d.getValidTill());
                    r.setSource("RECORD");
                } else {
                    LocalDate fromVehicle = vehicleDate(v, meta.path("vehicleField").asText(""));
                    if (fromVehicle != null) {
                        r.setValidTill(fromVehicle);
                        r.setSource("VEHICLE");
                    } else if (!meta.path("required").asBoolean(false)) {
                        continue;
                    }
                }
                state(r, r.getSource() == null ? null : r.getValidTill(), r.getSource() == null, meta, today);
                rows.add(r);
            }
        }
        OptionItem licence = types.stream().filter(t -> OptionListService.parseMeta(t).path("driver").asBoolean(false)).findFirst().orElse(null);
        if (licence != null && vehicleId == null) {
            JsonNode meta = OptionListService.parseMeta(licence);
            for (Driver dr : drivers.findByCompanyIdOrderByIdDesc(companyId)) {
                if (dr.getStatus() != null && dr.getStatus().toUpperCase(Locale.ROOT).startsWith("INACTIVE")) continue;
                FleetDocumentData.Row r = new FleetDocumentData.Row();
                r.setKind("DRIVER");
                r.setDriverId(dr.getId());
                r.setDriverName(dr.getName());
                r.setDocType(licence.getCode());
                r.setDocTypeLabel(licence.getLabel());
                r.setDocNo(dr.getLicenseNumber());
                r.setValidTill(dr.getLicenseExpiryDate());
                r.setSource("DRIVER");
                state(r, dr.getLicenseExpiryDate(), false, meta, today);
                rows.add(r);
            }
        }
        FleetDocumentData.Sheet sheet = new FleetDocumentData.Sheet();
        sheet.setAsOn(today);
        sheet.setWithinDays(within);
        for (FleetDocumentData.Row r : rows) {
            switch (r.getState()) {
                case EXPIRED -> sheet.setExpired(sheet.getExpired() + 1);
                case DUE_SOON -> sheet.setDueSoon(sheet.getDueSoon() + 1);
                case MISSING -> sheet.setMissing(sheet.getMissing() + 1);
                default -> sheet.setValid(sheet.getValid() + 1);
            }
        }
        rows.stream()
                .filter(r -> within == 0 || EXPIRED.equals(r.getState()) || MISSING.equals(r.getState())
                        || (r.getDaysLeft() != null && r.getDaysLeft() <= within))
                .sorted(Comparator.comparing((FleetDocumentData.Row r) -> rank(r.getState()))
                        .thenComparing(r -> r.getDaysLeft() == null ? Long.MAX_VALUE : r.getDaysLeft())
                        .thenComparing(r -> r.getVehicleNo() != null ? r.getVehicleNo() : (r.getDriverName() == null ? "" : r.getDriverName())))
                .forEach(sheet.getRows()::add);
        return sheet;
    }

    /** Variables for templates/documents/fleet-expiry.html. */
    @Transactional(readOnly = true)
    public Map<String, Object> templateVariables(FleetDocumentData.Sheet s) {
        Map<String, Object> m = new HashMap<>();
        m.put("asOn", s.getAsOn().format(DATE));
        m.put("withinDays", s.getWithinDays());
        m.put("expired", s.getExpired());
        m.put("dueSoon", s.getDueSoon());
        m.put("missing", s.getMissing());
        m.put("valid", s.getValid());
        List<Map<String, Object>> rows = new ArrayList<>();
        int n = 0;
        for (FleetDocumentData.Row r : s.getRows()) {
            Map<String, Object> x = new HashMap<>();
            x.put("serial", ++n);
            x.put("who", "DRIVER".equals(r.getKind()) ? r.getDriverName() : r.getVehicleNo());
            x.put("driver", "DRIVER".equals(r.getKind()));
            x.put("docType", r.getDocTypeLabel());
            x.put("docNo", r.getDocNo());
            x.put("validTill", r.getValidTill() == null ? null : r.getValidTill().format(DATE));
            x.put("daysLeft", r.getDaysLeft());
            x.put("state", r.getStateLabel());
            x.put("stateCode", r.getState());
            x.put("color", r.getStateColor());
            rows.add(x);
        }
        m.put("rows", rows);
        Map<String, Object> vars = new HashMap<>();
        vars.put("sheet", m);
        return vars;
    }

    // ── Helpers ─────────────────────────────────────────────────────

    private void apply(FleetDocument d, FleetDocumentData in) {
        String type = StringUtils.hasText(in.getDocType()) ? in.getDocType().trim() : null;
        if (type == null || !options.isValid(OptionLists.FLEET_DOC_TYPE, type)
                || options.meta(OptionLists.FLEET_DOC_TYPE, type).path("driver").asBoolean(false)) {
            throw new IllegalArgumentException("Choose the document type.");
        }
        JsonNode meta = options.meta(OptionLists.FLEET_DOC_TYPE, type);
        if (meta.path("expires").asBoolean(true) && in.getValidTill() == null) {
            throw new IllegalArgumentException("Enter the valid till date.");
        }
        if (in.getIssuedOn() != null && in.getValidTill() != null && in.getValidTill().isBefore(in.getIssuedOn())) {
            throw new IllegalArgumentException("Valid till can't be before the issue date.");
        }
        if (in.getAmount() != null && in.getAmount().signum() < 0) throw new IllegalArgumentException("Amount can't be negative.");
        d.setDocType(type);
        d.setDocNo(trim(in.getDocNo(), 60, "Document number"));
        d.setIssuer(trim(in.getIssuer(), 150, "Issued by"));
        d.setIssuedOn(in.getIssuedOn());
        d.setValidTill(in.getValidTill());
        d.setAmount(in.getAmount());
        d.setRemarks(trim(in.getRemarks(), 500, "Remarks"));
    }

    private void upload(FleetDocument d, MultipartFile f) {
        if (f == null || f.isEmpty()) return;
        String type = f.getContentType();
        if (type == null || !(type.startsWith("image/") || type.equals("application/pdf"))) {
            throw new IllegalArgumentException("Attach a photo or a PDF of the document.");
        }
        if (f.getSize() > 8L * 1024 * 1024) throw new IllegalArgumentException("The file must be under 8 MB.");
        try {
            d.setFileKey(storage.uploadFile(f, STORAGE, "fleet-docs/" + d.getCompanyId() + "/" + d.getVehicleId() + "/").getS3Key());
            d.setFileType(type);
        } catch (Exception e) {
            log.error("Fleet document upload failed: {}", e.getMessage(), e);
            throw new IllegalStateException("Could not save the file. Please try again.");
        }
    }

    private void state(FleetDocumentData.Row r, LocalDate validTill, boolean missing, JsonNode meta, LocalDate today) {
        String state;
        Long days = null;
        if (missing) {
            state = MISSING;
        } else if (validTill == null) {
            state = meta.path("expires").asBoolean(true) ? MISSING : NO_EXPIRY;
        } else {
            days = ChronoUnit.DAYS.between(today, validTill);
            int warn = meta.path("warnDays").asInt(DEFAULT_WARN_DAYS);
            state = days < 0 ? EXPIRED : days <= warn ? DUE_SOON : VALID;
        }
        r.setDaysLeft(days);
        r.setState(state);
        r.setStateLabel(options.labelOf(OptionLists.FLEET_DOC_STATE, state));
        r.setStateColor(options.meta(OptionLists.FLEET_DOC_STATE, state).path("color").asText(null));
    }

    private static int rank(String state) {
        return switch (state) {
            case EXPIRED -> 0;
            case MISSING -> 1;
            case DUE_SOON -> 2;
            case VALID -> 3;
            default -> 4;
        };
    }

    private static boolean later(LocalDate a, LocalDate b) {
        if (a == null) return false;
        if (b == null) return true;
        return a.isAfter(b);
    }

    private static LocalDate vehicleDate(Vehicle v, String field) {
        return switch (field) {
            case "insurance" -> v.getInsuranceExpiryDate();
            case "pollution" -> v.getPollutionExpiryDate();
            default -> null;
        };
    }

    static String vehicleNo(Vehicle v) {
        if (v == null) return null;
        return StringUtils.hasText(v.getVehicleNo()) ? v.getVehicleNo() : v.getRegistrationNumber();
    }

    private Map<Long, Vehicle> fleet(Integer companyId) {
        Map<Long, Vehicle> out = new LinkedHashMap<>();
        vehicles.findByCompanyIdOrderByIdDesc(companyId).forEach(v -> out.put(v.getId(), v));
        return out;
    }

    private Vehicle vehicle(Integer companyId, Long vehicleId) {
        if (vehicleId == null) throw new IllegalArgumentException("Choose the vehicle.");
        return vehicles.findById(vehicleId).filter(v -> Objects.equals(v.getCompanyId(), companyId))
                .orElseThrow(() -> new NoSuchElementException("Vehicle not found"));
    }

    private FleetDocument load(LoggedInUser user, String uuid) {
        return repository.findByUuidAndDeletedFalse(uuid)
                .filter(d -> Objects.equals(d.getCompanyId(), user.getCompanyId()))
                .orElseThrow(() -> new NoSuchElementException("Document not found"));
    }

    private static String trim(String s, int max, String what) {
        if (!StringUtils.hasText(s)) return null;
        String t = s.trim();
        if (t.length() > max) throw new IllegalArgumentException(what + " is too long (max " + max + " characters).");
        return t;
    }

    FleetDocumentData toData(FleetDocument d, Vehicle v, LocalDate today) {
        FleetDocumentData x = new FleetDocumentData();
        x.setUuid(d.getUuid());
        x.setVehicleId(d.getVehicleId());
        x.setVehicleNo(vehicleNo(v));
        x.setDocType(d.getDocType());
        x.setDocTypeLabel(options.labelOf(OptionLists.FLEET_DOC_TYPE, d.getDocType()));
        x.setDocNo(d.getDocNo());
        x.setIssuer(d.getIssuer());
        x.setIssuedOn(d.getIssuedOn());
        x.setValidTill(d.getValidTill());
        x.setAmount(d.getAmount());
        x.setRemarks(d.getRemarks());
        x.setHasFile(StringUtils.hasText(d.getFileKey()));
        x.setFileType(d.getFileType());
        x.setUpdatedAt(d.getUpdatedAt());
        FleetDocumentData.Row r = new FleetDocumentData.Row();
        state(r, d.getValidTill(), false, options.meta(OptionLists.FLEET_DOC_TYPE, d.getDocType()), today);
        x.setState(r.getState());
        x.setStateLabel(r.getStateLabel());
        x.setStateColor(r.getStateColor());
        x.setDaysLeft(r.getDaysLeft());
        return x;
    }

}
