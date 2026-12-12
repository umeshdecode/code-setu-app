package com.cargosetu.invoice.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Money received from a customer (a money receipt). It can be split across invoices through
 * {@link PaymentAllocation}; whatever is not allocated is an advance on the customer's account.
 * Status (RECEIPT_STATUS): RECEIVED, BOUNCED, CANCELLED. Only RECEIVED payments count.
 */
@Entity(name = "InvoicePayment")
@Table(name = "tbl_payment")
@Getter
@Setter
@NoArgsConstructor
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "payment_id")
    private Long paymentId;

    @Column(name = "uuid", nullable = false, unique = true, length = 36)
    private String uuid;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "customer_id")
    private Long customerId;
    /** Name printed on the receipt. */
    @Column(name = "party_name", length = 200)
    private String partyName;
    @Column(name = "receipt_no", length = 30)
    private String receiptNo;
    @Column(name = "receipt_date")
    private LocalDate receiptDate;
    /** Money actually received. */
    @Column(name = "amount", nullable = false)
    private BigDecimal amount;
    /** Tax deducted at source by the customer; settles invoices like money does. */
    @Column(name = "tds_amount")
    private BigDecimal tdsAmount;
    /** PAYMENT_MODE option code. */
    @Column(name = "mode", length = 30)
    private String mode;
    @Column(name = "reference_no", length = 60)
    private String referenceNo;
    @Column(name = "cheque_date")
    private LocalDate chequeDate;
    @Column(name = "bank_name", length = 150)
    private String bankName;
    /** RECEIPT_STATUS option code. */
    @Column(name = "status", nullable = false, length = 20)
    private String status;
    @Column(name = "shifting_id")
    private Long shiftingId;
    @Column(name = "quotation_id")
    private Long quotationId;
    @Column(name = "notes", length = 500)
    private String notes;
    @Column(name = "company_snapshot", columnDefinition = "TEXT")
    private String companySnapshot;
    @Column(name = "bounced_at")
    private LocalDateTime bouncedAt;
    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;
    @Column(name = "cancel_note", length = 500)
    private String cancelNote;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @OneToMany(mappedBy = "payment", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    private List<PaymentAllocation> allocations = new ArrayList<>();

    /** Money plus TDS: what this receipt can settle. */
    public BigDecimal settles() {
        return (amount == null ? BigDecimal.ZERO : amount).add(tdsAmount == null ? BigDecimal.ZERO : tdsAmount);
    }

    public BigDecimal allocated() {
        return allocations.stream().map(PaymentAllocation::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** What is left as an advance on the customer's account. */
    public BigDecimal unallocated() {
        return settles().subtract(allocated());
    }

    public void addAllocation(Long invoiceId, BigDecimal amount) {
        for (PaymentAllocation a : allocations) {
            if (a.getInvoiceId().equals(invoiceId)) {
                a.setAmount(a.getAmount().add(amount));
                return;
            }
        }
        PaymentAllocation a = new PaymentAllocation();
        a.setPayment(this);
        a.setInvoiceId(invoiceId);
        a.setAmount(amount);
        allocations.add(a);
    }
}
