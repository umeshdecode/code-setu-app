package com.cargosetu.marketplace.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** Points a driver's phone collected, sent together (it may have been offline for a while). */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DriverLocationBatchRequest {
    @NotEmpty
    @Size(max = 500)
    @Valid
    private List<Point> points;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Point {
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") private Double lat;
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") private Double lng;
        private Float accuracy;
        /** When the phone took the point, epoch milliseconds. Missing = now. */
        private Long at;
    }
}
