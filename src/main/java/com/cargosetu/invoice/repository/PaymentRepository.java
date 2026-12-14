package com.cargosetu.invoice.repository;

import com.cargosetu.invoice.entity.Payment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long>, JpaSpecificationExecutor<Payment> {

    Optional<Payment> findByUuid(String uuid);

    /** Receipts recorded against a move (advances). */
    List<Payment> findByCompanyIdAndShiftingIdOrderByReceiptDateAsc(Integer companyId, Long shiftingId);

    /** Received payments that paid part of this invoice. */
    @Query("select distinct p from InvoicePayment p join p.allocations a where a.invoiceId = :invoiceId order by p.receiptDate asc, p.paymentId asc")
    List<Payment> findByInvoiceId(@Param("invoiceId") Long invoiceId);

    /** A customer's received payments, oldest first (to use their advances). */
    @Query("select p from InvoicePayment p where p.companyId = :companyId and p.customerId = :customerId and p.status = 'RECEIVED' "
            + "order by p.receiptDate asc, p.paymentId asc")
    List<Payment> findReceivedForCustomer(@Param("companyId") Integer companyId, @Param("customerId") Long customerId);

    @Query("select coalesce(sum(p.amount), 0) from InvoicePayment p where p.companyId = :companyId and p.status = 'RECEIVED' "
            + "and p.receiptDate >= :from and p.receiptDate <= :to")
    java.math.BigDecimal sumReceived(@Param("companyId") Integer companyId, @Param("from") LocalDate from, @Param("to") LocalDate to);
}
