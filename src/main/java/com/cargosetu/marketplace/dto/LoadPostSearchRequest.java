package com.cargosetu.marketplace.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import com.cargosetu.marketplace.enums.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LoadPostSearchRequest {
    private String originCity;
    private String destinationCity;
    private LocalDateTime pickupFrom;
    private LocalDateTime pickupTo;
    private LocalDateTime pickupDate;
    private CargoType cargoType;
    private Double minWeight;
    private Double maxWeight;
    private String requiredTruckType;
    private Double requiredTruckLength;
    private String requiredBodyType;
    /** VEHICLE_BODY_TYPE codes; a load matches any of them. */
    private List<String> bodyTypes;
    /** VEHICLE_LENGTH codes; a load matches any of them. */
    private List<String> lengthCodes;
    private BigDecimal minPrice;
    private BigDecimal maxPrice;
    private PaymentTermType paymentTerms;
    private Boolean verifiedOnly;
    /** Radius search around the pickup point (used when both are supplied). */
    private Double originLat;
    private Double originLng;
    private Double radiusKm;
    /** Include the caller's own company's loads (default false). */
    private Boolean includeOwn;
    /** Include loads whose pickup date has passed (default false). */
    private Boolean includePastPickups;
    @Builder.Default private Integer page = 0;
    @Builder.Default private Integer size = 20;
    @Builder.Default private String sortBy = "createdAt";
    @Builder.Default private String sortDir = "desc";
}
