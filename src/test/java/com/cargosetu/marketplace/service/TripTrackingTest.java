package com.cargosetu.marketplace.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.marketplace.dto.DriverLocationBatchRequest;
import com.cargosetu.marketplace.dto.DriverStepRequest;
import com.cargosetu.marketplace.dto.TripEventRequest;
import com.cargosetu.marketplace.dto.TripTrackingResponse;
import com.cargosetu.marketplace.entity.MarketplaceBooking;
import com.cargosetu.marketplace.entity.MarketplaceTrip;
import com.cargosetu.marketplace.entity.MktTripLocationHistory;
import com.cargosetu.marketplace.enums.MarketplaceTripStatus;
import com.cargosetu.marketplace.repository.*;
import com.cargosetu.marketplace.util.TripSteps;
import com.cargosetu.model.Driver;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.repo.VehicleRepository;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Marketplace M2: six trip steps, driver-phone locations, auto steps near loading / unloading. */
class TripTrackingTest {

    private MarketplaceTripRepository trips;
    private TripEventRepository events;
    private MktTripLocationHistoryRepository locations;
    private MarketplaceBookingRepository bookings;
    private DriverRepository drivers;
    private MarketplaceTripService tripService;
    private TripTrackingService service;
    private MarketplaceTrip trip;
    private LoggedInUser driverUser;

    @BeforeEach
    void setUp() {
        trips = mock(MarketplaceTripRepository.class);
        events = mock(TripEventRepository.class);
        locations = mock(MktTripLocationHistoryRepository.class);
        bookings = mock(MarketplaceBookingRepository.class);
        drivers = mock(DriverRepository.class);
        tripService = mock(MarketplaceTripService.class);
        MarketplaceConfigRepository config = mock(MarketplaceConfigRepository.class);
        when(config.findByConfigKey(anyString())).thenReturn(Optional.empty());
        service = new TripTrackingService(trips, events, locations, bookings, drivers, mock(VehicleRepository.class),
                tripService, new MarketplaceSettings(config));

        // Pune (loading) to Ahmedabad (unloading)
        trip = MarketplaceTrip.builder().id(5L).bookingId(9L).driverId(70L).vehicleId(3L).companyId(20)
                .startCity("Pune").startLat(18.5204).startLng(73.8567)
                .endCity("Ahmedabad").endLat(23.0225).endLng(72.5714)
                .status(MarketplaceTripStatus.DRIVER_ASSIGNED).createdAt(LocalDateTime.now().minusHours(3)).build();
        when(trips.findById(5L)).thenReturn(Optional.of(trip));
        when(trips.findByBookingId(9L)).thenReturn(Optional.of(trip));
        when(events.findByTripIdOrderByCreatedAtAsc(5L)).thenReturn(List.of());
        MarketplaceBooking booking = MarketplaceBooking.builder().id(9L).bookingNumber("BK-9")
                .shipperCompanyId(10).transporterCompanyId(20).build();
        when(bookings.findById(9L)).thenReturn(Optional.of(booking));

        Driver driver = new Driver();
        driver.setId(70L);
        driver.setName("Ramesh");
        driver.setPhoneNumber("9876543210");
        driver.setPhoneCountryCode("+91");
        when(drivers.findByLoginStaffId(700L)).thenReturn(Optional.of(driver));
        when(drivers.findById(70L)).thenReturn(Optional.of(driver));
        driverUser = user(700L, 20);
        when(tripService.addTripEvent(any(), anyLong(), any())).thenAnswer(inv -> {
            GenericDataDTO ok = new GenericDataDTO();
            ok.setResponseCode(CommonStatusCode.SUCCESS);
            return ok;
        });
    }

    private static LoggedInUser user(Long staffId, Integer companyId) {
        LoggedInUser u = new LoggedInUser();
        u.setStaffId(staffId);
        u.setCompanyId(companyId);
        return u;
    }

    private static DriverLocationBatchRequest points(double lat, double lng) {
        return new DriverLocationBatchRequest(List.of(new DriverLocationBatchRequest.Point(lat, lng, 12f, null)));
    }

    @Test
    void nineteenStatusesFoldIntoSixSteps() {
        assertEquals(1, TripSteps.stepOf(MarketplaceTripStatus.DRIVER_ACCEPTED));
        assertEquals(2, TripSteps.stepOf(MarketplaceTripStatus.LOADING_STARTED));
        assertEquals(3, TripSteps.stepOf(MarketplaceTripStatus.LOADING_COMPLETED));
        assertEquals(4, TripSteps.stepOf(MarketplaceTripStatus.IN_TRANSIT));
        assertEquals(5, TripSteps.stepOf(MarketplaceTripStatus.UNLOADING_STARTED));
        assertEquals(6, TripSteps.stepOf(MarketplaceTripStatus.POD_UPLOADED));
        assertEquals(0, TripSteps.stepOf(MarketplaceTripStatus.CANCELLED));
        assertEquals(MarketplaceTripStatus.REACHED_DESTINATION, TripSteps.statusFor("reached_unloading"));
    }

    @Test
    void shipperSeesLocationOnlyAfterLoading() {
        MktTripLocationHistory last = new MktTripLocationHistory();
        last.setLat(18.6);
        last.setLng(73.9);
        last.setCapturedAt(LocalDateTime.now().minusMinutes(5));
        when(locations.findFirstByTripIdOrderByCapturedAtDesc(5L)).thenReturn(Optional.of(last));

        TripTrackingResponse shipper = (TripTrackingResponse) service.trackingForBooking(user(1L, 10), 9L).getData();
        assertFalse(shipper.getLocationShared());
        assertNull(shipper.getLat());
        assertEquals(1, shipper.getStep());
        assertTrue(shipper.getSteps().get(0).getCurrent());
        assertEquals("+919876543210", shipper.getDriverPhone());

        TripTrackingResponse owner = (TripTrackingResponse) service.trackingForBooking(user(2L, 20), 9L).getData();
        assertTrue(owner.getLocationShared());
        assertEquals(18.6, owner.getLat());
        assertTrue(owner.getTransporterView());

        trip.setStatus(MarketplaceTripStatus.IN_TRANSIT);
        TripTrackingResponse later = (TripTrackingResponse) service.trackingForBooking(user(1L, 10), 9L).getData();
        assertTrue(later.getLocationShared());
        assertEquals(4, later.getStep());
        assertFalse(later.getLocationStale());
    }

    @Test
    void otherCompaniesCannotTrack() {
        assertEquals(CommonStatusCode.NOT_FOUND, service.trackingForBooking(user(1L, 99), 9L).getResponseCode());
    }

    @Test
    void phoneNearLoadingPointMarksReachedLoading() {
        GenericDataDTO res = service.driverLocations(driverUser, 5L, points(18.5210, 73.8570));
        assertEquals(CommonStatusCode.SUCCESS, res.getResponseCode());
        verify(locations).saveAll(argThat(rows -> {
            var list = (List<MktTripLocationHistory>) rows;
            return list.size() == 1 && TripTrackingService.SOURCE_DRIVER_PHONE.equals(list.get(0).getSource());
        }));
        ArgumentCaptor<TripEventRequest> ev = ArgumentCaptor.forClass(TripEventRequest.class);
        verify(tripService).addTripEvent(eq(driverUser), eq(5L), ev.capture());
        assertEquals(MarketplaceTripStatus.REACHED_LOADING, ev.getValue().getNewStatus());
    }

    @Test
    void phoneFarFromPointsDoesNotChangeStep() {
        service.driverLocations(driverUser, 5L, points(20.0, 74.0));
        verify(tripService, never()).addTripEvent(any(), anyLong(), any());
    }

    @Test
    void phoneNearUnloadingWhileInTransitMarksReached() {
        trip.setStatus(MarketplaceTripStatus.IN_TRANSIT);
        service.driverLocations(driverUser, 5L, points(23.0230, 72.5720));
        ArgumentCaptor<TripEventRequest> ev = ArgumentCaptor.forClass(TripEventRequest.class);
        verify(tripService).addTripEvent(any(), eq(5L), ev.capture());
        assertEquals(MarketplaceTripStatus.REACHED_DESTINATION, ev.getValue().getNewStatus());
    }

    @Test
    void deliveredTripStopsTheTracker() {
        trip.setStatus(MarketplaceTripStatus.DELIVERED);
        GenericDataDTO res = service.driverLocations(driverUser, 5L, points(23.0, 72.5));
        assertEquals(false, ((Map<?, ?>) res.getData()).get("track"));
        verify(locations, never()).saveAll(any());
    }

    @Test
    void anotherDriverCannotSendOrMarkSteps() {
        Driver other = new Driver();
        other.setId(71L);
        when(drivers.findByLoginStaffId(701L)).thenReturn(Optional.of(other));
        assertEquals(CommonStatusCode.NOT_FOUND, service.driverLocations(user(701L, 20), 5L, points(18.52, 73.85)).getResponseCode());
        assertEquals(CommonStatusCode.NOT_FOUND,
                service.driverStep(user(701L, 20), 5L, new DriverStepRequest("LOADING_COMPLETED", null, null, null)).getResponseCode());
        assertEquals(CommonStatusCode.FORBIDDEN, service.driverTrips(user(5L, 20)).getResponseCode());
    }

    @Test
    void driverMarksLoadingCompleted() {
        GenericDataDTO res = service.driverStep(driverUser, 5L, new DriverStepRequest("LOADING_COMPLETED", 18.52, 73.85, null));
        assertEquals(CommonStatusCode.SUCCESS, res.getResponseCode());
        ArgumentCaptor<TripEventRequest> ev = ArgumentCaptor.forClass(TripEventRequest.class);
        verify(tripService).addTripEvent(eq(driverUser), eq(5L), ev.capture());
        assertEquals(MarketplaceTripStatus.LOADING_COMPLETED, ev.getValue().getNewStatus());
        assertNotNull(res.getData());
    }
}
