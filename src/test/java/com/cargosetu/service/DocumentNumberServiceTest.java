package com.cargosetu.service;

import com.cargosetu.model.CompanyDocumentSeries;
import com.cargosetu.repo.CompanyDocumentSeriesRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DocumentNumberServiceTest {

    @Mock
    private CompanyDocumentSeriesRepository repo;

    private DocumentNumberService service;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        service = new DocumentNumberService(repo, TestOptionLists.service());
    }

    @Test
    void financialYearRunsAprilToMarch() {
        assertEquals("26-27", DocumentNumberService.financialYear(LocalDate.of(2026, 12, 5)));
        assertEquals("26-27", DocumentNumberService.financialYear(LocalDate.of(2027, 3, 31)));
        assertEquals("27-28", DocumentNumberService.financialYear(LocalDate.of(2027, 4, 1)));
        assertEquals("99-00", DocumentNumberService.financialYear(LocalDate.of(2099, 4, 1)));
    }

    @Test
    void formatPadsNumber() {
        assertEquals("INV/26-27/0042", DocumentNumberService.format("INV", "26-27", 42, 4));
        assertEquals("LR/26-27/12345", DocumentNumberService.format("LR", "26-27", 12345, 4));
    }

    @Test
    void nextNumberIncrementsSeries() {
        CompanyDocumentSeries s = new CompanyDocumentSeries();
        s.setCompanyId(1);
        s.setDocType("INVOICE");
        s.setPrefix("INV");
        s.setFinancialYear(DocumentNumberService.currentFinancialYear());
        s.setNextNo(7L);
        when(repo.lockSeries(eq(1), eq("INVOICE"), any())).thenReturn(Optional.of(s));

        String no = service.nextNumber(1, "INVOICE");

        assertEquals("INV/" + DocumentNumberService.currentFinancialYear() + "/0007", no);
        assertEquals(8L, s.getNextNo());
    }

    @Test
    void updateSeriesRejectsGoingBackwards() {
        CompanyDocumentSeries s = new CompanyDocumentSeries();
        s.setPrefix("INV");
        s.setNextNo(10L);
        when(repo.lockSeries(eq(1), eq("INVOICE"), any())).thenReturn(Optional.of(s));

        assertThrows(IllegalArgumentException.class,
                () -> service.updateSeries(1, "INVOICE", null, 5L));
        assertThrows(IllegalArgumentException.class,
                () -> service.updateSeries(1, "INVOICE", "BAD PREFIX!", null));
        assertThrows(IllegalArgumentException.class,
                () -> service.updateSeries(1, "NOT_A_DOC", "X", null));
    }
}
