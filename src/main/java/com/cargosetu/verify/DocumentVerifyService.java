package com.cargosetu.verify;

import com.cargosetu.invoice.repository.InvoiceRepository;
import com.cargosetu.invoice.repository.PaymentRepository;
import com.cargosetu.lr.repository.ChallanRepository;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.model.Company;
import com.cargosetu.quotation.repository.QuotationRepository;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.utils.QrCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

/**
 * The QR printed on every document opens /public/verify/{token}: anyone can check that the
 * document is real and see its number, date, amount and status, and nothing private.
 * The token is the document kind and its random UUID, e.g. {@code inv-1b2c...}.
 */
@Service
@RequiredArgsConstructor
public class DocumentVerifyService {

    public static final String QUOTATION = "q";
    public static final String INVOICE = "inv";
    public static final String RECEIPT = "rcp";
    public static final String LR = "lr";
    public static final String CHALLAN = "ch";

    private final QuotationRepository quotations;
    private final InvoiceRepository invoices;
    private final PaymentRepository payments;
    private final LorryReceiptRepository lrs;
    private final ChallanRepository challans;
    private final CompanyRepository companies;

    /** Public address of the backend, e.g. https://api.example.in. Blank: taken from the request. */
    @Value("${app.public-base-url:}")
    private String publicBaseUrl;

    /** What the verify page shows. */
    public record Summary(String kind, String number, LocalDate date, BigDecimal amount, String status,
                          String companyName, String companyGstin) {
    }

    public static String token(String kind, String uuid) {
        return kind + "-" + uuid;
    }

    public String url(String kind, String uuid) {
        if (!StringUtils.hasText(uuid)) return null;
        String base = publicBaseUrl;
        if (!StringUtils.hasText(base) && RequestContextHolder.getRequestAttributes() != null) {
            base = ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
        }
        if (!StringUtils.hasText(base)) return null;
        return base.replaceAll("/+$", "") + "/public/verify/" + token(kind, uuid);
    }

    /** PNG (base64) of the verify link, or null when there is no public address. */
    public String qrBase64(String kind, String uuid) {
        String url = url(kind, uuid);
        return url == null ? null : QrCodes.pngBase64(url, 200);
    }

    @Transactional(readOnly = true)
    public Optional<Summary> find(String token) {
        if (token == null) return Optional.empty();
        int dash = token.indexOf('-');
        if (dash <= 0) return Optional.empty();
        String kind = token.substring(0, dash).toLowerCase();
        String uuid = token.substring(dash + 1);
        return switch (kind) {
            case QUOTATION -> quotations.findByUuidAndIsDeleteFalse(uuid)
                    .map(q -> summary("Quotation", q.getQuotationNo(), q.getQuoteDate(), q.getGrandTotal(), q.getStatus(), q.getCompanyId()));
            case INVOICE -> invoices.findByUuidAndIsDeleteFalse(uuid)
                    .map(i -> summary("Invoice", i.getInvoiceNo(), i.getInvoiceDate(), i.getGrandTotal(), i.getStatus(), i.getCompanyId()));
            case RECEIPT -> payments.findByUuid(uuid)
                    .map(p -> summary("Money receipt", p.getReceiptNo(), p.getReceiptDate(), p.getAmount(), p.getStatus(), p.getCompanyId()));
            case LR -> lrs.findByUuidAndIsDeleteFalse(uuid)
                    .map(l -> summary("Consignment note", l.getLrNo(), l.getLrDate(), null, l.getStatus(), l.getCompanyId()));
            case CHALLAN -> challans.findByUuidAndIsDeleteFalse(uuid)
                    .map(c -> summary("Truck hire challan", c.getChallanNo(), c.getChallanDate(), null, c.getStatus(), c.getCompanyId()));
            default -> Optional.empty();
        };
    }

    private Summary summary(String kind, String number, LocalDate date, BigDecimal amount, String status, Integer companyId) {
        Company c = companyId == null ? null : companies.findById(companyId).orElse(null);
        String name = c == null ? null : (StringUtils.hasText(c.getTradeName()) ? c.getTradeName() : c.getCompanyName());
        return new Summary(kind, number, date, amount, status, name, c == null ? null : c.getGstNumber());
    }
}
