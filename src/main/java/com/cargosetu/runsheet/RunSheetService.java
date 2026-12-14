package com.cargosetu.runsheet;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.links.DocRef;
import com.cargosetu.links.DocRefResolver;
import com.cargosetu.links.DocType;
import com.cargosetu.links.DocumentLinkService;
import com.cargosetu.lr.dto.PodData;
import com.cargosetu.lr.entity.LorryReceipt;
import com.cargosetu.lr.entity.LrParty;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.lr.service.LrService;
import com.cargosetu.lr.service.LrStatus;
import com.cargosetu.model.Driver;
import com.cargosetu.model.Vehicle;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.repo.VehicleRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.JsonNode;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Delivery run sheet (Phase G6). Booked or in-transit LRs go on one vehicle for local delivery;
 * the driver reports each stop (RUN_SHEET_RESULT) and the cash collected; closing the sheet can
 * record delivery on the LRs that were delivered.
 */
@Service
public class RunSheetService implements DocRefResolver {

    static final String DOC_TYPE = "RUN_SHEET";
    static final String PENDING = "PENDING";
    static final int MAX_STOPS = 80;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");

    private final RunSheetRepository repository;
    private final LorryReceiptRepository lrs;
    private final VehicleRepository vehicles;
    private final DriverRepository drivers;
    private final OptionListService options;
    private final DocumentNumberService numbers;
    private final DocumentLinkService links;
    private final ObjectProvider<LrService> lrService;

    public RunSheetService(RunSheetRepository repository, LorryReceiptRepository lrs, VehicleRepository vehicles, DriverRepository drivers,
                           OptionListService options, DocumentNumberService numbers, DocumentLinkService links,
                           ObjectProvider<LrService> lrService) {
        this.repository = repository;
        this.lrs = lrs;
        this.vehicles = vehicles;
        this.drivers = drivers;
        this.options = options;
        this.numbers = numbers;
        this.links = links;
        this.lrService = lrService;
    }

    @Transactional(readOnly = true)
    public Page<RunSheetData> list(LoggedInUser user, String status, String q, LocalDate from, LocalDate to, int page, int size) {
        Integer companyId = user.getCompanyId();
        Specification<RunSheet> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("companyId"), companyId));
            p.add(StringUtils.hasText(status) ? root.get("status").in(Arrays.asList(status.split(",")))
                    : cb.notEqual(root.get("status"), RunSheet.CANCELLED));
            if (from != null) p.add(cb.greaterThanOrEqualTo(root.get("runDate"), from));
            if (to != null) p.add(cb.lessThanOrEqualTo(root.get("runDate"), to));
            if (StringUtils.hasText(q)) {
                String like = "%" + q.trim().toLowerCase() + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("runSheetNo")), like), cb.like(cb.lower(root.get("vehicleNo")), like),
                        cb.like(cb.lower(root.get("driverName")), like), cb.like(cb.lower(root.get("area")), like)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        return repository.findAll(spec, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.DESC, "runDate", "runSheetId"))).map(this::toData);
    }

    /** LRs that can go on a new run sheet: booked or in transit, not on another open sheet. */
    @Transactional(readOnly = true)
    public List<RunSheetData.Candidate> candidates(LoggedInUser user, String q) {
        Integer companyId = user.getCompanyId();
        Set<Long> busy = new HashSet<>(repository.openLrIds(companyId));
        Specification<LorryReceipt> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("companyId"), companyId));
            p.add(cb.isFalse(root.get("isDelete")));
            p.add(root.get("status").in(LrStatus.BOOKED, LrStatus.IN_TRANSIT));
            if (StringUtils.hasText(q)) {
                String like = "%" + q.trim().toLowerCase() + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("lrNo")), like), cb.like(cb.lower(root.get("toCity")), like),
                        cb.like(cb.lower(root.get("consignee").get("name")), like), cb.like(cb.lower(root.get("vehicleNo")), like)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        List<RunSheetData.Candidate> out = new ArrayList<>();
        for (LorryReceipt lr : lrs.findAll(spec, PageRequest.of(0, 200, Sort.by(Sort.Direction.DESC, "lrDate", "lrId")))) {
            if (busy.contains(lr.getLrId())) continue;
            RunSheetData.Candidate c = new RunSheetData.Candidate();
            c.setLrUuid(lr.getUuid());
            c.setLrNo(lr.getLrNo());
            c.setLrDate(lr.getLrDate());
            c.setStatus(lr.getStatus());
            c.setConsigneeName(lr.getConsignee() == null ? null : lr.getConsignee().getName());
            c.setToCity(lr.getToCity());
            c.setAddress(address(lr.getConsignee(), lr.getToCity()));
            c.setPackages(lr.getTotalPackages());
            c.setToCollect(toCollect(lr));
            c.setVehicleNo(lr.getVehicleNo());
            out.add(c);
        }
        return out;
    }

    @Transactional(readOnly = true)
    public RunSheetData get(LoggedInUser user, String uuid) {
        return toData(load(user, uuid));
    }

    @Transactional(readOnly = true)
    public RunSheet entity(LoggedInUser user, String uuid) {
        return load(user, uuid);
    }

    @Transactional
    public RunSheetData create(LoggedInUser user, RunSheetData d) {
        if (d == null) throw new IllegalArgumentException("Enter the run sheet.");
        Integer companyId = user.getCompanyId();
        List<String> uuids = d.getLrUuids() == null ? List.of() : d.getLrUuids().stream().filter(StringUtils::hasText).distinct().toList();
        if (uuids.isEmpty()) throw new IllegalArgumentException("Add at least one LR to the run sheet.");
        if (uuids.size() > MAX_STOPS) throw new IllegalArgumentException("A run sheet can have at most " + MAX_STOPS + " LRs.");
        RunSheet r = new RunSheet();
        r.setUuid(UUID.randomUUID().toString());
        r.setCompanyId(companyId);
        r.setRunDate(d.getRunDate() != null ? d.getRunDate() : LocalDate.now());
        crew(r, d, companyId);
        r.setArea(trim(d.getArea(), 150, "Area"));
        r.setStartKm(km(d.getStartKm()));
        r.setRemarks(trim(d.getRemarks(), 1000, "Remarks"));
        Set<Long> busy = new HashSet<>(repository.openLrIds(companyId));
        int order = 0;
        for (String id : uuids) {
            LorryReceipt lr = lrs.findByUuidAndIsDeleteFalse(id).filter(l -> Objects.equals(l.getCompanyId(), companyId))
                    .orElseThrow(() -> new NoSuchElementException("LR not found"));
            if (!LrStatus.BOOKED.equals(lr.getStatus()) && !LrStatus.IN_TRANSIT.equals(lr.getStatus())) {
                throw new IllegalArgumentException("LR " + lr.getLrNo() + " is not booked or in transit.");
            }
            if (busy.contains(lr.getLrId())) throw new IllegalArgumentException("LR " + lr.getLrNo() + " is already on an open run sheet.");
            RunSheetStop s = new RunSheetStop();
            s.setSortOrder(++order);
            s.setLrId(lr.getLrId());
            s.setLrNo(lr.getLrNo());
            s.setConsigneeName(lr.getConsignee() == null ? null : lr.getConsignee().getName());
            s.setConsigneePhone(lr.getConsignee() == null ? null : lr.getConsignee().getPhone());
            s.setAddress(cut(address(lr.getConsignee(), lr.getToCity()), 500));
            s.setPackages(lr.getTotalPackages());
            s.setWeight(lr.getTotalActualWeight());
            s.setToCollect(toCollect(lr));
            s.setResult(PENDING);
            r.getStops().add(s);
        }
        if (!StringUtils.hasText(r.getVehicleNo())) {
            r.setVehicleNo(lrs.findByUuidAndIsDeleteFalse(uuids.get(0)).map(LorryReceipt::getVehicleNo).orElse(null));
        }
        r.setStatus(RunSheet.OPEN);
        r.setCreatedBy(user.getStaffId());
        r.setCreatedAt(LocalDateTime.now());
        r.setUpdatedAt(LocalDateTime.now());
        r.setRunSheetNo(numbers.nextNumber(companyId, DOC_TYPE));
        repository.save(r);
        for (RunSheetStop s : r.getStops()) links.link(companyId, DocType.LR, s.getLrId(), DocType.RUN_SHEET, r.getRunSheetId());
        return toData(r);
    }

    /** Saves what happened at the stops (any subset), while the sheet is open. */
    @Transactional
    public RunSheetData report(LoggedInUser user, String uuid, List<RunSheetData.StopReport> reports) {
        RunSheet r = load(user, uuid);
        requireOpen(r);
        if (reports == null || reports.isEmpty()) throw new IllegalArgumentException("Enter at least one stop.");
        Map<Long, RunSheetStop> byId = new HashMap<>();
        r.getStops().forEach(s -> byId.put(s.getStopId(), s));
        for (RunSheetData.StopReport x : reports) {
            if (x == null) continue;
            RunSheetStop s = byId.get(x.getStopId());
            if (s == null) throw new NoSuchElementException("Stop not found");
            String result = StringUtils.hasText(x.getResult()) ? x.getResult().trim() : PENDING;
            if (!options.isValid(OptionLists.RUN_SHEET_RESULT, result)) throw new IllegalArgumentException("Choose what happened at " + s.getLrNo() + ".");
            JsonNode meta = options.meta(OptionLists.RUN_SHEET_RESULT, result);
            String note = trim(x.getNote(), 300, "Note");
            if (meta.path("needsNote").asBoolean(false) && note == null) {
                throw new IllegalArgumentException("Add a note for " + s.getLrNo() + ".");
            }
            BigDecimal collected = x.getCollected() == null ? BigDecimal.ZERO : x.getCollected();
            if (collected.signum() < 0) throw new IllegalArgumentException("Cash collected can't be negative.");
            s.setResult(result);
            s.setCollected(collected);
            s.setReceivedBy(trim(x.getReceivedBy(), 150, "Received by"));
            s.setNote(note);
            s.setReportedAt(PENDING.equals(result) ? null : LocalDateTime.now());
        }
        r.setUpdatedAt(LocalDateTime.now());
        repository.save(r);
        return toData(r);
    }

    /**
     * Closes the sheet once every stop has a result. Delivered stops (RUN_SHEET_RESULT meta
     * {@code delivered}) record the LR's proof of delivery unless {@code markLrsDelivered} is false.
     */
    @Transactional
    public RunSheetData close(LoggedInUser user, String uuid, RunSheetData.CloseRequest body) {
        RunSheet r = load(user, uuid);
        requireOpen(r);
        for (RunSheetStop s : r.getStops()) {
            if (!StringUtils.hasText(s.getResult()) || PENDING.equals(s.getResult())) {
                throw new IllegalArgumentException("Report every stop before closing. " + s.getLrNo() + " is still pending.");
            }
        }
        Integer endKm = body == null ? null : km(body.getEndKm());
        if (endKm != null && r.getStartKm() != null && endKm < r.getStartKm()) {
            throw new IllegalArgumentException("End km can't be less than start km.");
        }
        if (endKm != null) r.setEndKm(endKm);
        boolean markDelivered = body == null || body.getMarkLrsDelivered() == null || body.getMarkLrsDelivered();
        if (markDelivered) {
            LrService lrSvc = lrService.getObject();
            Map<Long, LorryReceipt> byId = new HashMap<>();
            lrs.findByLrIdIn(r.getStops().stream().map(RunSheetStop::getLrId).toList()).forEach(l -> byId.put(l.getLrId(), l));
            for (RunSheetStop s : r.getStops()) {
                JsonNode meta = options.meta(OptionLists.RUN_SHEET_RESULT, s.getResult());
                LorryReceipt lr = byId.get(s.getLrId());
                if (!meta.path("delivered").asBoolean(false) || lr == null || LrStatus.DELIVERED.equals(lr.getStatus())
                        || LrStatus.CANCELLED.equals(lr.getStatus())) continue;
                PodData pod = new PodData();
                pod.setReceivedBy(StringUtils.hasText(s.getReceivedBy()) ? s.getReceivedBy()
                        : (s.getConsigneeName() != null ? s.getConsigneeName() : "Consignee"));
                pod.setCondition(meta.path("podCondition").asText(null));
                pod.setRemarks(s.getNote());
                pod.setDeliveredAt(s.getReportedAt());
                lrSvc.recordPod(user, lr.getUuid(), pod, null, null);
            }
        }
        r.setStatus(RunSheet.CLOSED);
        r.setClosedAt(LocalDateTime.now());
        r.setUpdatedAt(LocalDateTime.now());
        repository.save(r);
        return toData(r);
    }

    @Transactional
    public RunSheetData cancel(LoggedInUser user, String uuid, String note) {
        RunSheet r = load(user, uuid);
        if (!RunSheet.OPEN.equals(r.getStatus())) throw new IllegalArgumentException("Only an open run sheet can be cancelled.");
        r.setStatus(RunSheet.CANCELLED);
        r.setCancelNote(trim(note, 500, "Note"));
        r.setUpdatedAt(LocalDateTime.now());
        repository.save(r);
        return toData(r);
    }

    // ── PDF ─────────────────────────────────────────────────────────

    /** Variables for templates/documents/run-sheet.html. */
    @Transactional(readOnly = true)
    public Map<String, Object> templateVariables(RunSheet r) {
        RunSheetData d = toData(r);
        Map<String, Object> m = new HashMap<>();
        m.put("runSheetNo", r.getRunSheetNo());
        m.put("date", r.getRunDate() == null ? null : r.getRunDate().format(DATE));
        m.put("vehicleNo", r.getVehicleNo());
        m.put("driverName", r.getDriverName());
        m.put("driverPhone", r.getDriverPhone());
        m.put("area", r.getArea());
        m.put("startKm", r.getStartKm());
        m.put("endKm", r.getEndKm());
        m.put("remarks", r.getRemarks());
        m.put("closed", RunSheet.CLOSED.equals(r.getStatus()));
        List<Map<String, Object>> stops = new ArrayList<>();
        int n = 0;
        for (RunSheetData.Stop s : d.getStops()) {
            Map<String, Object> x = new HashMap<>();
            x.put("serial", ++n);
            x.put("lrNo", s.getLrNo());
            x.put("consignee", s.getConsigneeName());
            x.put("phone", s.getConsigneePhone());
            x.put("address", s.getAddress());
            x.put("packages", s.getPackages());
            x.put("toCollect", s.getToCollect());
            x.put("result", PENDING.equals(s.getResult()) ? null : s.getResultLabel());
            x.put("resultColor", s.getResultColor());
            x.put("collected", s.getCollected() == null || s.getCollected().signum() == 0 ? null : s.getCollected());
            x.put("receivedBy", s.getReceivedBy());
            x.put("note", s.getNote());
            stops.add(x);
        }
        m.put("stops", stops);
        m.put("totalPackages", d.getTotalPackages());
        m.put("totalToCollect", d.getTotalToCollect());
        m.put("totalCollected", d.getTotalCollected());
        m.put("delivered", d.getDelivered());
        m.put("stopCount", d.getStops().size());
        Map<String, Object> vars = new HashMap<>();
        vars.put("run", m);
        return vars;
    }

    // ── Links ───────────────────────────────────────────────────────

    @Override
    public Set<String> types() {
        return Set.of(DocType.RUN_SHEET);
    }

    @Override
    public Map<Long, DocRef> find(String type, Integer companyId, Collection<Long> ids) {
        Map<Long, DocRef> out = new HashMap<>();
        for (RunSheet r : repository.findByCompanyIdAndRunSheetIdIn(companyId, ids)) {
            out.put(r.getRunSheetId(), new DocRef(DocType.RUN_SHEET, null, r.getRunSheetId(), r.getUuid(), r.getRunSheetNo(), r.getRunDate(),
                    r.getStatus(), null, null));
        }
        return out;
    }

    @Override
    public Optional<Long> idOf(String type, Integer companyId, String uuid) {
        return repository.findByUuid(uuid).filter(r -> Objects.equals(r.getCompanyId(), companyId)).map(RunSheet::getRunSheetId);
    }

    // ── Helpers ─────────────────────────────────────────────────────

    /** To-Pay freight still due on an LR; zero for Paid and To-Be-Billed. */
    static BigDecimal toCollect(LorryReceipt lr) {
        if (!"TO_PAY".equals(lr.getPaymentTerm())) return BigDecimal.ZERO;
        BigDecimal total = lr.getFreightTotal() == null ? BigDecimal.ZERO : lr.getFreightTotal();
        BigDecimal adv = lr.getAdvanceReceived() == null ? BigDecimal.ZERO : lr.getAdvanceReceived();
        BigDecimal due = total.subtract(adv);
        return due.signum() < 0 ? BigDecimal.ZERO : due;
    }

    private static String address(LrParty p, String city) {
        if (p == null) return city;
        StringBuilder sb = new StringBuilder();
        if (StringUtils.hasText(p.getAddress())) sb.append(p.getAddress().trim());
        String c = StringUtils.hasText(p.getCity()) ? p.getCity() : city;
        if (StringUtils.hasText(c) && (sb.isEmpty() || !sb.toString().toLowerCase().contains(c.toLowerCase()))) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(c.trim());
        }
        if (StringUtils.hasText(p.getPincode())) sb.append(" ").append(p.getPincode().trim());
        return sb.isEmpty() ? null : sb.toString();
    }

    private void crew(RunSheet r, RunSheetData d, Integer companyId) {
        if (d.getVehicleId() != null) {
            Vehicle v = vehicles.findById(d.getVehicleId()).filter(x -> Objects.equals(x.getCompanyId(), companyId))
                    .orElseThrow(() -> new NoSuchElementException("Vehicle not found"));
            r.setVehicleId(v.getId());
            r.setVehicleNo(StringUtils.hasText(v.getVehicleNo()) ? v.getVehicleNo() : v.getRegistrationNumber());
        }
        String typed = trim(d.getVehicleNo(), 20, "Vehicle number");
        if (typed != null) r.setVehicleNo(typed.toUpperCase(Locale.ROOT));
        if (d.getDriverId() != null) {
            Driver dr = drivers.findById(d.getDriverId()).filter(x -> Objects.equals(x.getCompanyId(), companyId))
                    .orElseThrow(() -> new NoSuchElementException("Driver not found"));
            r.setDriverId(dr.getId());
            r.setDriverName(dr.getName());
            r.setDriverPhone(dr.getPhoneNumber());
        }
        String name = trim(d.getDriverName(), 150, "Driver name");
        if (name != null) r.setDriverName(name);
        String phone = trim(d.getDriverPhone(), 20, "Driver phone");
        if (phone != null) r.setDriverPhone(phone);
    }

    private static Integer km(Integer km) {
        if (km == null) return null;
        if (km < 0 || km > 9_999_999) throw new IllegalArgumentException("Check the km reading.");
        return km;
    }

    private static void requireOpen(RunSheet r) {
        if (!RunSheet.OPEN.equals(r.getStatus())) throw new IllegalArgumentException("This run sheet is not open.");
    }

    private RunSheet load(LoggedInUser user, String uuid) {
        return repository.findByUuid(uuid)
                .filter(r -> Objects.equals(r.getCompanyId(), user.getCompanyId()))
                .orElseThrow(() -> new NoSuchElementException("Run sheet not found"));
    }

    static String trim(String s, int max, String what) {
        if (!StringUtils.hasText(s)) return null;
        String t = s.trim();
        if (t.length() > max) throw new IllegalArgumentException(what + " is too long (max " + max + " characters).");
        return t;
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    RunSheetData toData(RunSheet r) {
        RunSheetData d = new RunSheetData();
        d.setUuid(r.getUuid());
        d.setRunSheetNo(r.getRunSheetNo());
        d.setRunDate(r.getRunDate());
        d.setVehicleId(r.getVehicleId());
        d.setVehicleNo(r.getVehicleNo());
        d.setDriverId(r.getDriverId());
        d.setDriverName(r.getDriverName());
        d.setDriverPhone(r.getDriverPhone());
        d.setArea(r.getArea());
        d.setStartKm(r.getStartKm());
        d.setEndKm(r.getEndKm());
        d.setRemarks(r.getRemarks());
        d.setStatus(r.getStatus());
        d.setCancelNote(r.getCancelNote());
        d.setClosedAt(r.getClosedAt());
        d.setCreatedAt(r.getCreatedAt());
        Map<Long, String> lrUuids = new HashMap<>();
        if (!r.getStops().isEmpty()) {
            lrs.findByLrIdIn(r.getStops().stream().map(RunSheetStop::getLrId).toList()).forEach(l -> lrUuids.put(l.getLrId(), l.getUuid()));
        }
        int packages = 0, delivered = 0, pending = 0;
        BigDecimal toCollect = BigDecimal.ZERO, collected = BigDecimal.ZERO;
        for (RunSheetStop s : r.getStops()) {
            RunSheetData.Stop x = new RunSheetData.Stop();
            x.setStopId(s.getStopId());
            x.setLrUuid(lrUuids.get(s.getLrId()));
            x.setLrNo(s.getLrNo());
            x.setConsigneeName(s.getConsigneeName());
            x.setConsigneePhone(s.getConsigneePhone());
            x.setAddress(s.getAddress());
            x.setPackages(s.getPackages());
            x.setWeight(s.getWeight());
            x.setToCollect(s.getToCollect());
            x.setResult(s.getResult());
            x.setResultLabel(options.labelOf(OptionLists.RUN_SHEET_RESULT, s.getResult()));
            JsonNode meta = options.meta(OptionLists.RUN_SHEET_RESULT, s.getResult());
            x.setResultColor(meta.path("color").asText(null));
            x.setCollected(s.getCollected());
            x.setReceivedBy(s.getReceivedBy());
            x.setNote(s.getNote());
            x.setReportedAt(s.getReportedAt());
            d.getStops().add(x);
            d.getLrUuids().add(x.getLrUuid());
            packages += s.getPackages() == null ? 0 : s.getPackages();
            toCollect = toCollect.add(s.getToCollect() == null ? BigDecimal.ZERO : s.getToCollect());
            collected = collected.add(s.getCollected() == null ? BigDecimal.ZERO : s.getCollected());
            if (meta.path("delivered").asBoolean(false)) delivered++;
            if (!StringUtils.hasText(s.getResult()) || PENDING.equals(s.getResult())) pending++;
        }
        d.setTotalPackages(packages);
        d.setTotalToCollect(toCollect);
        d.setTotalCollected(collected);
        d.setDelivered(delivered);
        d.setPending(pending);
        return d;
    }
}
