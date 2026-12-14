package com.cargosetu.invoice.repository;

import com.cargosetu.invoice.entity.Invoice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface InvoiceRepository extends JpaRepository<Invoice, Long>, JpaSpecificationExecutor<Invoice> {

    Optional<Invoice> findByUuidAndIsDeleteFalse(String uuid);

    /** Invoices (not cancelled, not deleted) that bill any of these LRs. */
    @Query("select distinct i from Invoice i join i.lrIds l where l in :lrIds and i.isDelete = false and i.status <> 'CANCELLED' "
            + "and (i.proforma is null or i.proforma = false)")
    List<Invoice> findActiveByLrIds(@Param("lrIds") Collection<Long> lrIds);

    /** Open invoices (issued or partly paid) of a customer, oldest first, for allocating money. */
    @Query("select i from Invoice i where i.companyId = :companyId and i.customerId = :customerId and i.isDelete = false "
            + "and i.status in ('ISSUED','PARTLY_PAID') order by i.invoiceDate asc, i.invoiceId asc")
    List<Invoice> findOpenForCustomer(@Param("companyId") Integer companyId, @Param("customerId") Long customerId);

    @Query("select i from Invoice i where i.companyId = :companyId and i.isDelete = false and i.status in ('ISSUED','PARTLY_PAID')")
    List<Invoice> findOpen(@Param("companyId") Integer companyId);

    List<Invoice> findByInvoiceIdIn(Collection<Long> ids);

    /** Invoices of a move, or made from one quotation (Phase G6 bill-for-claim pack). */
    List<Invoice> findByCompanyIdAndShiftingIdAndIsDeleteFalseOrderByInvoiceDateAsc(Integer companyId, Long shiftingId);

    List<Invoice> findByCompanyIdAndQuotationIdAndIsDeleteFalseOrderByInvoiceDateAsc(Integer companyId, Long quotationId);
}
