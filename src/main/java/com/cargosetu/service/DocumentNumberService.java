package com.cargosetu.service;

import com.cargosetu.model.CompanyDocumentSeries;
import com.cargosetu.model.enums.BusinessType;
import com.cargosetu.model.enums.DocumentType;
import com.cargosetu.repo.CompanyDocumentSeriesRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Hands out gap-free document numbers per company, document type and Indian
 * financial year (April to March), e.g. {@code INV/26-27/0042}.
 * Call {@link #nextNumber} inside the same transaction that saves the document.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DocumentNumberService {

    private static final Pattern PREFIX_PATTERN = Pattern.compile("^[A-Z0-9-]{1,20}$");

    private final CompanyDocumentSeriesRepository seriesRepository;

    /** Financial year label for a date: 5 Dec 2026 → "26-27", 10 Mar 2027 → "26-27". */
    public static String financialYear(LocalDate date) {
        int startYear = date.getMonthValue() >= 4 ? date.getYear() : date.getYear() - 1;
        return String.format("%02d-%02d", startYear % 100, (startYear + 1) % 100);
    }

    public static String currentFinancialYear() {
        return financialYear(LocalDate.now());
    }

    public static Set<DocumentType> documentTypesFor(BusinessType type) {
        BusinessType t = type == null ? BusinessType.PACKERS_MOVERS : type;
        Set<DocumentType> types = EnumSet.of(
                DocumentType.QUOTATION, DocumentType.LR, DocumentType.INVOICE, DocumentType.RECEIPT);
        if (t.hasPackersMovers()) {
            types.add(DocumentType.PACKING_LIST);
        }
        if (t.hasTransport()) {
            types.add(DocumentType.CONSIGNMENT);
            types.add(DocumentType.CHALLAN);
        }
        return types;
    }

    /** Creates any missing series for the current financial year. Safe to call repeatedly. */
    @Transactional
    public void ensureSeries(Integer companyId, BusinessType businessType) {
        String fy = currentFinancialYear();
        for (DocumentType docType : documentTypesFor(businessType)) {
            if (seriesRepository.findByCompanyIdAndDocTypeAndFinancialYear(companyId, docType, fy).isEmpty()) {
                seriesRepository.save(newSeries(companyId, docType, fy));
            }
        }
    }

    @Transactional(readOnly = true)
    public List<CompanyDocumentSeries> listCurrent(Integer companyId) {
        return seriesRepository.findByCompanyIdAndFinancialYearOrderByDocTypeAsc(companyId, currentFinancialYear());
    }

    /**
     * Allocates the next number for a document. Must run inside the transaction that
     * saves the document so a rollback also releases the number.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String nextNumber(Integer companyId, DocumentType docType) {
        String fy = currentFinancialYear();
        CompanyDocumentSeries series = seriesRepository.lockSeries(companyId, docType, fy)
                .orElseGet(() -> createAndLock(companyId, docType, fy));
        long no = series.getNextNo();
        series.setNextNo(no + 1);
        seriesRepository.save(series);
        return format(series.getPrefix(), fy, no, series.getPadLength());
    }

    /** Preview of the number the next document will get, without using it up. */
    @Transactional(readOnly = true)
    public String peekNextNumber(Integer companyId, DocumentType docType) {
        String fy = currentFinancialYear();
        return seriesRepository.findByCompanyIdAndDocTypeAndFinancialYear(companyId, docType, fy)
                .map(s -> format(s.getPrefix(), fy, s.getNextNo(), s.getPadLength()))
                .orElseGet(() -> format(prefixFor(companyId, docType), fy, 1, 4));
    }

    /**
     * Changes the prefix and/or starting number of the current year's series. The
     * starting number can only move forward, so numbers already issued are never reused.
     */
    @Transactional
    public CompanyDocumentSeries updateSeries(Integer companyId, DocumentType docType, String prefix, Long nextNo) {
        String fy = currentFinancialYear();
        CompanyDocumentSeries series = seriesRepository.lockSeries(companyId, docType, fy)
                .orElseGet(() -> createAndLock(companyId, docType, fy));
        if (prefix != null) {
            String p = prefix.trim().toUpperCase();
            if (!PREFIX_PATTERN.matcher(p).matches()) {
                throw new IllegalArgumentException("Prefix must be 1-20 letters, digits or '-'");
            }
            series.setPrefix(p);
        }
        if (nextNo != null) {
            if (nextNo < series.getNextNo()) {
                throw new IllegalArgumentException(
                        "Next number can't go below " + series.getNextNo() + " (numbers already used)");
            }
            series.setNextNo(nextNo);
        }
        return seriesRepository.save(series);
    }

    public static String format(String prefix, String fy, long no, int padLength) {
        return prefix + "/" + fy + "/" + String.format("%0" + Math.max(1, padLength) + "d", no);
    }

    private CompanyDocumentSeries createAndLock(Integer companyId, DocumentType docType, String fy) {
        try {
            seriesRepository.saveAndFlush(newSeries(companyId, docType, fy));
        } catch (DataIntegrityViolationException e) {
            log.debug("Series {} {} {} created concurrently", companyId, docType, fy);
        }
        return seriesRepository.lockSeries(companyId, docType, fy)
                .orElseThrow(() -> new IllegalStateException("Could not create number series for " + docType));
    }

    private CompanyDocumentSeries newSeries(Integer companyId, DocumentType docType, String fy) {
        CompanyDocumentSeries s = new CompanyDocumentSeries();
        s.setCompanyId(companyId);
        s.setDocType(docType);
        s.setFinancialYear(fy);
        s.setPrefix(prefixFor(companyId, docType));
        s.setNextNo(1L);
        s.setPadLength(4);
        return s;
    }

    /** Carries a custom prefix over from the previous financial year, else the default. */
    private String prefixFor(Integer companyId, DocumentType docType) {
        return seriesRepository.findFirstByCompanyIdAndDocTypeOrderByFinancialYearDesc(companyId, docType)
                .map(CompanyDocumentSeries::getPrefix)
                .orElse(docType.getDefaultPrefix());
    }
}
