package com.cargosetu.template;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.links.DocType;
import com.cargosetu.links.DocumentLinkService;
import com.cargosetu.lr.dto.DeliveryReceiptData;
import com.cargosetu.lr.entity.DeliveryReceipt;
import com.cargosetu.lr.entity.LorryReceipt;
import com.cargosetu.lr.entity.LrPackage;
import com.cargosetu.lr.repository.ChallanRepository;
import com.cargosetu.lr.repository.DeliveryReceiptRepository;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.lr.service.DeliveryReceiptService;
import com.cargosetu.lr.service.LrService;
import com.cargosetu.repo.TripRepository;
import com.cargosetu.service.DocumentNumberService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.service.TestOptionLists;
import com.cargosetu.voucher.Voucher;
import com.cargosetu.voucher.VoucherData;
import com.cargosetu.voucher.VoucherRepository;
import com.cargosetu.voucher.VoucherService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Phase G4a: payment vouchers, delivery receipts and their PDFs. */
public class G4DocumentsTest {

    private static final List<String> STYLES = List.of("s-classic", "s-modern", "s-minimal");

    private final OptionListService options = TestOptionLists.service();
    private final LoggedInUser user = new LoggedInUser();
    private final Map<Long, Voucher> vouchers = new HashMap<>();
    private final Map<Long, DeliveryReceipt> receipts = new HashMap<>();
    private LorryReceipt lr;
    private VoucherService voucherService;
    private DeliveryReceiptService receiptService;
    private DocumentLinkService links;
    private LrService lrService;

    @BeforeEach
    void setUp() {
        user.setCompanyId(5);
        user.setStaffId(1L);
        lr = new LorryReceipt();
        lr.setLrId(7L);
        lr.setUuid("lr-7");
        lr.setCompanyId(5);
        lr.setLrNo("SM/26-27/0107");
        lr.setLrDate(LocalDate.of(2026, 12, 10));
        lr.setStatus("IN_TRANSIT");
        lr.setFromCity("Pune");
        lr.setToCity("Delhi");
        lr.setVehicleNo("MH12AB1234");
        lr.setTotalPackages(42);
        lr.getConsignor().setName("Ravi Kumar");
        lr.getConsignee().setName("Ravi Kumar");
        lr.getConsignee().setCity("Delhi");
        LrPackage p = new LrPackage();
        p.setPackageCount(42);
        p.setPackingType("CARTON");
        p.setDescription("Household goods");
        lr.replacePackages(new ArrayList<>(List.of(p)));

        LorryReceiptRepository lrRepo = mock(LorryReceiptRepository.class);
        when(lrRepo.findByUuidAndIsDeleteFalse("lr-7")).thenReturn(Optional.of(lr));
        when(lrRepo.findById(7L)).thenReturn(Optional.of(lr));

        DocumentNumberService numbers = mock(DocumentNumberService.class);
        when(numbers.nextNumber(eq(5), eq("VOUCHER"))).thenReturn("SM-V-0001");
        when(numbers.nextNumber(eq(5), eq("DELIVERY_RECEIPT"))).thenReturn("SM-DR-0001");
        links = mock(DocumentLinkService.class);

        VoucherRepository vRepo = mock(VoucherRepository.class);
        when(vRepo.save(any())).thenAnswer(inv -> {
            Voucher v = inv.getArgument(0);
            if (v.getVoucherId() == null) v.setVoucherId((long) vouchers.size() + 1);
            vouchers.put(v.getVoucherId(), v);
            return v;
        });
        when(vRepo.findByUuid(anyString())).thenAnswer(inv -> vouchers.values().stream()
                .filter(v -> v.getUuid().equals(inv.getArgument(0))).findFirst());
        voucherService = new VoucherService(vRepo, lrRepo, mock(ChallanRepository.class), mock(TripRepository.class), options,
                numbers, links);

        DeliveryReceiptRepository rRepo = mock(DeliveryReceiptRepository.class);
        when(rRepo.save(any())).thenAnswer(inv -> {
            DeliveryReceipt r = inv.getArgument(0);
            if (r.getReceiptId() == null) r.setReceiptId((long) receipts.size() + 1);
            receipts.put(r.getReceiptId(), r);
            return r;
        });
        when(rRepo.findByCompanyIdAndLrIdOrderByCreatedAtDesc(5, 7L)).thenAnswer(inv -> new ArrayList<>(receipts.values()));
        lrService = mock(LrService.class);
        when(lrService.entity(any(), eq("lr-7"))).thenReturn(lr);
        when(lrService.recordPod(any(), eq("lr-7"), any(), any(), any())).thenAnswer(inv -> {
            com.cargosetu.lr.dto.PodData pod = inv.getArgument(2);
            lr.setStatus("DELIVERED");
            lr.setPodReceivedBy(pod.getReceivedBy());
            lr.setPodReceiverPhone(pod.getReceiverPhone());
            lr.setPodCondition(pod.getCondition() != null ? pod.getCondition() : "OK");
            lr.setDeliveredAt(LocalDateTime.of(2026, 12, 12, 15, 30));
            return null;
        });
        receiptService = new DeliveryReceiptService(rRepo, lrRepo, lrService, options, numbers, links);
    }

    private VoucherData voucher() {
        VoucherData d = new VoucherData();
        d.setVoucherType("DRIVER_ADVANCE");
        d.setPaidTo("Sunil Yadav");
        d.setPaidToPhone("9876543210");
        d.setAmount(new BigDecimal("5000"));
        d.setPaymentMode("CASH");
        d.setLrUuid("lr-7");
        d.setNarration("Advance for Pune to Delhi trip");
        return d;
    }

    @Test
    void voucherIsNumberedLinkedToItsLrAndCancelledWithANote() {
        VoucherData saved = voucherService.create(user, voucher());
        assertEquals("SM-V-0001", saved.getVoucherNo());
        assertEquals("SM/26-27/0107", saved.getLrNo());
        assertEquals("MH12AB1234", saved.getVehicleNo(), "vehicle taken from the LR");
        assertEquals("ACTIVE", saved.getStatus());
        verify(links).link(5, DocType.LR, 7L, DocType.VOUCHER, 1L);

        assertThrows(IllegalArgumentException.class, () -> voucherService.cancel(user, saved.getUuid(), " "));
        VoucherData cancelled = voucherService.cancel(user, saved.getUuid(), "Entered twice");
        assertEquals("CANCELLED", cancelled.getStatus());
        assertThrows(IllegalArgumentException.class, () -> voucherService.cancel(user, saved.getUuid(), "again"));
    }

    @Test
    void voucherChecksItsFields() {
        VoucherData noAmount = voucher();
        noAmount.setAmount(BigDecimal.ZERO);
        assertThrows(IllegalArgumentException.class, () -> voucherService.create(user, noAmount));
        VoucherData noPayee = voucher();
        noPayee.setPaidTo(" ");
        assertThrows(IllegalArgumentException.class, () -> voucherService.create(user, noPayee));
        VoucherData upi = voucher();
        upi.setPaymentMode("UPI");
        assertThrows(IllegalArgumentException.class, () -> voucherService.create(user, upi), "UPI needs a reference");
        VoucherData other = voucher();
        other.setVoucherType("OTHER");
        other.setNarration(null);
        assertThrows(IllegalArgumentException.class, () -> voucherService.create(user, other), "Other needs a narration");
        VoucherData future = voucher();
        future.setVoucherDate(LocalDate.now().plusDays(3));
        assertThrows(IllegalArgumentException.class, () -> voucherService.create(user, future));
    }

    private DeliveryReceiptData receipt() {
        DeliveryReceiptData d = new DeliveryReceiptData();
        d.setReceivedBy("Ravi Kumar");
        d.setReceiverPhone("9822011223");
        DeliveryReceiptData.Item i = new DeliveryReceiptData.Item();
        i.setDescription("Glass top centre table");
        i.setDamageType("DAMAGED");
        i.setQuantity(1);
        i.setRemark("Glass cracked at one corner");
        d.getItems().add(i);
        return d;
    }

    @Test
    void deliveryReceiptRecordsPodWithDamageAndIsOnePerLr() {
        DeliveryReceiptData saved = receiptService.create(user, "lr-7", receipt(), null, null);
        assertEquals("SM-DR-0001", saved.getReceiptNo());
        assertEquals("SM/26-27/0107", saved.getLrNo());
        assertEquals("DAMAGED", saved.getCondition(), "item damage marks the delivery damaged");
        assertEquals(1, saved.getItems().size());
        verify(lrService).recordPod(any(), eq("lr-7"), argThat(p -> "DAMAGED".equals(p.getCondition())
                && p.getRemarks().contains("Glass top centre table")), isNull(), isNull());
        verify(links).link(5, DocType.LR, 7L, DocType.DELIVERY_RECEIPT, 1L);
        assertThrows(IllegalArgumentException.class, () -> receiptService.create(user, "lr-7", receipt(), null, null));
    }

    @Test
    void deliveryReceiptChecksItems() {
        DeliveryReceiptData d = receipt();
        d.getItems().get(0).setDamageType("OTHER");
        d.getItems().get(0).setRemark(null);
        assertThrows(IllegalArgumentException.class, () -> receiptService.create(user, "lr-7", d, null, null));
        DeliveryReceiptData bad = receipt();
        bad.getItems().get(0).setDamageType("NOPE");
        assertThrows(IllegalArgumentException.class, () -> receiptService.create(user, "lr-7", bad, null, null));
    }

    @Test
    void deliveryReceiptAndVoucherPrintInEveryStyle() throws Exception {
        DeliveryReceiptData saved = receiptService.create(user, "lr-7", receipt(), null, null);
        Map<String, Object> dr = receiptService.templateVariables(user, receipts.get(1L));
        VoucherData v = voucherService.create(user, voucher());
        Map<String, Object> vv = voucherService.templateVariables(vouchers.get(1L));
        for (String style : STYLES) {
            String html = BuiltInTemplatesRenderTest.render("delivery-receipt", style, new HashMap<>(dr), false);
            assertTrue(html.contains("SM-DR-0001"));
            assertTrue(html.contains("Glass cracked at one corner"));
            assertTrue(html.contains("Received with the shortage or damage listed below."));
            String vh = BuiltInTemplatesRenderTest.render("voucher", style, new HashMap<>(vv), false);
            assertTrue(vh.contains("SM-V-0001"));
            assertTrue(vh.contains("5,000.00"));
            assertTrue(vh.contains("Sunil Yadav"));
        }
        assertNotNull(saved);
        assertNotNull(v);
        G3TemplateDetailsTest.writeSamples("delivery-receipt", "delivery-receipt", dr);
        G3TemplateDetailsTest.writeSamples("voucher", "voucher", vv);
    }
}
