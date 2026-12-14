package com.cargosetu.claims;

import com.cargosetu.agreement.ServiceAgreement;
import com.cargosetu.agreement.ServiceAgreementService;
import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.customer.entity.Shifting;
import com.cargosetu.invoice.entity.Invoice;
import com.cargosetu.invoice.entity.Payment;
import com.cargosetu.invoice.repository.InvoiceRepository;
import com.cargosetu.invoice.repository.PaymentRepository;
import com.cargosetu.invoice.service.InvoicePaymentService;
import com.cargosetu.invoice.service.InvoiceService;
import com.cargosetu.invoice.service.InvoiceStatus;
import com.cargosetu.lr.entity.LorryReceipt;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.lr.service.LrService;
import com.cargosetu.lr.service.LrStatus;
import com.cargosetu.movedocs.GoodsDeclaration;
import com.cargosetu.movedocs.GoodsDeclarationRepository;
import com.cargosetu.movedocs.GoodsDeclarationService;
import com.cargosetu.movedocs.MoveDocSupport;
import com.cargosetu.quotation.entity.Quotation;
import com.cargosetu.quotation.repository.QuotationRepository;
import com.cargosetu.quotation.service.QuotationService;
import com.cargosetu.service.OptionListService;
import com.cargosetu.service.TemplateService;
import com.cargosetu.shifting.repository.ShiftInventoryItemRepository;
import com.cargosetu.template.DocumentPrint;
import com.cargosetu.utils.OptionLists;
import com.cargosetu.verify.DocumentVerifyService;
import lombok.Data;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Bill-for-claim pack (Phase G6): every paper of a move in one PDF, for the customer to claim the
 * move from their employer. A cover page lists the papers with their page numbers and the amounts
 * billed and paid; then the signed agreement, quotation, packing list, goods declaration, LRs,
 * transit insurance, invoices and money receipts follow, each printed as usual.
 */
@Service
public class ClaimPackService {

    public static final String COVER_TEMPLATE = "Standard bill-for-claim cover";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");
    /** Part codes (option list CLAIM_PACK_PART gives labels and order). */
    static final List<String> ORDER = List.of("SERVICE_AGREEMENT", "QUOTATION", "PACKING_LIST", "GOODS_DECLARATION", "LR",
            "TRANSIT_INSURANCE", "INVOICE", "RECEIPT");

    private final MoveDocSupport moves;
    private final QuotationRepository quotations;
    private final InvoiceRepository invoices;
    private final PaymentRepository payments;
    private final LorryReceiptRepository lrs;
    private final GoodsDeclarationRepository declarations;
    private final TransitInsuranceRepository insurances;
    private final ShiftInventoryItemRepository inventory;
    private final OptionListService options;
    private final TemplateService templates;
    private final ObjectProvider<QuotationService> quotationService;
    private final ObjectProvider<InvoiceService> invoiceService;
    private final ObjectProvider<InvoicePaymentService> paymentService;
    private final ObjectProvider<LrService> lrService;
    private final ObjectProvider<GoodsDeclarationService> declarationService;
    private final ObjectProvider<TransitInsuranceService> insuranceService;
    private final ObjectProvider<ServiceAgreementService> agreementService;

    public ClaimPackService(MoveDocSupport moves, QuotationRepository quotations, InvoiceRepository invoices, PaymentRepository payments,
                            LorryReceiptRepository lrs, GoodsDeclarationRepository declarations, TransitInsuranceRepository insurances,
                            ShiftInventoryItemRepository inventory, OptionListService options, TemplateService templates,
                            ObjectProvider<QuotationService> quotationService, ObjectProvider<InvoiceService> invoiceService,
                            ObjectProvider<InvoicePaymentService> paymentService, ObjectProvider<LrService> lrService,
                            ObjectProvider<GoodsDeclarationService> declarationService, ObjectProvider<TransitInsuranceService> insuranceService,
                            ObjectProvider<ServiceAgreementService> agreementService) {
        this.moves = moves;
        this.quotations = quotations;
        this.invoices = invoices;
        this.payments = payments;
        this.lrs = lrs;
        this.declarations = declarations;
        this.insurances = insurances;
        this.inventory = inventory;
        this.options = options;
        this.templates = templates;
        this.quotationService = quotationService;
        this.invoiceService = invoiceService;
        this.paymentService = paymentService;
        this.lrService = lrService;
        this.declarationService = declarationService;
        this.insuranceService = insuranceService;
        this.agreementService = agreementService;
    }

    /** One paper that can go in the pack. */
    @Data
    public static class Part {
        private String type;
        private String typeLabel;
        private String uuid;
        private String number;
        private LocalDate date;
        private BigDecimal amount;
        private Integer pages;
        private Integer startPage;
    }

    /** The pack's contents and money totals. */
    @Data
    public static class Pack {
        private Long shiftingId;
        private String customerName;
        private String fromCity;
        private String toCity;
        private LocalDate moveDate;
        private BigDecimal billed = BigDecimal.ZERO;
        private BigDecimal paid = BigDecimal.ZERO;
        private BigDecimal balance = BigDecimal.ZERO;
        private List<Part> parts = new ArrayList<>();
    }

    /** What the pack of a move would hold. */
    @Transactional(readOnly = true)
    public Pack contents(LoggedInUser user, Long shiftingId) {
        Integer companyId = user.getCompanyId();
        Shifting s = moves.shifting(companyId, shiftingId);
        Pack pack = new Pack();
        pack.setShiftingId(s.getShiftingId());
        pack.setCustomerName(MoveDocSupport.customerName(s));
        pack.setFromCity(s.getShiftFromCity());
        pack.setToCity(s.getShiftToCity());
        pack.setMoveDate(s.getShiftingStartDate());
        for (ServiceAgreement a : agreementService.getObject().signedForShifting(companyId, s.getShiftingId())) {
            pack.getParts().add(part("SERVICE_AGREEMENT", a.getUuid(), a.getAgreementNo(), a.getAgreementDate(), a.getTotalAmount()));
            break;
        }
        Quotation q = s.getAcceptedQuotationId() == null ? null : quotations.findById(s.getAcceptedQuotationId()).orElse(null);
        if (q != null) pack.getParts().add(part("QUOTATION", q.getUuid(), q.getQuotationNo(), q.getQuoteDate(), q.getGrandTotal()));
        if (!inventory.findByShifting_ShiftingIdOrderByIdAsc(s.getShiftingId()).isEmpty()) {
            pack.getParts().add(part("PACKING_LIST", null, null, null, null));
        }
        declarations.findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(companyId, s.getShiftingId()).stream()
                .filter(g -> GoodsDeclaration.ACTIVE.equals(g.getStatus())).findFirst()
                .ifPresent(g -> pack.getParts().add(part("GOODS_DECLARATION", g.getUuid(), g.getDeclarationNo(), g.getDeclarationDate(), g.getTotalValue())));
        for (LorryReceipt lr : lrs.findByShiftingIdAndIsDeleteFalseOrderByCreatedAtDesc(s.getShiftingId())) {
            if (!Objects.equals(lr.getCompanyId(), companyId) || LrStatus.CANCELLED.equals(lr.getStatus()) || LrStatus.DRAFT.equals(lr.getStatus())) continue;
            pack.getParts().add(part("LR", lr.getUuid(), lr.getLrNo(), lr.getLrDate(), null));
        }
        insurances.findByCompanyIdAndShiftingIdOrderByCreatedAtDesc(companyId, s.getShiftingId()).stream()
                .filter(t -> TransitInsurance.ACTIVE.equals(t.getStatus())).findFirst()
                .ifPresent(t -> pack.getParts().add(part("TRANSIT_INSURANCE", t.getUuid(), t.getCertificateNo(), t.getIssueDate(), t.getTotalPremium())));
        Map<Long, Invoice> bills = new LinkedHashMap<>();
        invoices.findByCompanyIdAndShiftingIdAndIsDeleteFalseOrderByInvoiceDateAsc(companyId, s.getShiftingId()).forEach(i -> bills.put(i.getInvoiceId(), i));
        if (q != null) invoices.findByCompanyIdAndQuotationIdAndIsDeleteFalseOrderByInvoiceDateAsc(companyId, q.getQuotationId())
                .forEach(i -> bills.putIfAbsent(i.getInvoiceId(), i));
        Map<Long, Payment> receipts = new LinkedHashMap<>();
        for (Invoice i : bills.values()) {
            if (i.isProformaInvoice() || i.getOriginalInvoiceId() != null || InvoiceStatus.DRAFT.equals(i.getStatus())
                    || InvoiceStatus.CANCELLED.equals(i.getStatus())) continue;
            pack.getParts().add(part("INVOICE", i.getUuid(), i.getInvoiceNo(), i.getInvoiceDate(), i.getGrandTotal()));
            pack.setBilled(pack.getBilled().add(nz(i.getGrandTotal())));
            payments.findByInvoiceId(i.getInvoiceId()).forEach(p -> receipts.putIfAbsent(p.getPaymentId(), p));
        }
        payments.findByCompanyIdAndShiftingIdOrderByReceiptDateAsc(companyId, s.getShiftingId()).forEach(p -> receipts.putIfAbsent(p.getPaymentId(), p));
        receipts.values().stream()
                .filter(p -> InvoiceStatus.RECEIPT_RECEIVED.equals(p.getStatus()))
                .sorted(Comparator.comparing(Payment::getReceiptDate, Comparator.nullsLast(Comparator.naturalOrder())))
                .forEach(p -> {
                    pack.getParts().add(part("RECEIPT", p.getUuid(), p.getReceiptNo(), p.getReceiptDate(), p.getAmount()));
                    pack.setPaid(pack.getPaid().add(nz(p.getAmount())));
                });
        BigDecimal balance = pack.getBilled().subtract(pack.getPaid());
        pack.setBalance(balance.signum() < 0 ? BigDecimal.ZERO : balance);
        return pack;
    }

    /**
     * The pack as one PDF. {@code types}: comma list of part codes to keep (blank keeps all).
     * {@code lang}: EN, HI or BILINGUAL for every page.
     */
    @Transactional(readOnly = true)
    public byte[] pdf(LoggedInUser user, Long shiftingId, String types, String lang) throws Exception {
        Pack pack = contents(user, shiftingId);
        Set<String> keep = new HashSet<>();
        if (StringUtils.hasText(types)) Arrays.stream(types.split(",")).map(String::trim).filter(StringUtils::hasText).forEach(keep::add);
        List<Part> parts = pack.getParts().stream().filter(p -> keep.isEmpty() || keep.contains(p.getType())).toList();
        if (parts.isEmpty()) throw new IllegalArgumentException("There is nothing to put in the pack yet.");
        List<byte[]> pdfs = new ArrayList<>();
        int page = 2;
        for (Part p : parts) {
            byte[] pdf = render(user, shiftingId, p, lang);
            p.setPages(pageCount(pdf));
            p.setStartPage(page);
            page += p.getPages();
            pdfs.add(pdf);
        }
        pack.setParts(new ArrayList<>(parts));
        byte[] cover = templates.renderDocument(user.getCompanyId(), "CLAIM_PACK", COVER_TEMPLATE, null, coverVariables(pack),
                DocumentPrint.of(lang, null, null, null));
        List<byte[]> all = new ArrayList<>();
        all.add(cover);
        all.addAll(pdfs);
        return merge(all);
    }

    /** Variables for templates/documents/claim-pack-cover.html. */
    Map<String, Object> coverVariables(Pack pack) {
        Map<String, Object> m = new HashMap<>();
        m.put("customerName", pack.getCustomerName());
        m.put("fromCity", pack.getFromCity());
        m.put("toCity", pack.getToCity());
        m.put("moveDate", pack.getMoveDate() == null ? null : pack.getMoveDate().format(DATE));
        m.put("date", LocalDate.now().format(DATE));
        m.put("billed", pack.getBilled());
        m.put("paid", pack.getPaid());
        m.put("balance", pack.getBalance());
        List<Map<String, Object>> rows = new ArrayList<>();
        int n = 0;
        for (Part p : pack.getParts()) {
            Map<String, Object> x = new HashMap<>();
            x.put("serial", ++n);
            x.put("type", p.getTypeLabel());
            x.put("number", p.getNumber());
            x.put("date", p.getDate() == null ? null : p.getDate().format(DATE));
            x.put("amount", p.getAmount());
            x.put("page", p.getStartPage());
            x.put("pages", p.getPages());
            rows.add(x);
        }
        m.put("parts", rows);
        m.put("totalPages", pack.getParts().stream().mapToInt(p -> p.getPages() == null ? 0 : p.getPages()).sum() + 1);
        Map<String, Object> vars = new HashMap<>();
        vars.put("pack", m);
        return vars;
    }

    private byte[] render(LoggedInUser user, Long shiftingId, Part p, String lang) throws Exception {
        Integer companyId = user.getCompanyId();
        switch (p.getType()) {
            case "SERVICE_AGREEMENT" -> {
                ServiceAgreementService svc = agreementService.getObject();
                ServiceAgreement a = svc.entity(user, p.getUuid());
                return templates.renderDocument(companyId, "SERVICE_AGREEMENT", "Standard service agreement", null, svc.templateVariables(a),
                        DocumentPrint.of(lang, a.getStatus(), null, a.getUuid()));
            }
            case "QUOTATION" -> {
                QuotationService svc = quotationService.getObject();
                Quotation q = svc.entity(user, p.getUuid());
                return templates.renderQuotationRecord(companyId, q.getTemplateId(), svc.templateVariables(q),
                        DocumentPrint.of(lang, q.getStatus(), DocumentVerifyService.QUOTATION, q.getUuid()));
            }
            case "PACKING_LIST" -> {
                return templates.generatePackingListPdf(shiftingId, null, lang);
            }
            case "GOODS_DECLARATION" -> {
                GoodsDeclarationService svc = declarationService.getObject();
                GoodsDeclaration g = svc.entity(user, p.getUuid());
                return templates.renderDocument(companyId, "GOODS_DECLARATION", "Standard goods declaration", null,
                        svc.templateVariables(g, moves.shifting(companyId, shiftingId)), DocumentPrint.of(lang, g.getStatus(), null, g.getUuid()));
            }
            case "LR" -> {
                LrService svc = lrService.getObject();
                LorryReceipt lr = svc.entity(user, p.getUuid());
                List<String> copy = options.list(OptionLists.LR_COPY).stream().limit(1).map(o -> o.getCode()).toList();
                return templates.renderDocument(companyId, "LR", TemplateService.STANDARD_LR_TEMPLATE, lr.getTemplateId(),
                        svc.templateVariables(lr, copy), DocumentPrint.of(lang, lr.getStatus(), DocumentVerifyService.LR, lr.getUuid()));
            }
            case "TRANSIT_INSURANCE" -> {
                TransitInsuranceService svc = insuranceService.getObject();
                TransitInsurance t = svc.entity(user, p.getUuid());
                return templates.renderDocument(companyId, "TRANSIT_INSURANCE", "Standard transit insurance certificate", null,
                        svc.templateVariables(t), DocumentPrint.of(lang, t.getStatus(), null, t.getUuid()));
            }
            case "INVOICE" -> {
                InvoiceService svc = invoiceService.getObject();
                Invoice inv = svc.entity(user, p.getUuid());
                List<String> copy = options.list(OptionLists.INVOICE_COPY).stream().limit(1).map(o -> o.getCode()).toList();
                return templates.renderDocument(companyId, "INVOICE", "Modern invoice", inv.getTemplateId(), svc.templateVariables(inv, copy),
                        DocumentPrint.of(lang, inv.getStatus(), DocumentVerifyService.INVOICE, inv.getUuid()));
            }
            case "RECEIPT" -> {
                InvoicePaymentService svc = paymentService.getObject();
                Payment pay = svc.entity(user, p.getUuid());
                return templates.renderDocument(companyId, "RECEIPT", "Modern money receipt", null, svc.templateVariables(pay),
                        DocumentPrint.of(lang, pay.getStatus(), DocumentVerifyService.RECEIPT, pay.getUuid()));
            }
            default -> throw new IllegalArgumentException("Unknown part " + p.getType());
        }
    }

    static int pageCount(byte[] pdf) throws Exception {
        try (PDDocument d = PDDocument.load(pdf)) {
            return d.getNumberOfPages();
        }
    }

    static byte[] merge(List<byte[]> pdfs) throws Exception {
        PDFMergerUtility merger = new PDFMergerUtility();
        for (byte[] b : pdfs) merger.addSource(new ByteArrayInputStream(b));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        merger.setDestinationStream(out);
        merger.mergeDocuments(MemoryUsageSetting.setupMainMemoryOnly());
        return out.toByteArray();
    }

    private Part part(String type, String uuid, String number, LocalDate date, BigDecimal amount) {
        Part p = new Part();
        p.setType(type);
        p.setTypeLabel(options.labelOf(OptionLists.CLAIM_PACK_PART, type));
        p.setUuid(uuid);
        p.setNumber(number);
        p.setDate(date);
        p.setAmount(amount);
        return p;
    }

    private static BigDecimal nz(BigDecimal b) {
        return b == null ? BigDecimal.ZERO : b;
    }
}
