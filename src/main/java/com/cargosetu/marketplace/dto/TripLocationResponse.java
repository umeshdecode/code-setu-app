package com.cargosetu.marketplace.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TripLocationResponse {
    private Long tripId;
    private Long vehicleId;
    private Double lat;
    private Double lng;
    private Float accuracy;
    private String source;
    private LocalDateTime capturedAt;
}
