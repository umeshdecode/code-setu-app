package com.cargosetu.dto;

import com.cargosetu.model.TripStatus;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class DriverSelfTripDto {
    private Long tripId;
    private String tripNumber;
    private TripStatus status;
    private LocalDateTime plannedStartTime;
    private LocalDateTime actualStartTime;
    private String remarks;

    // Load/route detail — sourced from the trip's linked Shifting, which is the load record.
    private String fromCity;
    private String toCity;
    private String fromAddress;
    private String toAddress;
    private String customerName;

    private Long vehicleId;
    private String vehicleRegistrationNumber;
}
