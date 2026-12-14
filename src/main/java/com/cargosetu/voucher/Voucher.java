package com.cargosetu.voucher;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Payment voucher (Phase G4): money paid out for a trip or job, e.g. driver advance, diesel, toll, hamali. */
@Entity
@Table(name = "tbl_voucher")
@Getter
@Setter
@NoArgsConstructor
public class Voucher {
    public static final String ACTIVE = "ACTIVE";
    public static final String CANCELLED = "CANCELLED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "voucher_id")
    private Long voucherId;
    @Column(name = "uuid", nullable = false, unique = true, length = 36)
    private String uuid;
    @Column(name = "company_id", nullable = false)
    private Integer companyId;
    @Column(name = "voucher_no", length = 30)
    private String voucherNo;
    @Column(name = "voucher_date")
    private LocalDate voucherDate;
    /** VOUCHER_TYPE option code. */
    @Column(name = "voucher_type", length = 30)
    private String voucherType;
    @Column(name = "paid_to", length = 150)
    private String paidTo;
    @Column(name = "paid_to_phone", length = 20)
    private String paidToPhone;
    @Column(name = "amount")
    private BigDecimal amount;
    /** PAYMENT_MODE option code. */
    @Column(name = "payment_mode", length = 30)
    private String paymentMode;
    @Column(name = "reference_no", length = 60)
    private String referenceNo;
    @Column(name = "lr_id")
    private Long lrId;
    @Column(name = "challan_id")
    private Long challanId;
    @Column(name = "trip_id")
    private Long tripId;
    @Column(name = "shifting_id")
    private Long shiftingId;
    @Column(name = "vehicle_no", length = 20)
    private String vehicleNo;
    @Column(name = "narration", length = 500)
    private String narration;
    @Column(name = "status", length = 20)
    private String status;
    @Column(name = "cancel_note", length = 500)
    private String cancelNote;
    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;
    @Column(name = "created_by")
    private Long createdBy;
    @Column(name = "created_at")
    private LocalDateTime createdAt;
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
