package com.cargosetu.lr.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.lr.dto.ChallanData;
import com.cargosetu.lr.dto.LrData;
import com.cargosetu.lr.entity.Challan;
import com.cargosetu.lr.entity.LorryReceipt;
import com.cargosetu.lr.repository.ChallanRepository;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.model.Company;
import com.cargosetu.model.Driver;
import com.cargosetu.model.OptionItem;
import com.cargosetu.model.Vehicle;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.repo.VehicleRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.criteria.Predicate;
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
import java.util.*;

/**
 * Truck hire challans: booked LRs loaded on one vehicle (own or hired). Dispatch numbers the
 * challan and puts its LRs in transit; Arrive closes it (also done automatically once every
 * LR on it is delivered).
 */
@Service
public class ChallanService {

    static final String DOC_TYPE = "CHALLAN";
    static final String MODULE = "CHALLAN";

    private final ChallanRepository repository;
    private final LorryReceiptRepository lrRepository;
    private final LrService lrService;
    private final CompanyRepository companyRepository;
    private final VehicleRepository vehicleRepository;
    private final DriverRepository driverRepository;
    private final OptionListService options;
    private final DocumentNumberService numberService;
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    public ChallanService(ChallanRepository repository, LorryReceiptRepository lrRepository, LrService lrService,
                          CompanyRepository companyRepository, VehicleRepository vehicleRepository,
                          DriverRepository driverRepository, OptionListService options,
                          DocumentNumberService numberService) {
        this.repository = repository;
        this.lrRepository = lrRepository;
        this.lrService = lrService;
        this.companyRepository = companyRepository;
        this.vehicleRepository = vehicleRepository;
        this.driverRepository = driverRepository;
        this.options = options;
        this.numberService = numberService;
    }

    @Transactional(readOnly = true)
    public ChallanData get(LoggedInUser user, String uuid) {
        return toData(load(user, uuid), true);
    }

    @Transactional(readOnly = true)
    public Page<ChallanData> list(LoggedInUser user, String status, String q, LocalDate from, LocalDate to, int page, int size) {
        Integer companyId = user.getCompanyId();
        Specification<Challan> spec = (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("companyId"), companyId));
            p.add(cb.isFalse(root.get("isDelete")));
            if (StringUtils.hasText(status)) p.add(root.get("status").in(Arrays.asList(status.split(","))));
            if (from != null) p.add(cb.greaterThanOrEqualTo(root.get("challanDate"), from));
            if (to != null) p.add(cb.lessThanOrEqualTo(root.get("challanDate"), to));
            if (StringUtils.hasText(q)) {
                String like = "%" + q.trim().toLowerCase() + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("challanNo")), like),
                        cb.like(cb.lower(root.get("vehicleNo")), like),
                        cb.like(cb.lower(root.get("ownerName")), like),
                        cb.like(cb.lower(root.get("driverName")), like),
                        cb.like(cb.lower(root.get("toCity")), like)));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        return repository.findAll(spec, PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.DESC, "createdAt"))).map(c -> toData(c, false));
    }

    @Transactional
    public ChallanData create(LoggedInUser user, ChallanData data) {
        Company company = company(user);
        if (StringUtils.hasText(company.getBusinessType())
                && !options.modulesFor(company.getBusinessType()).contains(MODULE)
                && !options.modulesFor(company.getBusinessType()).contains(LrService.MODULE)) {
            throw new IllegalArgumentException("Challans are not turned on for your company type.");
        }
        Challan c = new Challan();
        c.setUuid(UUID.randomUUID().toString());
        c.setCompanyId(company.getCompanyId());
        c.setStatus(LrStatus.CHALLAN_DRAFT);
        c.setCreatedBy(user.getStaffId());
        c.setCreatedAt(LocalDateTime.now());
        c = repository.save(c);
        apply(data, c);
        c.setUpdatedAt(LocalDateTime.now());
        return toData(repository.save(c), true);
    }

    @Transactional
    public ChallanData update(LoggedInUser user, String uuid, ChallanData data) {
        Challan c = load(user, uuid);
        requireDraft(c, "edit");
        apply(data, c);
        c.setUpdatedAt(LocalDateTime.now());
        return toData(repository.save(c), true);
    }

    @Transactional
    public void delete(LoggedInUser user, String uuid) {
        Challan c = load(user, uuid);
        requireDraft(c, "delete");
        for (LorryReceipt lr : lrRepository.findByLrIdIn(c.getLrIds())) {
            lr.setChallanId(null);
            lrRepository.save(lr);
        }
        c.getLrIds().clear();
        c.setIsDelete(true);
        c.setUpdatedAt(LocalDateTime.now());
        repository.save(c);
    }

    /** Numbers the challan and puts its LRs in transit, copying the vehicle and driver onto them. */
    @Transactional
    public ChallanData dispatch(LoggedInUser user, String uuid) {
        Challan c = load(user, uuid);
        if (LrStatus.CHALLAN_DISPATCHED.equals(c.getStatus())) return toData(c, true);
        requireDraft(c, "dispatch");
        if (c.getLrIds().isEmpty()) throw new IllegalArgumentException("Add at least one LR before dispatching.");
        if (!StringUtils.hasText(c.getVehicleNo())) throw new IllegalArgumentException("Add the vehicle number before dispatching.");
        List<LorryReceipt> lrs = lrRepository.findByLrIdIn(c.getLrIds());
        for (LorryReceipt lr : lrs) {
            if (!LrStatus.BOOKED.equals(lr.getStatus())) {
                throw new IllegalArgumentException("LR " + lr.getLrNo() + " is no longer booked. Remove it first.");
            }
        }
        Company company = company(user);
        if (!StringUtils.hasText(c.getChallanNo())) c.setChallanNo(numberService.nextNumber(company.getCompanyId(), DOC_TYPE));
        if (c.getChallanDate() == null) c.setChallanDate(LocalDate.now());
        LocalDateTime now = LocalDateTime.now();
        c.setStatus(LrStatus.CHALLAN_DISPATCHED);
        c.setDispatchedAt(now);
        c.setCompanySnapshot(json(Map.of("companyName", Objects.toString(company.getCompanyName(), ""),
                "gstNumber", Objects.toString(company.getGstNumber(), ""))));
        c.setUpdatedAt(now);
        for (LorryReceipt lr : lrs) {
            lr.setVehicleId(c.getVehicleId());
            lr.setVehicleNo(c.getVehicleNo());
            lr.setDriverId(c.getDriverId());
            lr.setDriverName(c.getDriverName());
            lr.setDriverPhone(c.getDriverPhone());
            lrService.markInTransit(lr, now);
            lrRepository.save(lr);
        }
        return toData(repository.save(c), true);
    }

    @Transactional
    public ChallanData arrive(LoggedInUser user, String uuid) {
        Challan c = load(user, uuid);
        if (LrStatus.CHALLAN_ARRIVED.equals(c.getStatus())) return toData(c, true);
        if (!LrStatus.CHALLAN_DISPATCHED.equals(c.getStatus())) {
            throw new IllegalArgumentException("Only a dispatched challan can be marked arrived.");
        }
        c.setStatus(LrStatus.CHALLAN_ARRIVED);
        c.setArrivedAt(LocalDateTime.now());
        c.setUpdatedAt(LocalDateTime.now());
        return toData(repository.save(c), true);
    }

    @Transactional(readOnly = true)
    public Challan entity(LoggedInUser user, String uuid) {
        return load(user, uuid);
    }

    /** Variables the challan template reads. */
    @Transactional(readOnly = true)
    public Map<String, Object> templateVariables(Challan c) {
        ChallanData d = toData(c, true);
        Map<String, Object> m = mapper.convertValue(d, Map.class);
        m.put("challanDate", LrService.fmt(c.getChallanDate()));
        m.put("hireAmount", c.getHireAmount());
        m.put("advanceAmount", c.getAdvanceAmount());
        m.put("balanceAmount", c.getBalanceAmount());
        m.put("totalWeight", d.getTotalWeight());
        m.put("hired", "HIRED".equals(c.getVehicleSource()));
        m.put("vehicleSourceLabel", label(OptionLists.VEHICLE_SOURCE, c.getVehicleSource()));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (LrData lr : d.getLrs()) {
            Map<String, Object> r = new HashMap<>();
            r.put("lrNo", lr.getDisplayNo());
            r.put("lrDate", LrService.fmt(lr.getLrDate()));
            r.put("consignor", lr.getConsignor().getName());
            r.put("consignee", lr.getConsignee().getName());
            r.put("to", lr.getToCity());
            r.put("packages", lr.getTotalPackages());
            r.put("weight", lr.getTotalChargedWeight());
            r.put("paymentTerm", lr.getPaymentTermLabel());
            r.put("freight", lr.getFreightTotal());
            r.put("ewayBillNo", lr.getEwayBillNo());
            rows.add(r);
        }
        Map<String, Object> vars = new HashMap<>();
        vars.put("challan", m);
        vars.put("lrs", rows);
        return vars;
    }

    // ── Helpers ─────────────────────────────────────────────────────

    private void apply(ChallanData d, Challan c) {
        Integer companyId = c.getCompanyId();
        c.setChallanDate(d.getChallanDate() != null ? d.getChallanDate() : (c.getChallanDate() != null ? c.getChallanDate() : LocalDate.now()));
        String source = StringUtils.hasText(d.getVehicleSource()) ? d.getVehicleSource() : options.defaultCode(OptionLists.VEHICLE_SOURCE);
        if (!options.isValid(OptionLists.VEHICLE_SOURCE, source)) throw new IllegalArgumentException("Unknown vehicle source " + source);
        c.setVehicleSource(source);
        boolean hired = options.meta(OptionLists.VEHICLE_SOURCE, source).path("hire").asBoolean(false);

        if (!hired && d.getVehicleId() != null) {
            Vehicle v = vehicleRepository.findById(d.getVehicleId())
                    .filter(x -> Objects.equals(x.getCompanyId(), companyId))
                    .orElseThrow(() -> new IllegalArgumentException("Vehicle not found"));
            c.setVehicleId(v.getId());
            c.setVehicleNo(StringUtils.hasText(v.getRegistrationNumber()) ? v.getRegistrationNumber() : v.getVehicleNo());
        } else {
            c.setVehicleId(null);
            String no = LrService.trim(d.getVehicleNo());
            c.setVehicleNo(no == null ? null : no.toUpperCase());
        }
        c.setOwnerName(hired ? LrService.trim(d.getOwnerName()) : null);
        c.setOwnerPhone(hired ? LrService.trim(d.getOwnerPhone()) : null);
        String pan = hired ? LrService.trim(d.getOwnerPan()) : null;
        if (pan != null) {
            pan = pan.toUpperCase();
            if (!pan.matches("[A-Z]{5}[0-9]{4}[A-Z]")) throw new IllegalArgumentException("Owner PAN is not valid.");
        }
        c.setOwnerPan(pan);
        c.setBrokerName(hired ? LrService.trim(d.getBrokerName()) : null);
        c.setBrokerPhone(hired ? LrService.trim(d.getBrokerPhone()) : null);

        if (d.getDriverId() != null) {
            Driver dr = driverRepository.findById(d.getDriverId())
                    .filter(x -> Objects.equals(x.getCompanyId(), companyId))
                    .orElseThrow(() -> new IllegalArgumentException("Driver not found"));
            c.setDriverId(dr.getId());
            c.setDriverName(dr.getName());
            c.setDriverPhone(LrService.phone(dr.getPhoneCountryCode(), dr.getPhoneNumber()));
            c.setDriverLicenseNo(dr.getLicenseNumber());
        } else {
            c.setDriverId(null);
            c.setDriverName(LrService.trim(d.getDriverName()));
            c.setDriverPhone(LrService.trim(d.getDriverPhone()));
            c.setDriverLicenseNo(LrService.trim(d.getDriverLicenseNo()));
        }

        BigDecimal hire = hired ? LrService.nonNegative(d.getHireAmount(), "Hire amount") : null;
        BigDecimal advance = hired ? LrService.nonNegative(d.getAdvanceAmount(), "Advance") : null;
        if (hire != null && advance != null && advance.compareTo(hire) > 0) {
            throw new IllegalArgumentException("The advance can't be more than the hire amount.");
        }
        c.setHireAmount(hire);
        c.setAdvanceAmount(advance);
        c.setBalanceAmount(hire == null ? null : hire.subtract(LrService.nz(advance)));
        c.setRemarks(LrService.trim(d.getRemarks()));

        // LRs on the challan: booked, this company's, not on another challan.
        Set<Long> wanted = new LinkedHashSet<>();
        for (String uuid : Optional.ofNullable(d.getLrUuids()).orElse(List.of())) {
            LorryReceipt lr = lrRepository.findByUuidAndIsDeleteFalse(uuid)
                    .filter(x -> Objects.equals(x.getCompanyId(), companyId))
                    .orElseThrow(() -> new IllegalArgumentException("LR not found"));
            if (lr.getChallanId() != null && !lr.getChallanId().equals(c.getChallanId())) {
                throw new IllegalArgumentException("LR " + lr.getLrNo() + " is already on another challan.");
            }
            if (!LrStatus.BOOKED.equals(lr.getStatus())) {
                throw new IllegalArgumentException("Only booked LRs can go on a challan (" + displayNo(lr) + ").");
            }
            wanted.add(lr.getLrId());
        }
        Set<Long> removed = new HashSet<>(c.getLrIds());
        removed.removeAll(wanted);
        for (LorryReceipt lr : lrRepository.findByLrIdIn(removed)) {
            lr.setChallanId(null);
            lrRepository.save(lr);
        }
        for (LorryReceipt lr : lrRepository.findByLrIdIn(wanted)) {
            lr.setChallanId(c.getChallanId());
            lrRepository.save(lr);
        }
        c.getLrIds().clear();
        c.getLrIds().addAll(wanted);

        List<LorryReceipt> lrs = lrRepository.findByLrIdIn(wanted);
        c.setFromCity(LrService.trim(d.getFromCity()) != null ? LrService.trim(d.getFromCity())
                : lrs.stream().map(LorryReceipt::getFromCity).filter(StringUtils::hasText).findFirst().orElse(null));
        c.setToCity(LrService.trim(d.getToCity()) != null ? LrService.trim(d.getToCity())
                : lrs.stream().map(LorryReceipt::getToCity).filter(StringUtils::hasText).findFirst().orElse(null));
    }

    ChallanData toData(Challan c, boolean withLrs) {
        ChallanData d = new ChallanData();
        d.setChallanId(c.getChallanId());
        d.setUuid(c.getUuid());
        d.setChallanNo(c.getChallanNo());
        d.setDisplayNo(StringUtils.hasText(c.getChallanNo()) ? c.getChallanNo() : "Draft");
        d.setChallanDate(c.getChallanDate());
        d.setStatus(c.getStatus());
        d.setStatusLabel(label(OptionLists.CHALLAN_STATUS, c.getStatus()));
        d.setVehicleSource(c.getVehicleSource());
        d.setVehicleId(c.getVehicleId());
        d.setVehicleNo(c.getVehicleNo());
        d.setOwnerName(c.getOwnerName());
        d.setOwnerPhone(c.getOwnerPhone());
        d.setOwnerPan(c.getOwnerPan());
        d.setBrokerName(c.getBrokerName());
        d.setBrokerPhone(c.getBrokerPhone());
        d.setSettled(c.getSettledAt() != null);
        d.setDriverId(c.getDriverId());
        d.setDriverName(c.getDriverName());
        d.setDriverPhone(c.getDriverPhone());
        d.setDriverLicenseNo(c.getDriverLicenseNo());
        d.setFromCity(c.getFromCity());
        d.setToCity(c.getToCity());
        d.setHireAmount(c.getHireAmount());
        d.setAdvanceAmount(c.getAdvanceAmount());
        d.setBalanceAmount(c.getBalanceAmount());
        d.setRemarks(c.getRemarks());
        d.setDispatchedAt(c.getDispatchedAt());
        d.setArrivedAt(c.getArrivedAt());
        d.setCreatedAt(c.getCreatedAt());
        List<LorryReceipt> lrs = c.getLrIds().isEmpty() ? List.of() : lrRepository.findByLrIdIn(c.getLrIds());
        int packages = 0;
        BigDecimal weight = BigDecimal.ZERO;
        List<String> uuids = new ArrayList<>();
        List<LrData> rows = new ArrayList<>();
        for (LorryReceipt lr : lrs) {
            uuids.add(lr.getUuid());
            if (lr.getTotalPackages() != null) packages += lr.getTotalPackages();
            if (lr.getTotalChargedWeight() != null) weight = weight.add(lr.getTotalChargedWeight());
            if (withLrs) rows.add(lrService.toData(lr));
        }
        d.setLrUuids(uuids);
        d.setLrs(rows);
        d.setTotalPackages(packages);
        d.setTotalWeight(weight);
        return d;
    }

    private void requireDraft(Challan c, String action) {
        if (!LrStatus.CHALLAN_DRAFT.equals(c.getStatus())) {
            throw new IllegalArgumentException("A " + label(OptionLists.CHALLAN_STATUS, c.getStatus()).toLowerCase()
                    + " challan can't " + action + ".");
        }
    }

    private Challan load(LoggedInUser user, String uuid) {
        Challan c = repository.findByUuidAndIsDeleteFalse(uuid)
                .orElseThrow(() -> new NoSuchElementException("Challan not found"));
        if (!Objects.equals(c.getCompanyId(), user.getCompanyId())) throw new NoSuchElementException("Challan not found");
        return c;
    }

    private Company company(LoggedInUser user) {
        if (user == null || user.getCompanyId() == null) throw new IllegalStateException("Create your company first.");
        return companyRepository.findById(user.getCompanyId())
                .orElseThrow(() -> new IllegalStateException("Company not found"));
    }

    private String label(String list, String code) {
        if (code == null) return null;
        return options.find(list, code).map(OptionItem::getLabel).orElse(code);
    }

    private static String displayNo(LorryReceipt lr) {
        return StringUtils.hasText(lr.getLrNo()) ? lr.getLrNo() : "draft";
    }

    private String json(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            return null;
        }
    }
}
