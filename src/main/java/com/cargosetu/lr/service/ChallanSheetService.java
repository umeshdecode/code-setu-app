package com.cargosetu.lr.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.lr.dto.ChallanData;
import com.cargosetu.lr.dto.HireSlipData;
import com.cargosetu.lr.dto.LrData;
import com.cargosetu.lr.dto.TripSheetData;
import com.cargosetu.lr.entity.Challan;
import com.cargosetu.lr.entity.ChallanDeduction;
import com.cargosetu.lr.repository.ChallanRepository;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import com.cargosetu.voucher.Voucher;
import com.cargosetu.voucher.VoucherData;
import com.cargosetu.voucher.VoucherRepository;
import com.cargosetu.voucher.VoucherService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * G4b documents built on a challan: the broker / lorry hire slip with its deductions and settlement,
 * and the trip sheet (LRs, kilometres, diesel, expenses, profit).
 */
@Service
public class ChallanSheetService {

    /** Voucher head used for payments to the truck owner or broker. */
    static final String BROKER_PAYMENT = "BROKER_PAYMENT";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd MMM yyyy");

    private final ChallanService challans;
    private final ChallanRepository repository;
    private final VoucherRepository vouchers;
    private final VoucherService voucherService;
    private final OptionListService options;

    public ChallanSheetService(ChallanService challans, ChallanRepository repository, VoucherRepository vouchers,
                               VoucherService voucherService, OptionListService options) {
        this.challans = challans;
        this.repository = repository;
        this.vouchers = vouchers;
        this.voucherService = voucherService;
        this.options = options;
    }

    // ── Hire slip ───────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public HireSlipData hireSlip(LoggedInUser user, String uuid) {
        Challan c = hiredChallan(user, uuid);
        return hireSlip(c, challans.get(user, uuid));
    }

    /** Replaces the deductions from the hire. Not allowed once settled. */
    @Transactional
    public HireSlipData saveDeductions(LoggedInUser user, String uuid, List<HireSlipData.Deduction> list) {
        Challan c = hiredChallan(user, uuid);
        if (c.getSettledAt() != null) throw new IllegalArgumentException("This hire is already settled.");
        List<HireSlipData.Deduction> rows = list == null ? List.of() : list;
        if (rows.size() > 30) throw new IllegalArgumentException("Too many deductions.");
        c.getDeductions().clear();
        int order = 0;
        for (HireSlipData.Deduction d : rows) {
            if (d == null) continue;
            String type = StringUtils.hasText(d.getType()) ? d.getType().trim() : null;
            if (type == null || !options.isValid(OptionLists.HIRE_DEDUCTION, type)) {
                throw new IllegalArgumentException("Choose the deduction type.");
            }
            if (d.getAmount() == null || d.getAmount().signum() <= 0) throw new IllegalArgumentException("Enter the deduction amount.");
            String note = LrService.trim(d.getNote());
            if (note != null && note.length() > 300) note = note.substring(0, 300);
            if (options.meta(OptionLists.HIRE_DEDUCTION, type).path("needsNote").asBoolean(false) && note == null) {
                throw new IllegalArgumentException("Write what the " + options.labelOf(OptionLists.HIRE_DEDUCTION, type) + " deduction is for.");
            }
            ChallanDeduction e = new ChallanDeduction();
            e.setSortOrder(++order);
            e.setDeductionType(type);
            e.setAmount(d.getAmount().setScale(2, RoundingMode.HALF_UP));
            e.setNote(note);
            c.getDeductions().add(e);
        }
        HireSlipData slip = hireSlip(c, challans.get(user, uuid));
        if (slip.getBalancePayable().signum() < 0) {
            throw new IllegalArgumentException("Deductions are more than the balance hire.");
        }
        c.setUpdatedAt(LocalDateTime.now());
        repository.save(c);
        return slip;
    }

    /**
     * Pays the owner / broker: makes a BROKER_PAYMENT voucher on the challan. When nothing is left to
     * pay the hire is marked settled.
     */
    @Transactional
    public HireSlipData settle(LoggedInUser user, String uuid, HireSlipData.SettleRequest req) {
        Challan c = hiredChallan(user, uuid);
        if (c.getSettledAt() != null) throw new IllegalArgumentException("This hire is already settled.");
        HireSlipData.SettleRequest r = req == null ? new HireSlipData.SettleRequest() : req;
        BigDecimal balance = hireSlip(c, challans.get(user, uuid)).getBalancePayable();
        BigDecimal amount = r.getAmount() == null ? balance : r.getAmount().setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(balance) > 0) throw new IllegalArgumentException("The amount is more than the balance payable.");
        if (amount.signum() > 0) {
            VoucherData v = new VoucherData();
            v.setVoucherType(BROKER_PAYMENT);
            v.setVoucherDate(r.getDate());
            v.setPaidTo(StringUtils.hasText(c.getBrokerName()) ? c.getBrokerName()
                    : StringUtils.hasText(c.getOwnerName()) ? c.getOwnerName() : c.getVehicleNo());
            v.setPaidToPhone(StringUtils.hasText(c.getBrokerPhone()) ? c.getBrokerPhone() : c.getOwnerPhone());
            v.setAmount(amount);
            v.setPaymentMode(r.getPaymentMode());
            v.setReferenceNo(r.getReferenceNo());
            v.setChallanUuid(c.getUuid());
            v.setVehicleNo(c.getVehicleNo());
            v.setNarration(amount.compareTo(balance) == 0 ? "Lorry hire balance, challan " + c.getChallanNo()
                    : "Lorry hire part payment, challan " + c.getChallanNo());
            voucherService.create(user, v);
        } else if (balance.signum() > 0) {
            throw new IllegalArgumentException("Enter the amount paid.");
        }
        if (amount.compareTo(balance) == 0) {
            c.setSettledAt(LocalDateTime.now());
            String note = LrService.trim(r.getNote());
            c.setSettlementNote(note != null && note.length() > 500 ? note.substring(0, 500) : note);
            c.setUpdatedAt(LocalDateTime.now());
            repository.save(c);
        }
        return hireSlip(c, challans.get(user, uuid));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> hireSlipVariables(LoggedInUser user, String uuid) {
        Challan c = hiredChallan(user, uuid);
        ChallanData cd = challans.get(user, uuid);
        HireSlipData s = hireSlip(c, cd);
        Map<String, Object> m = new HashMap<>();
        m.put("challanNo", s.getChallanNo());
        m.put("challanDate", day(s.getChallanDate()));
        m.put("vehicleNo", s.getVehicleNo());
        m.put("ownerName", s.getOwnerName());
        m.put("ownerPhone", s.getOwnerPhone());
        m.put("ownerPan", s.getOwnerPan());
        m.put("brokerName", s.getBrokerName());
        m.put("brokerPhone", s.getBrokerPhone());
        m.put("driverName", s.getDriverName());
        m.put("driverPhone", s.getDriverPhone());
        m.put("route", route(s.getFromCity(), s.getToCity()));
        m.put("lrCount", s.getLrCount());
        m.put("totalPackages", s.getTotalPackages());
        m.put("totalWeight", s.getTotalWeight());
        m.put("hireAmount", s.getHireAmount());
        m.put("advanceAmount", s.getAdvanceAmount());
        List<Map<String, Object>> ded = new ArrayList<>();
        for (HireSlipData.Deduction d : s.getDeductions()) {
            Map<String, Object> x = new HashMap<>();
            x.put("label", d.getTypeLabel());
            x.put("note", d.getNote());
            x.put("amount", d.getAmount());
            ded.add(x);
        }
        m.put("deductions", ded);
        m.put("totalDeductions", s.getTotalDeductions());
        List<Map<String, Object>> pay = new ArrayList<>();
        for (HireSlipData.Payment p : s.getPayments()) {
            Map<String, Object> x = new HashMap<>();
            x.put("voucherNo", p.getVoucherNo());
            x.put("date", day(p.getDate()));
            x.put("mode", p.getModeLabel());
            x.put("referenceNo", p.getReferenceNo());
            x.put("amount", p.getAmount());
            pay.add(x);
        }
        m.put("payments", pay);
        m.put("totalPaid", s.getTotalPaid());
        m.put("balancePayable", s.getBalancePayable());
        m.put("settled", s.isSettled());
        m.put("settledOn", s.getSettledAt() == null ? null : s.getSettledAt().toLocalDate().format(DAY));
        m.put("settlementNote", s.getSettlementNote());
        List<Map<String, Object>> lrs = new ArrayList<>();
        for (LrData lr : cd.getLrs()) {
            Map<String, Object> x = new HashMap<>();
            x.put("lrNo", lr.getDisplayNo());
            x.put("consignee", lr.getConsignee() == null ? null : lr.getConsignee().getName());
            x.put("to", lr.getToCity());
            x.put("packages", lr.getTotalPackages());
            x.put("weight", lr.getTotalChargedWeight());
            lrs.add(x);
        }
        m.put("lrs", lrs);
        return Map.of("slip", m);
    }

    private HireSlipData hireSlip(Challan c, ChallanData cd) {
        HireSlipData s = new HireSlipData();
        s.setChallanUuid(c.getUuid());
        s.setChallanNo(cd.getDisplayNo());
        s.setChallanDate(c.getChallanDate());
        s.setVehicleNo(c.getVehicleNo());
        s.setOwnerName(c.getOwnerName());
        s.setOwnerPhone(c.getOwnerPhone());
        s.setOwnerPan(c.getOwnerPan());
        s.setBrokerName(c.getBrokerName());
        s.setBrokerPhone(c.getBrokerPhone());
        s.setDriverName(c.getDriverName());
        s.setDriverPhone(c.getDriverPhone());
        s.setFromCity(c.getFromCity());
        s.setToCity(c.getToCity());
        s.setLrCount(cd.getLrs().size());
        s.setTotalPackages(cd.getTotalPackages());
        s.setTotalWeight(cd.getTotalWeight());
        BigDecimal hire = money(c.getHireAmount());
        BigDecimal advance = money(c.getAdvanceAmount());
        s.setHireAmount(hire);
        s.setAdvanceAmount(advance);
        BigDecimal ded = BigDecimal.ZERO;
        for (ChallanDeduction d : c.getDeductions()) {
            HireSlipData.Deduction x = new HireSlipData.Deduction();
            x.setType(d.getDeductionType());
            x.setTypeLabel(options.labelOf(OptionLists.HIRE_DEDUCTION, d.getDeductionType()));
            x.setAmount(money(d.getAmount()));
            x.setNote(d.getNote());
            s.getDeductions().add(x);
            ded = ded.add(x.getAmount());
        }
        s.setTotalDeductions(ded);
        BigDecimal paid = BigDecimal.ZERO;
        for (Voucher v : vouchers.findByCompanyIdAndStatusAndChallanIdOrderByVoucherDateAscVoucherIdAsc(
                c.getCompanyId(), Voucher.ACTIVE, c.getChallanId())) {
            if (!BROKER_PAYMENT.equals(v.getVoucherType())) continue;
            HireSlipData.Payment p = new HireSlipData.Payment();
            p.setVoucherUuid(v.getUuid());
            p.setVoucherNo(v.getVoucherNo());
            p.setDate(v.getVoucherDate());
            p.setAmount(money(v.getAmount()));
            p.setModeLabel(options.labelOf(OptionLists.PAYMENT_MODE, v.getPaymentMode()));
            p.setReferenceNo(v.getReferenceNo());
            s.getPayments().add(p);
            paid = paid.add(p.getAmount());
        }
        s.setTotalPaid(paid);
        s.setBalancePayable(hire.subtract(advance).subtract(ded).subtract(paid));
        s.setSettled(c.getSettledAt() != null);
        s.setSettledAt(c.getSettledAt());
        s.setSettlementNote(c.getSettlementNote());
        return s;
    }

    private Challan hiredChallan(LoggedInUser user, String uuid) {
        Challan c = challans.entity(user, uuid);
        if (!"HIRED".equals(c.getVehicleSource())) {
            throw new IllegalArgumentException("A hire slip is only for a hired truck.");
        }
        c.getDeductions().size();
        return c;
    }

    // ── Trip sheet ──────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public TripSheetData tripSheet(LoggedInUser user, String uuid) {
        Challan c = challans.entity(user, uuid);
        return tripSheet(c, challans.get(user, uuid));
    }

    /** Saves the odometer readings and diesel filled. */
    @Transactional
    public TripSheetData saveReadings(LoggedInUser user, String uuid, TripSheetData.Readings r) {
        Challan c = challans.entity(user, uuid);
        TripSheetData.Readings in = r == null ? new TripSheetData.Readings() : r;
        if (in.getStartKm() != null && in.getStartKm() < 0) throw new IllegalArgumentException("Start km can't be negative.");
        if (in.getEndKm() != null && in.getEndKm() < 0) throw new IllegalArgumentException("End km can't be negative.");
        if (in.getStartKm() != null && in.getEndKm() != null && in.getEndKm() < in.getStartKm()) {
            throw new IllegalArgumentException("End km must be more than start km.");
        }
        if (in.getDieselLitres() != null && (in.getDieselLitres().signum() < 0 || in.getDieselLitres().compareTo(new BigDecimal("100000")) >= 0)) {
            throw new IllegalArgumentException("Diesel litres are not valid.");
        }
        c.setStartKm(in.getStartKm());
        c.setEndKm(in.getEndKm());
        c.setDieselLitres(in.getDieselLitres() == null ? null : in.getDieselLitres().setScale(2, RoundingMode.HALF_UP));
        c.setUpdatedAt(LocalDateTime.now());
        repository.save(c);
        return tripSheet(c, challans.get(user, uuid));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> tripSheetVariables(LoggedInUser user, String uuid) {
        Challan c = challans.entity(user, uuid);
        TripSheetData t = tripSheet(c, challans.get(user, uuid));
        Map<String, Object> m = new HashMap<>();
        m.put("challanNo", t.getChallanNo());
        m.put("challanDate", day(t.getChallanDate()));
        m.put("vehicleNo", t.getVehicleNo());
        m.put("hired", t.isHired());
        m.put("driverName", t.getDriverName());
        m.put("route", route(t.getFromCity(), t.getToCity()));
        m.put("startKm", t.getStartKm());
        m.put("endKm", t.getEndKm());
        m.put("kms", t.getKms());
        m.put("dieselLitres", t.getDieselLitres());
        m.put("mileage", t.getMileage());
        List<Map<String, Object>> lrs = new ArrayList<>();
        for (TripSheetData.Lr l : t.getLrs()) {
            Map<String, Object> x = new HashMap<>();
            x.put("lrNo", l.getLrNo());
            x.put("lrDate", day(l.getLrDate()));
            x.put("consignor", l.getConsignor());
            x.put("consignee", l.getConsignee());
            x.put("to", l.getToCity());
            x.put("packages", l.getPackages());
            x.put("weight", l.getWeight());
            x.put("freight", l.getFreight());
            lrs.add(x);
        }
        m.put("lrs", lrs);
        m.put("income", t.getIncome());
        m.put("hireCost", t.getHireCost());
        List<Map<String, Object>> ex = new ArrayList<>();
        for (TripSheetData.Expense e : t.getExpenses()) {
            Map<String, Object> x = new HashMap<>();
            x.put("label", e.getTypeLabel());
            x.put("count", e.getCount());
            x.put("amount", e.getAmount());
            ex.add(x);
        }
        m.put("expenses", ex);
        m.put("totalExpenses", t.getTotalExpenses());
        m.put("profit", t.getProfit());
        m.put("loss", t.getProfit().signum() < 0);
        return Map.of("trip", m);
    }

    private TripSheetData tripSheet(Challan c, ChallanData cd) {
        TripSheetData t = new TripSheetData();
        t.setChallanUuid(c.getUuid());
        t.setChallanNo(cd.getDisplayNo());
        t.setChallanDate(c.getChallanDate());
        t.setStatus(c.getStatus());
        t.setVehicleNo(c.getVehicleNo());
        t.setHired("HIRED".equals(c.getVehicleSource()));
        t.setDriverName(c.getDriverName());
        t.setFromCity(c.getFromCity());
        t.setToCity(c.getToCity());
        t.setStartKm(c.getStartKm());
        t.setEndKm(c.getEndKm());
        if (c.getStartKm() != null && c.getEndKm() != null) t.setKms(c.getEndKm() - c.getStartKm());
        t.setDieselLitres(c.getDieselLitres());
        if (t.getKms() != null && c.getDieselLitres() != null && c.getDieselLitres().signum() > 0) {
            t.setMileage(BigDecimal.valueOf(t.getKms()).divide(c.getDieselLitres(), 2, RoundingMode.HALF_UP));
        }
        BigDecimal income = BigDecimal.ZERO;
        List<Long> lrIds = new ArrayList<>();
        for (LrData lr : cd.getLrs()) {
            TripSheetData.Lr x = new TripSheetData.Lr();
            x.setUuid(lr.getUuid());
            x.setLrNo(lr.getDisplayNo());
            x.setLrDate(lr.getLrDate());
            x.setConsignor(lr.getConsignor() == null ? null : lr.getConsignor().getName());
            x.setConsignee(lr.getConsignee() == null ? null : lr.getConsignee().getName());
            x.setToCity(lr.getToCity());
            x.setPackages(lr.getTotalPackages());
            x.setWeight(lr.getTotalChargedWeight());
            x.setFreight(money(lr.getFreightTotal()));
            t.getLrs().add(x);
            income = income.add(x.getFreight());
            if (lr.getLrId() != null) lrIds.add(lr.getLrId());
        }
        t.setIncome(income);
        BigDecimal hire = t.isHired() ? money(c.getHireAmount()) : BigDecimal.ZERO;
        t.setHireCost(hire);

        // Vouchers on the challan or on its LRs. For a hired truck, payments to the owner / broker are
        // part of the hire already counted.
        Map<Long, Voucher> all = new LinkedHashMap<>();
        for (Voucher v : vouchers.findByCompanyIdAndStatusAndChallanIdOrderByVoucherDateAscVoucherIdAsc(
                c.getCompanyId(), Voucher.ACTIVE, c.getChallanId())) all.put(v.getVoucherId(), v);
        if (!lrIds.isEmpty()) {
            for (Voucher v : vouchers.findByCompanyIdAndStatusAndLrIdInOrderByVoucherDateAscVoucherIdAsc(
                    c.getCompanyId(), Voucher.ACTIVE, lrIds)) all.putIfAbsent(v.getVoucherId(), v);
        }
        Map<String, TripSheetData.Expense> byType = new LinkedHashMap<>();
        BigDecimal total = BigDecimal.ZERO;
        for (Voucher v : all.values()) {
            if (t.isHired() && BROKER_PAYMENT.equals(v.getVoucherType())) continue;
            TripSheetData.Expense e = byType.computeIfAbsent(v.getVoucherType(), k -> {
                TripSheetData.Expense n = new TripSheetData.Expense();
                n.setType(k);
                n.setTypeLabel(options.labelOf(OptionLists.VOUCHER_TYPE, k));
                n.setAmount(BigDecimal.ZERO);
                return n;
            });
            e.setCount(e.getCount() + 1);
            e.setAmount(e.getAmount().add(money(v.getAmount())));
            total = total.add(money(v.getAmount()));
        }
        t.getExpenses().addAll(byType.values());
        t.setTotalExpenses(total);
        t.setProfit(income.subtract(hire).subtract(total));
        return t;
    }

    // ── Helpers ─────────────────────────────────────────────────────

    private static BigDecimal money(BigDecimal v) {
        return v == null ? BigDecimal.ZERO.setScale(2) : v.setScale(2, RoundingMode.HALF_UP);
    }

    private static String day(java.time.LocalDate d) {
        return d == null ? null : d.format(DAY);
    }

    private static String route(String from, String to) {
        if (!StringUtils.hasText(from) && !StringUtils.hasText(to)) return null;
        return (from == null ? "" : from) + " → " + (to == null ? "" : to);
    }
}
