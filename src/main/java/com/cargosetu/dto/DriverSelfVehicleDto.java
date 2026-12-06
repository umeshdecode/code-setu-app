package com.cargosetu.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class DriverSelfVehicleDto {
    private Long vehicleId;
    private String registrationNumber;
    private String vehicleType;
    private String model;
    private String manufacturer;
    private Integer capacityKg;
    private String status;
    private String truckType;
    private String bodyType;
    private String currentLocation;
}
