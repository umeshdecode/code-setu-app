package com.cargosetu.quotation;

import com.cargosetu.customer.entity.Customer;
import com.cargosetu.model.Company;
import com.cargosetu.quotation.entity.Quotation;
import com.cargosetu.quotation.entity.QuotationLine;
import com.cargosetu.quotation.service.QuotationTaxService;
import com.cargosetu.service.TestOptionLists;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class QuotationTaxServiceTest {

    private final QuotationTaxService tax = new QuotationTaxService(TestOptionLists.service());

    private static Company company(String regType, String state, String gtaMode) {
        Company c = new Company();
        c.setGstRegType(regType);
        c.setStateCode(state);
        c.setGstNumber(state + "ABCDE1234F1Z5");
        c.setGtaTaxMode(gtaMode);
        return c;
    }

    private static Customer customer(String gstin) {
        Customer c = new Customer();
        c.setGstin(gstin);
        return c;
    }

    private static QuotationLine line(String code, String basis, String qty, String rate, String gst) {
        QuotationLine l = new QuotationLine();
        l.setChargeCode(code);
        l.setRateBasis(basis);
        l.setQuantity(qty == null ? null : new BigDecimal(qty));
        l.setRate(new BigDecimal(rate));
        l.setGstRate(new BigDecimal(gst));
        return l;
    }

    private static Quotation quotation(QuotationLine... lines) {
        Quotation q = new Quotation();
        q.replaceLines(List.of(lines));
        return q;
    }

    private static void eq(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    @Test
    void optionalAndAtActualsLinesStayOutOfTheTotal() {
        QuotationLine storage = line("STORAGE", "LUMP_SUM", "1", "2000", "18");
        storage.setChargeTreatment("OPTIONAL");
        QuotationLine toll = line("OTHER", "LUMP_SUM", "1", "500", "18");
        toll.setChargeTreatment("EXTRA_ACTUALS");
        Quotation q = quotation(line("TRANSPORT", "LUMP_SUM", "1", "10000", "18"), storage, toll);
        q.setDiscountAmount(new BigDecimal("1000"));
        tax.calculate(q, tax.context(company("REGULAR", "27", null), customer(null), "27"));
        eq("10000", q.getSubtotal());
        eq("9000", q.getTaxableTotal());
        eq("10620", q.getGrandTotal());
        eq("2000", storage.getAmount());
        eq("0", storage.getTaxableValue());
        eq("0", storage.getDiscount());
        eq("0", storage.getCgst());
        assertTrue(tax.isCounted(q.getLines().get(0)));
        assertFalse(tax.isCounted(storage));
    }

    @Test
    void sameStateSplitsIntoCgstAndSgst() {
        Quotation q = quotation(line("TRANSPORT", "LUMP_SUM", "1", "10000", "18"), line("PACKING", "LUMP_SUM", "1", "5000", "18"));
        tax.calculate(q, tax.context(company("REGULAR", "27", null), customer(null), "27"));
        assertEquals("INTRA", q.getTaxMode());
        eq("15000", q.getTaxableTotal());
        eq("1350", q.getCgst());
        eq("1350", q.getSgst());
        eq("0", q.getIgst());
        eq("17700", q.getGrandTotal());
        assertEquals("27", q.getPlaceOfSupply());
    }

    @Test
    void otherOriginStateUsesIgstForUnregisteredCustomer() {
        Quotation q = quotation(line("TRANSPORT", "LUMP_SUM", "1", "10000", "18"));
        tax.calculate(q, tax.context(company("REGULAR", "27", null), customer(null), "07"));
        assertEquals("INTER", q.getTaxMode());
        eq("1800", q.getIgst());
        assertEquals("07", q.getPlaceOfSupply());
    }

    @Test
    void registeredCustomerStateIsPlaceOfSupply() {
        Quotation q = quotation(line("PACKING", "LUMP_SUM", "1", "1000", "18"));
        tax.calculate(q, tax.context(company("REGULAR", "27", null), customer("24AAACB1234C1Z5"), "27"));
        assertEquals("24", q.getPlaceOfSupply());
        assertEquals("INTER", q.getTaxMode());
        eq("180", q.getIgst());
    }

    @Test
    void freightUnderReverseChargeIsNotTaxedOnTheQuotation() {
        Quotation q = quotation(line("FREIGHT", "PER_TRIP", "2", "10000", "5"), line("PACKING", "LUMP_SUM", "1", "1000", "18"));
        tax.calculate(q, tax.context(company("REGULAR", "27", "RCM"), customer("27AAACB1234C1Z5"), "27"));
        QuotationLine freight = q.getLines().get(0);
        assertTrue(freight.getReverseCharge());
        eq("0", freight.getCgst());
        eq("1000", q.getRcmTax());
        eq("90", q.getCgst());
        eq("90", q.getSgst());
        eq("21180", q.getGrandTotal());
    }

    @Test
    void reverseChargeNeedsARegisteredCustomer() {
        Quotation q = quotation(line("FREIGHT", "PER_TRIP", "1", "10000", "5"));
        tax.calculate(q, tax.context(company("REGULAR", "27", "RCM"), customer(null), "27"));
        assertFalse(q.getLines().get(0).getReverseCharge());
        eq("250", q.getCgst());
    }

    @Test
    void unregisteredOrCompositionCompanyChargesNoGst() {
        for (String type : List.of("UNREGISTERED", "COMPOSITION")) {
            Quotation q = quotation(line("PACKING", "LUMP_SUM", "1", "1000", "18"));
            tax.calculate(q, tax.context(company(type, "27", null), customer(null), "27"));
            assertEquals("NONE", q.getTaxMode());
            eq("1000", q.getGrandTotal());
            eq("0", q.getLines().get(0).getGstRate());
        }
    }

    @Test
    void insuranceIsAPercentOfDeclaredValue() {
        Quotation q = quotation(line("INSURANCE", "PERCENT", null, "3", "18"));
        q.setDeclaredValue(new BigDecimal("200000"));
        tax.calculate(q, tax.context(company("REGULAR", "27", null), customer(null), "27"));
        eq("6000", q.getLines().get(0).getAmount());
        eq("7080", q.getGrandTotal());
    }

    @Test
    void discountIsSpreadOverLinesAndTotalRoundsToRupee() {
        Quotation q = quotation(line("TRANSPORT", "LUMP_SUM", "1", "3333.33", "18"), line("PACKING", "LUMP_SUM", "1", "1111.11", "18"));
        q.setDiscountPercent(new BigDecimal("10"));
        tax.calculate(q, tax.context(company("REGULAR", "27", null), customer(null), "27"));
        eq("444.44", q.getDiscountAmount());
        BigDecimal spread = q.getLines().get(0).getDiscount().add(q.getLines().get(1).getDiscount());
        eq("444.44", spread);
        eq("4000.00", q.getTaxableTotal());
        // 4000 + 720 tax = 4720 exactly
        eq("4720", q.getGrandTotal());
        assertEquals(0, q.getGrandTotal().remainder(BigDecimal.ONE).signum());
        assertEquals(0, q.getTaxableTotal().add(q.getCgst()).add(q.getSgst()).add(q.getRoundOff()).compareTo(q.getGrandTotal()));
    }

    @Test
    void oldCompanyWithoutRegTypeChargesGstWhenItHasGstin() {
        Company c = company(null, "27", null);
        assertTrue(tax.chargesTax(c));
        c.setGstNumber(null);
        assertFalse(tax.chargesTax(c));
    }

    @Test
    void commonGstPutsOneRateOnEveryCharge() {
        Quotation q = quotation(line("TRANSPORT", "LUMP_SUM", "1", "10000", "18"), line("PACKING", "LUMP_SUM", "1", "5000", "5"));
        q.setGstMode("COMMON");
        q.setCommonGstRate(new BigDecimal("12"));
        tax.calculate(q, tax.context(company("REGULAR", "27", null), customer(null), "27"));
        eq("12", q.getLines().get(0).getGstRate());
        eq("12", q.getLines().get(1).getGstRate());
        eq("900", q.getCgst());
        eq("900", q.getSgst());
        eq("16800", q.getGrandTotal());
    }

    @Test
    void chargeLeftOutOfGstCarriesNoTax() {
        QuotationLine toll = line("OTHER", "LUMP_SUM", "1", "2000", "18");
        toll.setGstApplicable(false);
        Quotation q = quotation(line("PACKING", "LUMP_SUM", "1", "10000", "18"), toll);
        tax.calculate(q, tax.context(company("REGULAR", "27", null), customer(null), "29"));
        eq("12000", q.getTaxableTotal());
        eq("1800", q.getIgst());
        eq("0", toll.getIgst());
        eq("13800", q.getGrandTotal());
    }

    @Test
    void perChargeModeKeepsEachRate() {
        Quotation q = quotation(line("TRANSPORT", "LUMP_SUM", "1", "10000", "5"), line("PACKING", "LUMP_SUM", "1", "5000", "18"));
        q.setGstMode("PER_CHARGE");
        q.setCommonGstRate(new BigDecimal("12"));
        tax.calculate(q, tax.context(company("REGULAR", "27", null), customer(null), "29"));
        eq("1400", q.getIgst());
    }
}
