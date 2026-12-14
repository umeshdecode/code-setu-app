package com.cargosetu.links;

import com.cargosetu.invoice.entity.Invoice;
import com.cargosetu.invoice.repository.InvoiceRepository;
import com.cargosetu.lr.entity.Challan;
import com.cargosetu.lr.entity.LorryReceipt;
import com.cargosetu.lr.repository.ChallanRepository;
import com.cargosetu.lr.repository.LorryReceiptRepository;
import com.cargosetu.quotation.entity.Quotation;
import com.cargosetu.quotation.repository.QuotationRepository;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import org.springframework.stereotype.Component;

import java.util.*;

/** Link views for quotations, invoices, proforma invoices, LRs and challans. */
@Component
public class CoreDocRefResolver implements DocRefResolver {

    private final QuotationRepository quotations;
    private final InvoiceRepository invoices;
    private final LorryReceiptRepository lrs;
    private final ChallanRepository challans;
    private final OptionListService options;

    public CoreDocRefResolver(QuotationRepository quotations, InvoiceRepository invoices, LorryReceiptRepository lrs,
                              ChallanRepository challans, OptionListService options) {
        this.quotations = quotations;
        this.invoices = invoices;
        this.lrs = lrs;
        this.challans = challans;
        this.options = options;
    }

    @Override
    public Set<String> types() {
        return Set.of(DocType.QUOTATION, DocType.INVOICE, DocType.PROFORMA, DocType.LR, DocType.CHALLAN);
    }

    @Override
    public Map<Long, DocRef> find(String type, Integer companyId, Collection<Long> ids) {
        Map<Long, DocRef> out = new HashMap<>();
        switch (type) {
            case DocType.QUOTATION -> {
                for (Quotation q : quotations.findAllById(ids)) {
                    if (!Objects.equals(q.getCompanyId(), companyId) || Boolean.TRUE.equals(q.getIsDelete())) continue;
                    out.put(q.getQuotationId(), new DocRef(type, null, q.getQuotationId(), q.getUuid(), q.getQuotationNo(), q.getQuoteDate(),
                            q.getStatus(), options.labelOf(OptionLists.QUOTATION_STATUS, q.getStatus()), q.getGrandTotal()));
                }
            }
            case DocType.INVOICE, DocType.PROFORMA -> {
                for (Invoice i : invoices.findAllById(ids)) {
                    if (!Objects.equals(i.getCompanyId(), companyId) || Boolean.TRUE.equals(i.getIsDelete())) continue;
                    out.put(i.getInvoiceId(), new DocRef(type, null, i.getInvoiceId(), i.getUuid(),
                            i.getInvoiceNo() != null ? i.getInvoiceNo() : "Draft", i.getInvoiceDate(), i.getStatus(),
                            options.labelOf(OptionLists.INVOICE_STATUS, i.getStatus()), i.getGrandTotal()));
                }
            }
            case DocType.LR -> {
                for (LorryReceipt l : lrs.findByLrIdIn(ids)) {
                    if (!Objects.equals(l.getCompanyId(), companyId) || Boolean.TRUE.equals(l.getIsDelete())) continue;
                    out.put(l.getLrId(), new DocRef(type, null, l.getLrId(), l.getUuid(), l.getLrNo() != null ? l.getLrNo() : "Draft",
                            l.getLrDate(), l.getStatus(), options.labelOf(OptionLists.LR_STATUS, l.getStatus()), l.getFreightTotal()));
                }
            }
            case DocType.CHALLAN -> {
                for (Challan c : challans.findAllById(ids)) {
                    if (!Objects.equals(c.getCompanyId(), companyId) || Boolean.TRUE.equals(c.getIsDelete())) continue;
                    out.put(c.getChallanId(), new DocRef(type, null, c.getChallanId(), c.getUuid(), c.getChallanNo(),
                            c.getChallanDate(), c.getStatus(), options.labelOf(OptionLists.CHALLAN_STATUS, c.getStatus()), c.getHireAmount()));
                }
            }
            default -> {
            }
        }
        return out;
    }

    @Override
    public Optional<Long> idOf(String type, Integer companyId, String uuid) {
        return switch (type) {
            case DocType.QUOTATION -> quotations.findByUuidAndIsDeleteFalse(uuid)
                    .filter(q -> Objects.equals(q.getCompanyId(), companyId)).map(Quotation::getQuotationId);
            case DocType.INVOICE, DocType.PROFORMA -> invoices.findByUuidAndIsDeleteFalse(uuid)
                    .filter(i -> Objects.equals(i.getCompanyId(), companyId)).map(Invoice::getInvoiceId);
            case DocType.LR -> lrs.findByUuidAndIsDeleteFalse(uuid)
                    .filter(l -> Objects.equals(l.getCompanyId(), companyId)).map(LorryReceipt::getLrId);
            case DocType.CHALLAN -> challans.findByUuidAndIsDeleteFalse(uuid)
                    .filter(c -> Objects.equals(c.getCompanyId(), companyId)).map(Challan::getChallanId);
            default -> Optional.empty();
        };
    }
}
