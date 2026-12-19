package com.cargosetu.marketplace.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

/** Everything the order screen needs to follow one trip: six steps, where the truck is and who to call. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TripTrackingResponse {
    private Long tripId;
    private String tripNumber;
    private Long bookingId;
    private String bookingNumber;
    /** Detailed trip status (e.g. LOADING_STARTED). */
    private String status;
    /** Current step 1..6 (0 when cancelled). */
    private Integer step;
    /** DELAYED / BREAKDOWN / ACCIDENT / DISPUTED / CANCELLED, when the trip is in one. */
    private String exception;
    private List<Step> steps;

    private String startCity;
    private String startAddress;
    private Double startLat;
    private Double startLng;
    private String endCity;
    private String endAddress;
    private Double endLat;
    private Double endLng;

    private String vehicleNumber;
    private String driverName;
    private String driverPhone;

    /** False for the shipper before loading is complete; the app then says when tracking starts. */
    private Boolean locationShared;
    private Double lat;
    private Double lng;
    private Float accuracy;
    private String locationSource;
    private LocalDateTime locationAt;
    /** Minutes since the last location; null when none. */
    private Long minutesSinceLocation;
    /** True when the phone has gone quiet for more than marketplace_config tracking.stale.minutes during the trip. */
    private Boolean locationStale;
    /** True when the viewer's company runs the truck. */
    private Boolean transporterView;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Step {
        private Integer number;
        private String code;
        private Boolean done;
        private Boolean current;
        private LocalDateTime at;
    }
}
