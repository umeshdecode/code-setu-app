package com.cargosetu.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

/** One header badge: a COMPANY_BADGE code, optional certificate number and expiry. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CompanyBadgeDTO {
    private String badgeCode;
    @Size(max = 100)
    private String certificateNo;
    @JsonFormat(pattern = "yyyy-MM-dd")
    @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE)
    private LocalDate validTill;
    /** Read-only: the option label in the caller's language. */
    private String label;
}
