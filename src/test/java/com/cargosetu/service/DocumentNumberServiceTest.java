package com.cargosetu.service;

import com.cargosetu.model.CompanyDocumentSeries;
import com.cargosetu.model.enums.BusinessType;
import com.cargosetu.model.enums.DocumentType;
import com.cargosetu.repo.CompanyDocumentSeriesRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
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

    @InjectMocks
    private DocumentNumberService service;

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
    void documentTypesFollowBusinessType() {
        assertTrue(DocumentNumberService.documentTypesFor(BusinessType.PACKERS_MOVERS).contains(DocumentType.PACKING_LIST));
        assertFalse(DocumentNumberService.documentTypesFor(BusinessType.PACKERS_MOVERS).contains(DocumentType.CHALLAN));
        assertTrue(DocumentNumberService.documentTypesFor(BusinessType.TRANSPORT).contains(DocumentType.CONSIGNMENT));
        assertFalse(DocumentNumberService.documentTypesFor(BusinessType.TRANSPORT).contains(DocumentType.PACKING_LIST));
        assertEquals(7, DocumentNumberService.documentTypesFor(BusinessType.BOTH).size());
    }

    @Test
    void nextNumberIncrementsSeries() {
        CompanyDocumentSeries s = new CompanyDocumentSeries();
        s.setCompanyId(1);
        s.setDocType(DocumentType.INVOICE);
        s.setPrefix("INV");
        s.setFinancialYear(DocumentNumberService.currentFinancialYear());
        s.setNextNo(7L);
        when(repo.lockSeries(eq(1), eq(DocumentType.INVOICE), any())).thenReturn(Optional.of(s));

        String no = service.nextNumber(1, DocumentType.INVOICE);

        assertEquals("INV/" + DocumentNumberService.currentFinancialYear() + "/0007", no);
        assertEquals(8L, s.getNextNo());
    }

    @Test
    void updateSeriesRejectsGoingBackwards() {
        CompanyDocumentSeries s = new CompanyDocumentSeries();
        s.setPrefix("INV");
        s.setNextNo(10L);
        when(repo.lockSeries(eq(1), eq(DocumentType.INVOICE), any())).thenReturn(Optional.of(s));

        assertThrows(IllegalArgumentException.class,
                () -> service.updateSeries(1, DocumentType.INVOICE, null, 5L));
        assertThrows(IllegalArgumentException.class,
                () -> service.updateSeries(1, DocumentType.INVOICE, "BAD PREFIX!", null));
    }
}
