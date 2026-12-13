package com.cargosetu.links;

import java.math.BigDecimal;
import java.time.LocalDate;

/** A short view of a linked document, enough for the apps to show it and open it. */
public record DocRef(String type, String typeLabel, Long id, String uuid, String number, LocalDate date,
                     String status, String statusLabel, BigDecimal amount) {
    public DocRef withTypeLabel(String label) {
        return new DocRef(type, label, id, uuid, number, date, status, statusLabel, amount);
    }
}
