package com.cargosetu.marketplace.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.marketplace.dto.CreateOfferRequest;
import com.cargosetu.marketplace.dto.OfferResponse;
import com.cargosetu.marketplace.dto.PriceBreakupResponse;
import com.cargosetu.marketplace.entity.*;
import com.cargosetu.marketplace.enums.ListingStatus;
import com.cargosetu.marketplace.enums.ListingType;
import com.cargosetu.marketplace.enums.OfferStatus;
import com.cargosetu.marketplace.enums.PaymentTermType;
import com.cargosetu.marketplace.mapper.OfferMapper;
import com.cargosetu.marketplace.repository.*;
import com.cargosetu.model.OptionItem;
import com.cargosetu.repo.CompanyRepository;
import com.cargosetu.repo.StaffRepository;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import com.cargosetu.utils.OptionLists;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Marketplace M1: price breakup, platform fee slabs, bid limits, instant booking, truck types. */
class MarketplaceM1Test {

    private PlatformFeeSlabRepository feeRepo;
    private MarketplaceConfigRepository configRepo;
    private PriceBreakupService pricing;

    @BeforeEach
    void setUp() {
        feeRepo = mock(PlatformFeeSlabRepository.class);
        configRepo = mock(MarketplaceConfigRepository.class);
        when(configRepo.findByConfigKey(anyString())).thenReturn(Optional.empty());
        when(feeRepo.findByActiveTrueOrderByMinFreightAsc()).thenReturn(List.of(
                slab("0", "10000", "FLAT", "200", null, null),
                slab("10000", "30000", "FLAT", "500", null, null),
                slab("30000", "60000", "FLAT", "1000", null, null),
                slab("60000", null, "PERCENT", "2", "1200", "2500")));
        pricing = new PriceBreakupService(feeRepo, new MarketplaceSettings(configRepo), mock(TruckPostRepository.class));
    }

    private static PlatformFeeSlab slab(String min, String max, String type, String value, String minFee, String maxFee) {
        return PlatformFeeSlab.builder().minFreight(new BigDecimal(min)).maxFreight(max == null ? null : new BigDecimal(max))
                .feeType(type).feeValue(new BigDecimal(value)).minFee(minFee == null ? null : new BigDecimal(minFee))
                .maxFee(maxFee == null ? null : new BigDecimal(maxFee)).payer("TRANSPORTER").active(true).build();
    }

    private void setting(String key, String value) {
        when(configRepo.findByConfigKey(key)).thenReturn(Optional.of(MarketplaceConfig.builder().configKey(key).configValue(value).build()));
    }

    private static MarketplaceListing loadListing(String asking, Boolean instant) {
        MarketplaceListing listing = new MarketplaceListing();
        listing.setId(10L);
        listing.setCompanyId(1);
        listing.setType(ListingType.LOAD_POST);
        listing.setStatus(ListingStatus.PUBLISHED);
        listing.setValidUntil(LocalDateTime.now().plusDays(1));
        LoadPost load = new LoadPost();
        load.setAskingPrice(asking == null ? null : new BigDecimal(asking));
        load.setInstantBook(instant);
        load.setPaymentTerms(PaymentTermType.ADVANCE_PERCENT);
        load.setAdvancePercentage(80);
        load.setListing(listing);
        listing.setLoadPost(load);
        return listing;
    }

    @Test
    void breakupLikeTheLoadBoardApps() {
        PriceBreakupResponse b = pricing.breakup(new BigDecimal("33100"), PaymentTermType.ADVANCE_PERCENT, 80, null);
        assertEquals(new BigDecimal("33100"), b.getFreight());
        assertEquals(80, b.getAdvancePercent());
        assertEquals(new BigDecimal("26480"), b.getAdvanceAmount());
        assertEquals(new BigDecimal("6620"), b.getBalanceAmount());
        assertEquals(new BigDecimal("1000"), b.getPlatformFee());
        assertEquals("TRANSPORTER", b.getPlatformFeePayer());
        assertEquals(new BigDecimal("32100"), b.getTransporterReceives());
        assertEquals(new BigDecimal("33100"), b.getShipperPays());
        assertEquals(24, b.getAdvanceDueHours());
        assertEquals(48, b.getBalanceDueHours());
        assertEquals(100, b.getBidStep());
    }

    @Test
    void percentSlabKeepsWithinMinAndMaxFee() {
        assertEquals(new BigDecimal("1500"), pricing.platformFee(new BigDecimal("75000"), null));
        assertEquals(new BigDecimal("2500"), pricing.platformFee(new BigDecimal("200000"), null));
        assertEquals(new BigDecimal("1200"), pricing.platformFee(new BigDecimal("60000"), null));
        assertEquals(new BigDecimal("200"), pricing.platformFee(new BigDecimal("9999"), null));
    }

    @Test
    void feeCanBeSwitchedOff() {
        setting(MarketplaceSettings.PLATFORM_FEE_ENABLED, "false");
        PriceBreakupResponse b = pricing.breakup(new BigDecimal("33100"), null, null, null);
        assertEquals(BigDecimal.ZERO, b.getPlatformFee());
        assertEquals(new BigDecimal("33100"), b.getTransporterReceives());
    }

    @Test
    void paymentTermsDecideTheAdvance() {
        assertEquals(0, pricing.breakup(new BigDecimal("10000"), PaymentTermType.TO_PAY, 80, null).getAdvancePercent());
        assertEquals(0, pricing.breakup(new BigDecimal("10000"), PaymentTermType.TO_PAY, 80, null).getAdvanceDueHours());
        assertEquals(100, pricing.breakup(new BigDecimal("10000"), PaymentTermType.FULL_ADVANCE, null, null).getAdvancePercent());
        setting(MarketplaceSettings.ADVANCE_DEFAULT_PERCENT, "60");
        assertEquals(60, pricing.breakup(new BigDecimal("10000"), null, null, null).getAdvancePercent());
    }

    @Test
    void listingGivesAskingRateInstantBookAndBidLimits() {
        setting(MarketplaceSettings.BID_STEP, "500");
        PriceBreakupResponse b = pricing.breakup(null, null, null, loadListing("20000", null));
        assertEquals(new BigDecimal("20000"), b.getAskingPrice());
        assertTrue(b.getInstantBook());
        assertEquals(new BigDecimal("14000"), b.getMinBid());
        assertEquals(new BigDecimal("30000"), b.getMaxBid());
        assertEquals(500, b.getBidStep());
        assertEquals(80, b.getAdvancePercent(), "uses the load's own advance %");
        assertFalse(pricing.instantBookOn(loadListing("20000", false)));
        assertFalse(pricing.instantBookOn(loadListing(null, true)), "no asking rate, nothing to book at");
    }

    @Nested
    class Offers {
        private MarketplaceOfferRepository offerRepository;
        private MarketplaceBookingRepository bookingRepository;
        private BookingService bookingService;
        private OfferService offerService;
        private MarketplaceListing listing;

        @BeforeEach
        void setUpOffers() {
            offerRepository = mock(MarketplaceOfferRepository.class);
            bookingRepository = mock(MarketplaceBookingRepository.class);
            bookingService = mock(BookingService.class);
            MarketplaceListingRepository listingRepository = mock(MarketplaceListingRepository.class);
            OfferMapper offerMapper = mock(OfferMapper.class);
            listing = loadListing("20000", true);
            when(listingRepository.findByIdWithLock(10L)).thenReturn(Optional.of(listing));
            when(offerRepository.findByListingIdAndStatus(anyLong(), any())).thenReturn(List.of());
            when(offerRepository.findById(anyLong())).thenReturn(Optional.empty());
            when(offerRepository.save(any())).thenAnswer(i -> {
                MarketplaceOffer o = i.getArgument(0);
                if (o.getId() == null) o.setId(7L);
                return o;
            });
            when(offerMapper.toEntity(any(CreateOfferRequest.class))).thenAnswer(i -> {
                CreateOfferRequest r = i.getArgument(0);
                MarketplaceOffer o = new MarketplaceOffer();
                o.setAmount(r.getAmount());
                return o;
            });
            when(offerMapper.toDto(any())).thenAnswer(i -> new OfferResponse());
            offerService = new OfferService(offerRepository, listingRepository, bookingRepository, offerMapper,
                    mock(MarketplaceAuditService.class), bookingService, mock(CompanyRepository.class),
                    mock(StaffRepository.class), pricing);
        }

        private GenericDataDTO bid(String amount) {
            LoggedInUser u = new LoggedInUser();
            u.setCompanyId(2);
            u.setStaffId(200L);
            return offerService.createOffer(u, 10L, CreateOfferRequest.builder().amount(new BigDecimal(amount)).build());
        }

        @Test
        void bidAtAskingRateBooksAtOnce() {
            MarketplaceBooking booking = new MarketplaceBooking();
            booking.setId(55L);
            booking.setBookingNumber("BK-1");
            when(bookingService.createBookingFromAcceptedOffer(any(), eq(listing), eq(2), any())).thenReturn(booking);

            GenericDataDTO result = bid("20000");

            assertEquals(CommonStatusCode.CREATED, result.getResponseCode());
            assertEquals("Booked at the asking rate. Booking BK-1 is confirmed.", result.getResponseMessege());
            OfferResponse dto = (OfferResponse) result.getData();
            assertEquals(55L, dto.getBookingId());
            assertTrue(dto.getInstantBooked());
            assertTrue(booking.getInstantBooked());
            ArgumentCaptor<MarketplaceOffer> saved = ArgumentCaptor.forClass(MarketplaceOffer.class);
            verify(offerRepository, atLeastOnce()).save(saved.capture());
            assertEquals(OfferStatus.ACCEPTED, saved.getValue().getStatus());
        }

        @Test
        void bidBelowAskingRateWaitsForTheShipper() {
            GenericDataDTO result = bid("18000");
            assertEquals(CommonStatusCode.CREATED, result.getResponseCode());
            assertEquals(ListingStatus.NEGOTIATING, listing.getStatus());
            verify(bookingService, never()).createBookingFromAcceptedOffer(any(), any(), any(), any());
        }

        @Test
        void bidAboveAskingRateWaitsForTheShipper() {
            // A higher rate must never book by itself: the poster has to see and accept it.
            GenericDataDTO result = bid("22000");
            assertEquals(CommonStatusCode.CREATED, result.getResponseCode());
            assertEquals(ListingStatus.NEGOTIATING, listing.getStatus());
            verify(bookingService, never()).createBookingFromAcceptedOffer(any(), any(), any(), any());
        }

        @Test
        void fixedPriceTakesOnlyTheAskingRate() {
            listing.getLoadPost().setPriceNegotiable(false);
            GenericDataDTO other = bid("20100");
            assertEquals(CommonStatusCode.FAIL, other.getResponseCode());
            assertEquals("This post has a fixed price. You can only book at Rs 20000", other.getResponseMessege());
            verify(offerRepository, never()).save(any());
            assertFalse(pricing.breakup(null, null, null, listing).getPriceNegotiable());
            assertEquals(new BigDecimal("20000"), pricing.bidLimits(listing)[0]);
            assertEquals(new BigDecimal("20000"), pricing.bidLimits(listing)[1]);
        }

        @Test
        void instantBookOffMeansShipperDecides() {
            listing.getLoadPost().setInstantBook(false);
            bid("20000");
            verify(bookingService, never()).createBookingFromAcceptedOffer(any(), any(), any(), any());
        }

        @Test
        void bidsOutsideTheLimitsAreRefused() {
            GenericDataDTO low = bid("13999");
            assertEquals(CommonStatusCode.FAIL, low.getResponseCode());
            assertEquals("Your offer is too low. The lowest offer allowed is Rs 14000", low.getResponseMessege());
            GenericDataDTO high = bid("30001");
            assertEquals(CommonStatusCode.FAIL, high.getResponseCode());
            verify(offerRepository, never()).save(any());
        }
    }

    @Nested
    class Trucks {
        private VehicleCatalog catalog;

        @BeforeEach
        void setUpCatalog() {
            OptionListService options = mock(OptionListService.class);
            when(options.list(OptionLists.VEHICLE_LENGTH)).thenReturn(List.of(
                    option(OptionLists.VEHICLE_LENGTH, "L_7_10", "7-10 ft", "{\"minFt\":7,\"maxFt\":10.99}"),
                    option(OptionLists.VEHICLE_LENGTH, "L_19_22", "19-22 ft", "{\"minFt\":18,\"maxFt\":22.99}")));
            when(options.isValid(eq(OptionLists.VEHICLE_BODY_TYPE), eq("OPEN_TRUCK"))).thenReturn(true);
            when(options.isValid(eq(OptionLists.VEHICLE_LENGTH), eq("L_19_22"))).thenReturn(true);
            when(options.labelOf(OptionLists.VEHICLE_BODY_TYPE, "OPEN_TRUCK")).thenReturn("Open");
            when(options.labelOf(OptionLists.VEHICLE_LENGTH, "L_19_22")).thenReturn("19-22 ft");
            catalog = new VehicleCatalog(options);
        }

        private OptionItem option(String list, String code, String label, String meta) {
            OptionItem o = new OptionItem();
            o.setListCode(list);
            o.setCode(code);
            o.setLabel(label);
            o.setMetaJson(meta);
            return o;
        }

        @Test
        void lengthBucketFromFeet() {
            assertEquals("L_19_22", catalog.lengthCodeForFeet(22.0));
            assertEquals("L_7_10", catalog.lengthCodeForFeet(8.0));
            assertNull(catalog.lengthCodeForFeet(14.0));
            assertNull(catalog.lengthCodeForFeet(null));
        }

        @Test
        void readableLabel() {
            assertEquals("Open · 19-22 ft", catalog.label("OPEN_TRUCK", "L_19_22"));
            assertEquals("Open", catalog.label("OPEN_TRUCK", null));
            assertNull(catalog.label("Open / Container", null));
        }
    }
}
