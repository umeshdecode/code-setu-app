package com.cargosetu.quotation.service;

import com.cargosetu.customer.entity.Customer;
import com.cargosetu.model.Company;
import com.cargosetu.quotation.entity.Quotation;
import com.cargosetu.quotation.entity.QuotationLine;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Works out amounts and GST for a quotation (and later the invoice). The apps show its
 * result and never calculate tax themselves.
 *
 * <ul>
 *   <li>Only a company whose GST_REG_TYPE meta has chargesTax=true adds GST.</li>
 *   <li>Place of supply: a registered customer's state, otherwise the origin state.</li>
 *   <li>Same state as the company: CGST + SGST, half each; otherwise IGST.</li>
 *   <li>Lines of a GTA charge head (meta gta=true) are under reverse charge when the company's
 *       GTA_TAX_MODE meta has reverseCharge=true and the customer has a GSTIN.</li>
 *   <li>GST_MODE with meta common=true puts the quotation's common GST rate on every line.
 *       A line with gstApplicable=false carries no GST at all.</li>
 *   <li>Lines with RATE_BASIS meta percentOfDeclared are a percentage of the declared value.</li>
 *   <li>Lines round to paise; the grand total rounds to the rupee with a round-off.</li>
 * </ul>
 */
@Service
public class QuotationTaxService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final OptionListService options;

    public QuotationTaxService(OptionListService options) {
        this.options = options;
    }

    /** Who charges whom, worked out once per quotation. */
    public record TaxContext(boolean chargesTax, String companyStateCode, boolean companyReverseCharge,
                             boolean recipientRegistered, String placeOfSupply) {
        public boolean intraState() {
            return companyStateCode != null && companyStateCode.equals(placeOfSupply);
        }
    }

    public TaxContext context(Company company, Customer customer, String originStateCode) {
        boolean chargesTax = chargesTax(company);
        String companyState = StringUtils.hasText(company.getStateCode())
                ? company.getStateCode()
                : options.stateCodeFromGstin(company.getGstNumber());
        boolean registered = customer != null && StringUtils.hasText(customer.getGstin());
        String pos;
        if (registered) {
            pos = StringUtils.hasText(customer.getStateCode()) ? customer.getStateCode()
                    : options.stateCodeFromGstin(customer.getGstin());
        } else {
            pos = StringUtils.hasText(originStateCode) ? originStateCode : companyState;
        }
        boolean rcm = StringUtils.hasText(company.getGtaTaxMode())
                && options.meta(OptionLists.GTA_TAX_MODE, company.getGtaTaxMode()).path("reverseCharge").asBoolean(false);
        return new TaxContext(chargesTax, companyState, rcm, registered, pos);
    }

    /** GST is charged only by a Regular registration; old companies without a type charge it when they have a GSTIN. */
    public boolean chargesTax(Company company) {
        if (!StringUtils.hasText(company.getGstRegType())) {
            return StringUtils.hasText(company.getGstNumber());
        }
        JsonNode meta = options.meta(OptionLists.GST_REG_TYPE, company.getGstRegType());
        return meta.path("chargesTax").asBoolean(options.requiresGstin(company.getGstRegType()));
    }

    /** Fills every amount on the quotation and its lines from quantities, rates and the discount. */
    public void calculate(Quotation q, TaxContext ctx) {
        List<QuotationLine> lines = q.getLines();
        BigDecimal declared = nz(q.getDeclaredValue());
        BigDecimal subtotal = BigDecimal.ZERO;
        for (QuotationLine l : lines) {
            BigDecimal rate = nz(l.getRate());
            BigDecimal amount;
            if (isPercentOfDeclared(l)) {
                amount = declared.multiply(rate).divide(HUNDRED, 2, RoundingMode.HALF_UP);
            } else {
                BigDecimal qty = l.getQuantity() == null ? BigDecimal.ONE : l.getQuantity();
                amount = qty.multiply(rate).setScale(2, RoundingMode.HALF_UP);
            }
            l.setAmount(amount);
            subtotal = subtotal.add(amount);
        }
        q.setSubtotal(subtotal);

        BigDecimal discount = nz(q.getDiscountAmount());
        if (q.getDiscountPercent() != null && q.getDiscountPercent().signum() > 0) {
            discount = subtotal.multiply(q.getDiscountPercent()).divide(HUNDRED, 2, RoundingMode.HALF_UP);
        }
        if (discount.signum() < 0) discount = BigDecimal.ZERO;
        if (discount.compareTo(subtotal) > 0) discount = subtotal;
        q.setDiscountAmount(discount);
        allocateDiscount(lines, subtotal, discount);

        BigDecimal taxable = BigDecimal.ZERO, cgst = BigDecimal.ZERO, sgst = BigDecimal.ZERO,
                igst = BigDecimal.ZERO, rcm = BigDecimal.ZERO;
        boolean intra = ctx.intraState();
        boolean common = isCommonGst(q.getGstMode()) && q.getCommonGstRate() != null;
        for (QuotationLine l : lines) {
            if (common) l.setGstRate(q.getCommonGstRate());
            BigDecimal value = l.getAmount().subtract(nz(l.getDiscount()));
            l.setTaxableValue(value);
            taxable = taxable.add(value);
            l.setCgst(BigDecimal.ZERO);
            l.setSgst(BigDecimal.ZERO);
            l.setIgst(BigDecimal.ZERO);
            l.setReverseCharge(false);
            if (!ctx.chargesTax()) {
                l.setGstRate(BigDecimal.ZERO);
                continue;
            }
            if (Boolean.FALSE.equals(l.getGstApplicable())) {
                continue;
            }
            BigDecimal tax = value.multiply(nz(l.getGstRate())).divide(HUNDRED, 2, RoundingMode.HALF_UP);
            if (isGta(l) && ctx.companyReverseCharge() && ctx.recipientRegistered()) {
                l.setReverseCharge(true);
                rcm = rcm.add(tax);
                continue;
            }
            if (intra) {
                BigDecimal half = tax.divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
                l.setCgst(half);
                l.setSgst(tax.subtract(half));
                cgst = cgst.add(half);
                sgst = sgst.add(tax.subtract(half));
            } else {
                l.setIgst(tax);
                igst = igst.add(tax);
            }
        }
        q.setTaxableTotal(taxable);
        q.setCgst(cgst);
        q.setSgst(sgst);
        q.setIgst(igst);
        q.setRcmTax(rcm);
        q.setPlaceOfSupply(ctx.placeOfSupply());
        q.setTaxMode(!ctx.chargesTax() ? QuotationStatus.TAX_NONE
                : intra ? QuotationStatus.TAX_INTRA : QuotationStatus.TAX_INTER);
        BigDecimal total = taxable.add(cgst).add(sgst).add(igst);
        BigDecimal grand = total.setScale(0, RoundingMode.HALF_UP).setScale(2, RoundingMode.UNNECESSARY);
        q.setRoundOff(grand.subtract(total));
        q.setGrandTotal(grand);
    }

    /** Spreads the discount over the lines in proportion to their amounts; the last line takes the remainder. */
    private void allocateDiscount(List<QuotationLine> lines, BigDecimal subtotal, BigDecimal discount) {
        BigDecimal left = discount;
        for (int i = 0; i < lines.size(); i++) {
            QuotationLine l = lines.get(i);
            BigDecimal share;
            if (discount.signum() == 0 || subtotal.signum() == 0) {
                share = BigDecimal.ZERO;
            } else if (i == lines.size() - 1) {
                share = left;
            } else {
                share = discount.multiply(l.getAmount()).divide(subtotal, 2, RoundingMode.HALF_UP);
                if (share.compareTo(left) > 0) share = left;
            }
            l.setDiscount(share);
            left = left.subtract(share);
        }
    }

    /** True when the GST_MODE option puts one rate on every charge. */
    public boolean isCommonGst(String gstMode) {
        return StringUtils.hasText(gstMode) && options.meta(OptionLists.GST_MODE, gstMode).path("common").asBoolean(false);
    }

    public boolean isPercentOfDeclared(QuotationLine l) {
        return StringUtils.hasText(l.getRateBasis())
                && options.meta(OptionLists.RATE_BASIS, l.getRateBasis()).path("percentOfDeclared").asBoolean(false);
    }

    public boolean isGta(QuotationLine l) {
        return StringUtils.hasText(l.getChargeCode())
                && options.meta(OptionLists.CHARGE_HEAD, l.getChargeCode()).path("gta").asBoolean(false);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
