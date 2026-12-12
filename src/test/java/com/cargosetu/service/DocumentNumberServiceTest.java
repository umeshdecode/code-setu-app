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

    @Mock
    private com.cargosetu.repo.CompanyRepository companyRepository;

    private DocumentNumberService service;

    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        service = new DocumentNumberService(repo, TestOptionLists.service(), companyRepository);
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

    @Test
    void initialsSkipLegalSuffixes() {
        assertEquals("SM", DocumentNumberService.initials("Setu Movers Pvt Ltd"));
        assertEquals("SMP", DocumentNumberService.initials("Sharma Movers and Packers"));
        assertEquals("RA", DocumentNumberService.initials("Rathore"));
        assertEquals("C", DocumentNumberService.initials(null));
    }

    @Test
    void customerCodeUsesCompanyPrefixAndCustomerLetterAndNeverRestarts() {
        CompanyDocumentSeries s = new CompanyDocumentSeries();
        s.setCompanyId(1);
        s.setDocType("CUSTOMER");
        s.setPrefix("SM");
        s.setFinancialYear(DocumentNumberService.CONTINUOUS);
        s.setNextNo(1L);
        s.setPadLength(4);
        when(repo.lockSeries(1, "CUSTOMER", DocumentNumberService.CONTINUOUS)).thenReturn(Optional.of(s));

        assertEquals("SM-R0001", service.nextCustomerCode(1, "ramesh kumar"));
        assertEquals("SM-A0002", service.nextCustomerCode(1, "Acme Traders"));
        assertEquals("SM-X0003", service.nextCustomerCode(1, "  "));
        assertEquals(4L, s.getNextNo());
    }

    @Test
    void customerSeriesPrefixComesFromCompanyName() {
        com.cargosetu.model.Company company = new com.cargosetu.model.Company();
        company.setCompanyName("Setu Movers Pvt Ltd");
        when(companyRepository.findById(5)).thenReturn(Optional.of(company));
        when(repo.findFirstByCompanyIdAndDocTypeOrderByFinancialYearDesc(5, "CUSTOMER")).thenReturn(Optional.empty());
        when(repo.lockSeries(5, "CUSTOMER", DocumentNumberService.CONTINUOUS))
                .thenReturn(Optional.empty())
                .thenAnswer(inv -> {
                    CompanyDocumentSeries created = new CompanyDocumentSeries();
                    created.setPrefix("SM");
                    created.setNextNo(1L);
                    created.setPadLength(4);
                    return Optional.of(created);
                });
        when(repo.saveAndFlush(any())).thenAnswer(inv -> {
            CompanyDocumentSeries saved = inv.getArgument(0);
            assertEquals("SM", saved.getPrefix());
            assertEquals(DocumentNumberService.CONTINUOUS, saved.getFinancialYear());
            return saved;
        });

        assertEquals("SM-P0001", service.nextCustomerCode(5, "Priya"));
    }

    @Test
    void quotationNumbersUseCompanyPrefixHyphenAndThreeDigits() {
        com.cargosetu.model.Company company = new com.cargosetu.model.Company();
        company.setCompanyName("Agarwal Cargo Ventures Pvt Ltd");
        when(companyRepository.findById(7)).thenReturn(Optional.of(company));
        when(repo.findFirstByCompanyIdAndDocTypeOrderByFinancialYearDesc(7, "QUOTATION")).thenReturn(Optional.empty());
        CompanyDocumentSeries[] created = new CompanyDocumentSeries[1];
        when(repo.saveAndFlush(any())).thenAnswer(inv -> created[0] = inv.getArgument(0));
        when(repo.lockSeries(7, "QUOTATION", DocumentNumberService.CONTINUOUS))
                .thenReturn(Optional.empty())
                .thenAnswer(inv -> Optional.of(created[0]));

        assertEquals("ACV-001", service.nextNumber(7, "QUOTATION"));
        assertEquals("ACV-002", service.nextNumber(7, "QUOTATION"));
        assertEquals(DocumentNumberService.CONTINUOUS, created[0].getFinancialYear());
        assertEquals(3, created[0].getPadLength());
        assertEquals("ACV-003", DocumentNumberService.preview(created[0]));
    }
}
