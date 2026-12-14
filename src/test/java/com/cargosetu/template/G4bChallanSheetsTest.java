package com.cargosetu.template;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.links.DocumentLinkService;
import com.cargosetu.lr.dto.ChallanData;
import com.cargosetu.lr.dto.HireSlipData;
import com.cargosetu.lr.dto.LrData;
import com.cargosetu.lr.dto.TripSheetData;
import com.cargosetu.lr.entity.Challan;
import com.cargosetu.lr.repository.ChallanRepository;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.lr.service.ChallanService;
import com.cargosetu.lr.service.ChallanSheetService;
import com.cargosetu.repo.TripRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.service.TestOptionLists;
import com.cargosetu.voucher.Voucher;
import com.cargosetu.voucher.VoucherRepository;
import com.cargosetu.voucher.VoucherService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Phase G4b: broker hire slip with deductions and settlement, trip sheet, and their PDFs. */
public class G4bChallanSheetsTest {

    private static final List<String> STYLES = List.of("s-classic", "s-modern", "s-minimal");

    private final OptionListService options = TestOptionLists.service();
    private final LoggedInUser user = new LoggedInUser();
    private final Map<Long, Voucher> vouchers = new LinkedHashMap<>();
    private Challan challan;
    private ChallanData data;
    private ChallanSheetService service;
    private int numbers = 0;

    @BeforeEach
    void setUp() {
        user.setCompanyId(5);
        user.setStaffId(1L);
        challan = new Challan();
        challan.setChallanId(3L);
        challan.setUuid("ch-3");
        challan.setCompanyId(5);
        challan.setChallanNo("SM/CH/0003");
        challan.setChallanDate(LocalDate.of(2026, 12, 9));
        challan.setStatus("DISPATCHED");
        challan.setVehicleSource("HIRED");
        challan.setVehicleNo("MH12AB1234");
        challan.setOwnerName("Balaji Roadlines");
        challan.setOwnerPhone("9822000111");
        challan.setOwnerPan("ABCDE1234F");
        challan.setBrokerName("Shree Ganesh Transport Co.");
        challan.setBrokerPhone("9822000222");
        challan.setDriverName("Sunil Yadav");
        challan.setFromCity("Pune");
        challan.setToCity("Delhi");
        challan.setHireAmount(new BigDecimal("40000"));
        challan.setAdvanceAmount(new BigDecimal("15000"));
        challan.getLrIds().addAll(List.of(7L, 8L));

        data = new ChallanData();
        data.setDisplayNo("SM/CH/0003");
        data.setTotalPackages(60);
        data.setTotalWeight(new BigDecimal("8200"));
        data.getLrs().add(lr(7L, "SM/26-27/0107", "Acme Steels Pvt Ltd", "Delhi Hardware Mart", "30000"));
        data.getLrs().add(lr(8L, "SM/26-27/0108", "Acme Steels Pvt Ltd", "North India Traders", "20000"));

        ChallanService challans = mock(ChallanService.class);
        when(challans.entity(any(), eq("ch-3"))).thenReturn(challan);
        when(challans.get(any(), eq("ch-3"))).thenReturn(data);
        ChallanRepository challanRepo = mock(ChallanRepository.class);
        when(challanRepo.save(any())).thenAnswer(i -> i.getArgument(0));
        when(challanRepo.findByUuidAndIsDeleteFalse("ch-3")).thenReturn(Optional.of(challan));

        VoucherRepository vRepo = mock(VoucherRepository.class);
        when(vRepo.save(any())).thenAnswer(inv -> {
            Voucher v = inv.getArgument(0);
            if (v.getVoucherId() == null) v.setVoucherId((long) vouchers.size() + 1);
            vouchers.put(v.getVoucherId(), v);
            return v;
        });
        when(vRepo.findByCompanyIdAndStatusAndChallanIdOrderByVoucherDateAscVoucherIdAsc(eq(5), eq("ACTIVE"), eq(3L)))
                .thenAnswer(i -> vouchers.values().stream().filter(v -> Long.valueOf(3L).equals(v.getChallanId())).toList());
        when(vRepo.findByCompanyIdAndStatusAndLrIdInOrderByVoucherDateAscVoucherIdAsc(eq(5), eq("ACTIVE"), any()))
                .thenAnswer(i -> vouchers.values().stream().filter(v -> v.getLrId() != null
                        && ((Collection<?>) i.getArgument(2)).contains(v.getLrId())).toList());
        DocumentNumberService nums = mock(DocumentNumberService.class);
        when(nums.nextNumber(eq(5), eq("VOUCHER"))).thenAnswer(i -> "SM-V-000" + (++numbers));
        VoucherService voucherService = new VoucherService(vRepo, mock(LorryReceiptRepository.class), challanRepo,
                mock(TripRepository.class), options, nums, mock(DocumentLinkService.class));
        service = new ChallanSheetService(challans, challanRepo, vRepo, voucherService, options);
    }

    private static LrData lr(long id, String no, String consignor, String consignee, String freight) {
        LrData l = new LrData();
        l.setLrId(id);
        l.setUuid("lr-" + id);
        l.setDisplayNo(no);
        l.setLrDate(LocalDate.of(2026, 12, 8));
        l.getConsignor().setName(consignor);
        l.getConsignee().setName(consignee);
        l.setToCity("Delhi");
        l.setTotalPackages(30);
        l.setTotalChargedWeight(new BigDecimal("4100"));
        l.setFreightTotal(new BigDecimal(freight));
        return l;
    }

    private static HireSlipData.Deduction deduction(String type, String amount, String note) {
        HireSlipData.Deduction d = new HireSlipData.Deduction();
        d.setType(type);
        d.setAmount(new BigDecimal(amount));
        d.setNote(note);
        return d;
    }

    private static void money(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "expected " + expected + " got " + actual);
    }

    private void voucher(String type, String amount, Long lrId) {
        Voucher v = new Voucher();
        v.setVoucherId((long) vouchers.size() + 100);
        v.setUuid("v-" + v.getVoucherId());
        v.setCompanyId(5);
        v.setVoucherNo("SM-V-X" + v.getVoucherId());
        v.setVoucherDate(LocalDate.of(2026, 12, 9));
        v.setVoucherType(type);
        v.setAmount(new BigDecimal(amount));
        v.setPaymentMode("CASH");
        v.setStatus("ACTIVE");
        if (lrId == null) v.setChallanId(3L); else v.setLrId(lrId);
        vouchers.put(v.getVoucherId(), v);
    }

    @Test
    void hireSlipDeductsAndSettlesThroughBrokerPaymentVouchers() {
        HireSlipData slip = service.saveDeductions(user, "ch-3", List.of(
                deduction("TDS", "400", null), deduction("SHORTAGE", "1000", "2 cartons short")));
        money("1400", slip.getTotalDeductions());
        money("23600", slip.getBalancePayable());

        HireSlipData.SettleRequest part = new HireSlipData.SettleRequest();
        part.setAmount(new BigDecimal("10000"));
        part.setPaymentMode("CASH");
        slip = service.settle(user, "ch-3", part);
        assertFalse(slip.isSettled());
        money("13600", slip.getBalancePayable());
        Voucher paid = vouchers.values().iterator().next();
        assertEquals("BROKER_PAYMENT", paid.getVoucherType());
        assertEquals("Shree Ganesh Transport Co.", paid.getPaidTo());
        assertEquals(3L, paid.getChallanId());

        HireSlipData.SettleRequest tooMuch = new HireSlipData.SettleRequest();
        tooMuch.setAmount(new BigDecimal("20000"));
        tooMuch.setPaymentMode("CASH");
        assertThrows(IllegalArgumentException.class, () -> service.settle(user, "ch-3", tooMuch));

        HireSlipData.SettleRequest rest = new HireSlipData.SettleRequest();
        rest.setPaymentMode("UPI");
        rest.setReferenceNo("UTR778899");
        rest.setNote("Full and final");
        slip = service.settle(user, "ch-3", rest);
        assertTrue(slip.isSettled());
        money("0", slip.getBalancePayable());
        assertEquals(2, slip.getPayments().size());
        assertThrows(IllegalArgumentException.class, () -> service.saveDeductions(user, "ch-3", List.of()), "settled hire is locked");
    }

    @Test
    void hireSlipChecksDeductionsAndIsOnlyForHiredTrucks() {
        assertThrows(IllegalArgumentException.class,
                () -> service.saveDeductions(user, "ch-3", List.of(deduction("OTHER", "100", null))), "Other needs a note");
        assertThrows(IllegalArgumentException.class,
                () -> service.saveDeductions(user, "ch-3", List.of(deduction("TDS", "30000", null))), "more than the balance");
        challan.setVehicleSource("OWN");
        assertThrows(IllegalArgumentException.class, () -> service.hireSlip(user, "ch-3"));
    }

    @Test
    void tripSheetWorksOutKmsMileageExpensesAndProfit() {
        challan.setVehicleSource("OWN");
        voucher("DIESEL", "8000", null);
        voucher("TOLL", "1200", null);
        voucher("DRIVER_ADVANCE", "3000", 7L);
        TripSheetData.Readings r = new TripSheetData.Readings();
        r.setStartKm(1000);
        r.setEndKm(2400);
        r.setDieselLitres(new BigDecimal("350"));
        TripSheetData t = service.saveReadings(user, "ch-3", r);
        assertEquals(1400, t.getKms());
        money("4", t.getMileage());
        money("50000", t.getIncome());
        money("0", t.getHireCost());
        money("12200", t.getTotalExpenses());
        assertEquals(3, t.getExpenses().size());
        money("37800", t.getProfit());

        TripSheetData.Readings bad = new TripSheetData.Readings();
        bad.setStartKm(2400);
        bad.setEndKm(1000);
        assertThrows(IllegalArgumentException.class, () -> service.saveReadings(user, "ch-3", bad));
    }

    @Test
    void hiredTripCountsTheHireNotTheBrokerPayments() {
        voucher("DIESEL", "2000", null);
        voucher("BROKER_PAYMENT", "10000", null);
        TripSheetData t = service.tripSheet(user, "ch-3");
        money("40000", t.getHireCost());
        money("2000", t.getTotalExpenses());
        money("8000", t.getProfit());
    }

    @Test
    void hireSlipAndTripSheetPrintInEveryStyle() throws Exception {
        service.saveDeductions(user, "ch-3", List.of(deduction("TDS", "400", null), deduction("SHORTAGE", "1000", "2 cartons short")));
        HireSlipData.SettleRequest part = new HireSlipData.SettleRequest();
        part.setAmount(new BigDecimal("10000"));
        part.setPaymentMode("CASH");
        service.settle(user, "ch-3", part);
        voucher("DIESEL", "8000", null);
        voucher("TOLL", "1200", null);
        TripSheetData.Readings r = new TripSheetData.Readings();
        r.setStartKm(1000);
        r.setEndKm(2400);
        r.setDieselLitres(new BigDecimal("350"));
        service.saveReadings(user, "ch-3", r);

        Map<String, Object> slip = service.hireSlipVariables(user, "ch-3");
        Map<String, Object> trip = service.tripSheetVariables(user, "ch-3");
        for (String style : STYLES) {
            String hs = BuiltInTemplatesRenderTest.render("hire-slip", style, new HashMap<>(slip), false);
            assertTrue(hs.contains("LORRY HIRE SLIP"));
            assertTrue(hs.contains("Shree Ganesh Transport Co."));
            assertTrue(hs.contains("13,600.00"));
            assertTrue(hs.contains("2 cartons short"));
            String ts = BuiltInTemplatesRenderTest.render("trip-sheet", style, new HashMap<>(trip), false);
            assertTrue(ts.contains("TRIP SHEET"));
            assertTrue(ts.contains("SM/26-27/0108"));
            assertTrue(ts.contains("1,400"));
        }
        G3TemplateDetailsTest.writeSamples("hire-slip", "hire-slip", slip);
        G3TemplateDetailsTest.writeSamples("trip-sheet", "trip-sheet", trip);
    }
}
