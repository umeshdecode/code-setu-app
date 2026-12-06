package com.cargosetu.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class DriverSelfProfileDto {
    private Long driverId;
    private String name;
    private String phoneNumber;
    private String email;
    private String licenseNumber;
    private LocalDate licenseExpiryDate;
    private String address;
    private String status;
    private Integer companyId;
    private String companyName;
}
