package com.cargosetu.service;

import com.cargosetu.model.CompanyDocumentSeries;
import com.cargosetu.model.OptionItem;
import com.cargosetu.repo.CompanyDocumentSeriesRepository;
import com.cargosetu.utils.OptionLists;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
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

    /** financial_year value of series that never restart (e.g. customer codes). */
    public static final String CONTINUOUS = "ALL";

    private static final java.util.Set<String> NAME_STOP_WORDS = java.util.Set.of(
            "PVT", "PRIVATE", "LTD", "LIMITED", "LLP", "CO", "COMPANY", "THE", "AND", "OF", "M/S", "MS");

    private final CompanyDocumentSeriesRepository seriesRepository;
    private final OptionListService optionListService;
    private final com.cargosetu.repo.CompanyRepository companyRepository;

    /** Series year for a document type: the current financial year, or CONTINUOUS when meta says {"yearly":false}. */
    public String seriesYear(String docType) {
        return optionListService.meta(OptionLists.DOCUMENT_TYPE, docType).path("yearly").asBoolean(true)
                ? currentFinancialYear() : CONTINUOUS;
    }

    /** Up to three initials of a company name, skipping words like Pvt and Ltd: "Setu Movers Pvt Ltd" → "SM". */
    public static String initials(String name) {
        if (name == null) return "C";
        StringBuilder sb = new StringBuilder();
        java.util.List<String> words = new java.util.ArrayList<>();
        for (String w : name.toUpperCase().split("[^A-Z0-9/]+")) {
            if (!w.isBlank() && !NAME_STOP_WORDS.contains(w)) words.add(w);
        }
        if (words.size() == 1) {
            String w = words.get(0).replaceAll("[^A-Z0-9]", "");
            return w.length() >= 2 ? w.substring(0, 2) : (w.isEmpty() ? "C" : w);
        }
        for (String w : words) {
            if (sb.length() == 3) break;
            char ch = w.charAt(0);
            if (Character.isLetterOrDigit(ch)) sb.append(ch);
        }
        return sb.length() == 0 ? "C" : sb.toString();
    }

    /** Number preview shown in settings, e.g. INV/26-27/0042 or SM-0007. */
    public static String preview(CompanyDocumentSeries s) {
        return CONTINUOUS.equals(s.getFinancialYear())
                ? s.getPrefix() + "-" + pad(s.getNextNo(), s.getPadLength())
                : format(s.getPrefix(), s.getFinancialYear(), s.getNextNo(), s.getPadLength());
    }

    /**
     * Next customer code for a company: company prefix, the customer's first letter and a
     * running number that never restarts, e.g. SM-R0001. Runs in the caller's transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String nextCustomerCode(Integer companyId, String customerName) {
        String docType = optionListService.customerCodeDocType();
        String year = seriesYear(docType);
        CompanyDocumentSeries series = seriesRepository.lockSeries(companyId, docType, year)
                .orElseGet(() -> createAndLock(companyId, docType, year));
        long no = series.getNextNo();
        series.setNextNo(no + 1);
        seriesRepository.save(series);
        String letter = "X";
        if (customerName != null) {
            String letters = customerName.toUpperCase().replaceAll("[^A-Z0-9]", "");
            if (!letters.isEmpty()) letter = letters.substring(0, 1);
        }
        return series.getPrefix() + "-" + letter + pad(no, series.getPadLength());
    }

    private static String pad(long no, Integer padLength) {
        return String.format("%0" + Math.max(1, padLength == null ? 4 : padLength) + "d", no);
    }

    /** Financial year label for a date: 5 Dec 2026 → "26-27", 10 Mar 2027 → "26-27". */
    public static String financialYear(LocalDate date) {
        int startYear = date.getMonthValue() >= 4 ? date.getYear() : date.getYear() - 1;
        return String.format("%02d-%02d", startYear % 100, (startYear + 1) % 100);
    }

    public static String currentFinancialYear() {
        return financialYear(LocalDate.now());
    }

    /** Creates any missing series for the current financial year. Safe to call repeatedly. */
    @Transactional
    public void ensureSeries(Integer companyId, String businessType) {
        for (OptionItem doc : optionListService.documentTypesFor(businessType)) {
            String docType = doc.getCode();
            String fy = seriesYear(docType);
            if (seriesRepository.findByCompanyIdAndDocTypeAndFinancialYear(companyId, docType, fy).isEmpty()) {
                seriesRepository.save(newSeries(companyId, docType, fy));
            }
        }
    }

    @Transactional(readOnly = true)
    public List<CompanyDocumentSeries> listCurrent(Integer companyId) {
        return seriesRepository.findByCompanyIdAndFinancialYearInOrderByDocTypeAsc(
                companyId, List.of(currentFinancialYear(), CONTINUOUS));
    }

    /**
     * Allocates the next number for a document. Must run inside the transaction that
     * saves the document so a rollback also releases the number.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String nextNumber(Integer companyId, String docType) {
        String fy = seriesYear(docType);
        CompanyDocumentSeries series = seriesRepository.lockSeries(companyId, docType, fy)
                .orElseGet(() -> createAndLock(companyId, docType, fy));
        long no = series.getNextNo();
        series.setNextNo(no + 1);
        seriesRepository.save(series);
        return format(series.getPrefix(), fy, no, series.getPadLength(), separator(docType));
    }

    /**
     * Separator between prefix and number for series that never restart, from the
     * DOCUMENT_TYPE option's meta {"separator":"-"}; "/" when not set.
     */
    String separator(String docType) {
        return optionListService.meta(OptionLists.DOCUMENT_TYPE, docType).path("separator").asText("/");
    }

    /** Digits of a new series, from the option's meta {"pad":3}; 4 when not set. */
    int padFor(String docType) {
        int pad = optionListService.meta(OptionLists.DOCUMENT_TYPE, docType).path("pad").asInt(4);
        return pad < 1 || pad > 10 ? 4 : pad;
    }

    /** INV/26-27/0042 for yearly series, or prefix + separator + number (ACV-001) for continuous ones. */
    static String format(String prefix, String fy, long no, Integer padLength, String separator) {
        return CONTINUOUS.equals(fy)
                ? prefix + separator + pad(no, padLength)
                : format(prefix, fy, no, padLength == null ? 4 : padLength);
    }

    /** Preview of the number the next document will get, without using it up. */
    @Transactional(readOnly = true)
    public String peekNextNumber(Integer companyId, String docType) {
        String fy = seriesYear(docType);
        return seriesRepository.findByCompanyIdAndDocTypeAndFinancialYear(companyId, docType, fy)
                .map(s -> format(s.getPrefix(), fy, s.getNextNo(), s.getPadLength(), separator(docType)))
                .orElseGet(() -> format(prefixFor(companyId, docType), fy, 1, padFor(docType), separator(docType)));
    }

    /**
     * Changes the prefix and/or starting number of the current year's series. The
     * starting number can only move forward, so numbers already issued are never reused.
     */
    @Transactional
    public CompanyDocumentSeries updateSeries(Integer companyId, String docType, String prefix, Long nextNo) {
        if (!optionListService.isValid(OptionLists.DOCUMENT_TYPE, docType)) {
            throw new IllegalArgumentException("Unknown document type " + docType);
        }
        String fy = seriesYear(docType);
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

    private CompanyDocumentSeries createAndLock(Integer companyId, String docType, String fy) {
        try {
            seriesRepository.saveAndFlush(newSeries(companyId, docType, fy));
        } catch (DataIntegrityViolationException e) {
            log.debug("Series {} {} {} created concurrently", companyId, docType, fy);
        }
        return seriesRepository.lockSeries(companyId, docType, fy)
                .orElseThrow(() -> new IllegalStateException("Could not create number series for " + docType));
    }

    private CompanyDocumentSeries newSeries(Integer companyId, String docType, String fy) {
        CompanyDocumentSeries s = new CompanyDocumentSeries();
        s.setCompanyId(companyId);
        s.setDocType(docType);
        s.setFinancialYear(fy);
        s.setPrefix(prefixFor(companyId, docType));
        s.setNextNo(1L);
        s.setPadLength(padFor(docType));
        return s;
    }

    /**
     * Carries a custom prefix over from the previous financial year, else the option's
     * default prefix, else (meta {"prefixFromCompany":true}) the company's initials.
     */
    private String prefixFor(Integer companyId, String docType) {
        return seriesRepository.findFirstByCompanyIdAndDocTypeOrderByFinancialYearDesc(companyId, docType)
                .map(CompanyDocumentSeries::getPrefix)
                .orElseGet(() -> {
                    if (optionListService.meta(OptionLists.DOCUMENT_TYPE, docType)
                            .path("prefixFromCompany").asBoolean(false)) {
                        return companyRepository.findById(companyId)
                                .map(c -> initials(c.getCompanyName()))
                                .orElse("C");
                    }
                    return optionListService.documentPrefix(docType);
                });
    }
}
