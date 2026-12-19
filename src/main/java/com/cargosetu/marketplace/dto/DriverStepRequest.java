package com.cargosetu.marketplace.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** A driver marks the next trip step: REACHED_LOADING, LOADING_COMPLETED, IN_TRANSIT, REACHED_UNLOADING or DELIVERED. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DriverStepRequest {
    @NotBlank private String step;
    private Double lat;
    private Double lng;
    private String remarks;
}
