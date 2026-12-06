package com.cargosetu.customer.entity;

import com.fasterxml.jackson.annotation.JsonBackReference;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;

@Entity
@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
@Table(name = "tblm_shifting")
public class Shifting {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "shifting_id")
    private Long shiftingId;

    @Column(name = "staff_id")
    private Long staffId;

    @Column(name = "shift_completed")
    private boolean isShiftCompleted = false;

    @Column(name = "shift_from_city")
    private String shiftFromCity;

    @Column(name = "shift_to_city")
    private String shiftToCity;

    @Column(name = "to_address")
    private String toAddress;

    @Column(name = "from_address")
    private String fromAddress;

    @Column(name = "shifting_type")
    private String shiftingType;

    @Column(name = "shifting_Date")
    private LocalDate shiftingStartDate;

    @Column(name = "shift_reach_date")
    private LocalDate shiftReachedDate;

    @Column(name = "shift_completed_by")
    private String shiftCompletedBy;

    @Column(name = "shift_complted_by_id")
    private Long shiftCompletedById;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id")
    private Customer customer;

    @OneToOne(cascade = CascadeType.ALL)
    @JoinColumn(name = "charge_id", referencedColumnName = "charge_id")
    private Charges charge;

    @Column(name = "shift_status")
    private String shiftStatus;

    @Column(name = "shift_actual_reach_date")
    private LocalDate shiftActualReachedDate;
    private Integer companyId;

    @Column(name = "token_money")
    private Double tokenMoney;

    // ── Move details (Phase B) ───────────────────────────────────────
    @Column(name = "from_floor")
    private Integer fromFloor;

    @Column(name = "to_floor")
    private Integer toFloor;

    @Column(name = "from_lift")
    private Boolean fromLift;

    @Column(name = "to_lift")
    private Boolean toLift;

    @Column(name = "from_pincode", length = 10)
    private String fromPincode;

    @Column(name = "to_pincode", length = 10)
    private String toPincode;

    @Column(name = "from_state", length = 100)
    private String fromState;

    @Column(name = "to_state", length = 100)
    private String toState;

    @Column(name = "from_state_code", length = 2)
    private String fromStateCode;

    @Column(name = "to_state_code", length = 2)
    private String toStateCode;

    /** Area / locality / colony of the pickup address. */
    @Column(name = "from_area", length = 150)
    private String fromArea;

    @Column(name = "to_area", length = 150)
    private String toArea;

    @Column(name = "from_country", length = 100)
    private String fromCountry;

    @Column(name = "to_country", length = 100)
    private String toCountry;

    @Column(name = "survey_date")
    private LocalDate surveyDate;

    /** The quotation the customer accepted for this move (Phase C). */
    @Column(name = "accepted_quotation_id")
    private Long acceptedQuotationId;
}
