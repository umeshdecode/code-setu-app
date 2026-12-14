package com.cargosetu.runsheet;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** One LR on a run sheet: where it goes, what to collect, and what happened. */
@Entity
@Table(name = "tbl_run_sheet_stop")
@Getter
@Setter
@NoArgsConstructor
public class RunSheetStop {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "stop_id")
    private Long stopId;
    @Column(name = "sort_order")
    private Integer sortOrder;
    @Column(name = "lr_id", nullable = false)
    private Long lrId;
    @Column(name = "lr_no", length = 40)
    private String lrNo;
    @Column(name = "consignee_name", length = 200)
    private String consigneeName;
    @Column(name = "consignee_phone", length = 20)
    private String consigneePhone;
    @Column(name = "address", length = 500)
    private String address;
    @Column(name = "packages")
    private Integer packages;
    @Column(name = "weight", precision = 12, scale = 2)
    private BigDecimal weight;
    /** To-Pay freight still due on the LR, to collect at the door. */
    @Column(name = "to_collect", precision = 14, scale = 2)
    private BigDecimal toCollect;
    /** RUN_SHEET_RESULT option code; PENDING until the driver reports. */
    @Column(name = "result", length = 30)
    private String result;
    @Column(name = "collected", precision = 14, scale = 2)
    private BigDecimal collected;
    @Column(name = "received_by", length = 150)
    private String receivedBy;
    @Column(name = "note", length = 300)
    private String note;
    @Column(name = "reported_at")
    private LocalDateTime reportedAt;
}
