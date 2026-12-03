package com.cargosetu.model;

import com.cargosetu.dto.VehicleDto;
import com.cargosetu.entity.VehicleModel;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import lombok.Data;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Data
@Table(name = "vehicles")
public class Vehicle {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id")
    private Integer companyId;

    @NotNull(message = "Staff ID is mandatory")
    @Column(name = "staff_id")
    private Long staffId;

    @NotBlank(message = "Chassis number is mandatory")
    @Column(unique = true, nullable = false)
    private String chassisNumber;

    @NotBlank(message = "Engine number is mandatory")
    @Column(unique = true, nullable = false)
    private String engineNumber;

    @PositiveOrZero(message = "Mileage must be zero or positive")
    private Double mileage;

    @NotBlank(message = "Registration number is mandatory")
    @Size(min = 5, max = 20, message = "Registration number length invalid")
    @Column(unique = true, nullable = false)
    private String registrationNumber;

    @Column(name = "vehicle_number")
    private String vehicleNo;

    @NotBlank(message = "Vehicle type is mandatory")
    private String vehicleType; // e.g., TRUCK, VAN, LCV

    @NotBlank(message = "Model is mandatory")
    private String model;

    @NotBlank(message = "Manufacturer is mandatory")
    private String manufacturer;

    @NotNull(message = "Capacity is mandatory")
    @Min(value = 1, message = "Capacity must be at least 1kg")
    private Integer capacityKg;

    @Pattern(regexp = "AVAILABLE|ON_TRIP|MAINTENANCE|OUT_OF_SERVICE",
            message = "Invalid vehicle status")
    private String status;

    @NotNull(message = "Insurance expiry date is required")
    @Future(message = "Insurance must not be expired for new entries")
    private LocalDate insuranceExpiryDate;

    @NotNull(message = "Pollution expiry date is required")
    @Future(message = "Pollution certificate must not be expired")
    private LocalDate pollutionExpiryDate;

    @Pattern(regexp = "DIESEL|PETROL|ELECTRIC|CNG", message = "Invalid fuel type")
    private String fuelType;

    @PastOrPresent(message = "Registration date cannot be in the future")
    private LocalDate registrationDate;

    private String currentLocation;

    @Column(name = "truck_type")
    private String truckType; // e.g., OPEN_TRUCK, CONTAINER, LCV, TIPPER, TANKER, TRAILER

    @Column(name = "body_type")
    private String bodyType; // e.g., LCV_OPEN, LCV_CONTAINER, OPEN_FULL_BODY, CLOSED_CONTAINER

    @Column(name = "truck_length_feet")
    private Double truckLengthFeet; // e.g., 17.0, 19.0, 32.0

    @Column(name = "length_option")
    private String lengthOption; // e.g., "17 Feet", "19 Feet", "32 Feet SXL"

    @Column(name = "wheeler_count")
    private Integer wheelerCount; // e.g., 4, 6, 14, 18

    @Column(name = "wheeler_option")
    private String wheelerOption; // e.g., "4 Wheeler", "6 Wheeler", "14 Wheeler"

    @Column(name = "passing_capacity_tons")
    private Double passingCapacityTons; // e.g., 24.5, 15.0

    @Column(name = "passing_capacity_option")
    private String passingCapacityOption; // e.g., "24-25 Ton", "15 Ton"

    @CreationTimestamp
    @Column(updatable = false)
    private LocalDateTime createdAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vehicle_model_id")
    private VehicleModel vehicleModel;

    @UpdateTimestamp
    private LocalDateTime updatedAt;

    public Vehicle(VehicleDto dto) {
        if (dto == null) {
            return;
        }

        this.id = dto.getId();
        this.staffId = dto.getStaffId();
        this.chassisNumber = dto.getChassisNumber();
        this.engineNumber = dto.getEngineNumber();
        this.mileage = dto.getMileage();
        this.registrationNumber = dto.getRegistrationNumber();
        this.vehicleType = dto.getVehicleType();
        this.model = dto.getModel();
        this.manufacturer = dto.getManufacturer();
        this.capacityKg = dto.getCapacityKg();
        this.status = dto.getStatus();
        this.insuranceExpiryDate = dto.getInsuranceExpiryDate();
        this.fuelType = dto.getFuelType();
        this.registrationDate = dto.getRegistrationDate();
        this.pollutionExpiryDate = dto.getPollutionExpiryDate();
        this.currentLocation = dto.getCurrentLocation();
        this.truckType = dto.getTruckType();
        this.bodyType = dto.getBodyType();
        this.truckLengthFeet = dto.getTruckLengthFeet();
        this.lengthOption = dto.getLengthOption();
        this.wheelerCount = dto.getWheelerCount();
        this.wheelerOption = dto.getWheelerOption();
        this.passingCapacityTons = dto.getPassingCapacityTons();
        this.passingCapacityOption = dto.getPassingCapacityOption();
    }

    public Vehicle() {

    }
}
