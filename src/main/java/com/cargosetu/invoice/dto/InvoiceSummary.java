package com.cargosetu.invoice.dto;

import java.math.BigDecimal;

/** Dashboard numbers: what customers owe and what came in this month. */
public record InvoiceSummary(BigDecimal outstanding, long openCount, BigDecimal overdue, long overdueCount,
                             BigDecimal billedThisMonth, BigDecimal receivedThisMonth) {
}
