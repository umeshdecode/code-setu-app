package com.cargosetu.lr.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Trip sheet of one challan (one truck, one trip): LRs carried and their freight, kilometres and diesel,
 * expenses from vouchers (on the challan or its LRs), the hire of a hired truck, and the profit.
 */
@Data
public class TripSheetData {
    private String challanUuid;
    private String challanNo;
    private LocalDate challanDate;
    private String status;
    private String vehicleNo;
    private boolean hired;
    private String driverName;
    private String fromCity;
    private String toCity;
    private Integer startKm;
    private Integer endKm;
    private Integer kms;
    private BigDecimal dieselLitres;
    /** Kilometres per litre, when both are known. */
    private BigDecimal mileage;
    private List<Lr> lrs = new ArrayList<>();
    private BigDecimal income;
    /** Lorry hire of a hired truck (0 for own trucks). */
    private BigDecimal hireCost;
    private List<Expense> expenses = new ArrayList<>();
    private BigDecimal totalExpenses;
    /** income − hire − expenses. */
    private BigDecimal profit;

    @Data
    public static class Lr {
        private String uuid;
        private String lrNo;
        private LocalDate lrDate;
        private String consignor;
        private String consignee;
        private String toCity;
        private Integer packages;
        private BigDecimal weight;
        private BigDecimal freight;
    }

    /** Voucher totals by head (VOUCHER_TYPE). */
    @Data
    public static class Expense {
        private String type;
        private String typeLabel;
        private int count;
        private BigDecimal amount;
    }

    /** What the app sends to update the readings. */
    @Data
    public static class Readings {
        private Integer startKm;
        private Integer endKm;
        private BigDecimal dieselLitres;
    }
}
