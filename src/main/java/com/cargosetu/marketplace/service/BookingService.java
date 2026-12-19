package com.cargosetu.marketplace.service;

import com.cargosetu.config.dto.LoggedInUser;
import com.cargosetu.marketplace.dto.AssignVehicleDriverRequest;
import com.cargosetu.marketplace.dto.CreateBookingRequest;
import com.cargosetu.marketplace.entity.*;
import com.cargosetu.marketplace.enums.ListingStatus;
import com.cargosetu.marketplace.mapper.BookingItemMapper;
import com.cargosetu.marketplace.mapper.BookingMapper;
import com.cargosetu.marketplace.repository.BookingItemRepository;
import com.cargosetu.marketplace.repository.MarketplaceBookingRepository;
import com.cargosetu.marketplace.repository.MarketplaceListingRepository;
import com.cargosetu.marketplace.repository.MarketplaceOfferRepository;
import com.cargosetu.marketplace.repository.TruckPostRepository;
import com.cargosetu.repo.DriverRepository;
import com.cargosetu.repo.VehicleRepository;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@Slf4j
@RequiredArgsConstructor
public class BookingService {

    private final MarketplaceBookingRepository bookingRepository;
    private final MarketplaceListingRepository listingRepository;
    private final TruckPostRepository truckPostRepository;
    private final MarketplaceOfferRepository offerRepository;
    private final BookingItemRepository bookingItemRepository;
    private final BookingMapper bookingMapper;
    private final BookingItemMapper bookingItemMapper;
    private final PaymentService paymentService;
    private final MarketplaceTripService tripService;
    private final MarketplaceAuditService auditService;
    private final VehicleRepository vehicleRepository;
    private final DriverRepository driverRepository;
    private final PriceBreakupService priceBreakupService;

    private final com.cargosetu.repo.CompanyRepository companyRepository;

    @org.springframework.beans.factory.annotation.Value("${marketplace.booking-request-expiry-hours:24}")
    private long bookingRequestExpiryHours = 24;

    @Transactional
    public GenericDataDTO createBooking(LoggedInUser user, Long listingId, CreateBookingRequest request) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            if (user == null || user.getCompanyId() == null) {
                response.setResponseCode(CommonStatusCode.FORBIDDEN);
                response.setResponseMessege("User company context is required");
                return response;
            }
            if (request == null) {
                response.setResponseCode(CommonStatusCode.FAIL);
                response.setResponseMessege("Invalid booking request");
                return response;
            }
            if (request.getAgreedFreight() == null || request.getAgreedFreight().compareTo(java.math.BigDecimal.ZERO) <= 0) {
                response.setResponseCode(CommonStatusCode.FAIL);
                response.setResponseMessege("Agreed freight must be greater than zero");
                return response;
            }
            if (request.getRequestedCapacity() != null && request.getRequestedCapacity() <= 0) {
                response.setResponseCode(CommonStatusCode.FAIL);
                response.setResponseMessege("Requested capacity must be greater than zero");
                return response;
            }

            MarketplaceListing listing = listingRepository.findByIdWithLock(listingId).orElse(null);
            if (listing == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Listing not found");
                return response;
            }

            if (listing.getCompanyId() != null && listing.getCompanyId().equals(user.getCompanyId())) {
                response.setResponseCode(CommonStatusCode.FORBIDDEN);
                response.setResponseMessege("Cannot book your own listing");
                return response;
            }

            if (listing.getStatus() == ListingStatus.BOOKED
                    || listing.getStatus() == ListingStatus.CLOSED
                    || listing.getStatus() == ListingStatus.CANCELLED
                    || listing.getStatus() == ListingStatus.EXPIRED
                    || listing.getStatus() == ListingStatus.DRAFT) {
                response.setResponseCode(CommonStatusCode.CONFLICT);
                response.setResponseMessege("Listing is no longer available for booking");
                return response;
            }
            if (listing.getValidUntil() != null && listing.getValidUntil().isBefore(LocalDateTime.now())) {
                response.setResponseCode(CommonStatusCode.CONFLICT);
                response.setResponseMessege("Listing has expired");
                return response;
            }
            if (bookingRepository.existsByListingIdAndRequestedByCompanyIdAndStatusIn(
                    listingId, user.getCompanyId(), ACTIVE_REQUEST_STATUSES)) {
                response.setResponseCode(CommonStatusCode.CONFLICT);
                response.setResponseMessege("You already have a pending booking request on this listing");
                return response;
            }

            // Validate Offer if present, otherwise validate Direct Booking rules
            if (request.getOfferId() != null) {
                MarketplaceOffer offer = offerRepository.findById(request.getOfferId()).orElse(null);
                if (offer == null || offer.getListing() == null || !offer.getListing().getId().equals(listingId)) {
                    response.setResponseCode(CommonStatusCode.FAIL);
                    response.setResponseMessege("Offer does not belong to this listing");
                    return response;
                }
                if (offer.getStatus() != com.cargosetu.marketplace.enums.OfferStatus.ACCEPTED) {
                    response.setResponseCode(CommonStatusCode.FAIL);
                    response.setResponseMessege("Only an ACCEPTED offer can be used to create a booking");
                    return response;
                }
                Integer bidderCompanyId = resolveBidderCompanyId(offer, listing.getCompanyId());
                if (bidderCompanyId == null || !bidderCompanyId.equals(user.getCompanyId())) {
                    response.setResponseCode(CommonStatusCode.FORBIDDEN);
                    response.setResponseMessege("Offer does not belong to your company");
                    return response;
                }
                if (offer.getAmount() == null || request.getAgreedFreight().compareTo(offer.getAmount()) != 0) {
                    response.setResponseCode(CommonStatusCode.FAIL);
                    response.setResponseMessege("Agreed freight must match the accepted offer amount");
                    return response;
                }
            } else {
                // Direct booking validations
                if (com.cargosetu.marketplace.enums.ListingType.LOAD_POST.equals(listing.getType())
                        && listing.getLoadPost() != null
                        && "FIXED".equalsIgnoreCase(listing.getLoadPost().getPriceType())
                        && listing.getLoadPost().getAskingPrice() != null
                        && listing.getLoadPost().getAskingPrice().compareTo(java.math.BigDecimal.ZERO) > 0) {
                    if (request.getAgreedFreight().compareTo(listing.getLoadPost().getAskingPrice()) != 0) {
                        response.setResponseCode(CommonStatusCode.FAIL);
                        response.setResponseMessege("Direct booking agreed freight must match listing fixed asking price");
                        return response;
                    }
                }
            }

            // On a TRUCK_POST the vehicle/driver are the listing owner's (taken from the truck post below);
            // only a LOAD_POST booking lets the requesting transporter nominate their own vehicle/driver.
            boolean isTruckListing = com.cargosetu.marketplace.enums.ListingType.TRUCK_POST.equals(listing.getType());
            if (isTruckListing) {
                request.setVehicleId(null);
                request.setDriverId(null);
            }

            // Validate Vehicle and Driver ownership if provided
            if (request.getVehicleId() != null) {
                com.cargosetu.model.Vehicle vehicle = vehicleRepository.findById(request.getVehicleId()).orElse(null);
                if (vehicle == null) {
                    response.setResponseCode(CommonStatusCode.NOT_FOUND);
                    response.setResponseMessege("Selected vehicle not found");
                    return response;
                }
                if (vehicle.getCompanyId() != null && !vehicle.getCompanyId().equals(user.getCompanyId())) {
                    response.setResponseCode(CommonStatusCode.FORBIDDEN);
                    response.setResponseMessege("Vehicle does not belong to your company");
                    return response;
                }
            }
            if (request.getDriverId() != null) {
                com.cargosetu.model.Driver driver = driverRepository.findById(request.getDriverId()).orElse(null);
                if (driver == null) {
                    response.setResponseCode(CommonStatusCode.NOT_FOUND);
                    response.setResponseMessege("Selected driver not found");
                    return response;
                }
                if (driver.getCompanyId() != null && !driver.getCompanyId().equals(user.getCompanyId())) {
                    response.setResponseCode(CommonStatusCode.FORBIDDEN);
                    response.setResponseMessege("Driver does not belong to your company");
                    return response;
                }
            }

            MarketplaceBooking booking = new MarketplaceBooking();
            booking.setBookingNumber(com.cargosetu.marketplace.util.MarketplaceNumbers.next("BK"));
            booking.setStatus(com.cargosetu.marketplace.enums.BookingStatus.PENDING_APPROVAL);
            booking.setListing(listing);
            booking.setOfferId(request.getOfferId());
            booking.setRequestedByCompanyId(user.getCompanyId());
            booking.setRequestedByStaffId(user.getStaffId());
            booking.setRequestedCapacity(request.getRequestedCapacity());
            booking.setVehicleId(request.getVehicleId());
            booking.setDriverId(request.getDriverId());
            booking.setProposedFreight(request.getAgreedFreight());
            booking.setAgreedFreight(request.getAgreedFreight());
            booking.setLastActionByCompanyId(user.getCompanyId());
            booking.setRemarks(request.getRemarks());
            booking.setPaymentTerms(request.getPaymentTerms() != null ? request.getPaymentTerms() : com.cargosetu.marketplace.enums.PaymentTermType.ADVANCE_PERCENT);
            booking.setAdvancePercentage(request.getAdvancePercentage() != null ? request.getAdvancePercentage() : 50);
            booking.setBookedAt(LocalDateTime.now());
            
            if (com.cargosetu.marketplace.enums.ListingType.LOAD_POST.equals(listing.getType())) {
                booking.setShipperCompanyId(listing.getCompanyId());
                booking.setTransporterCompanyId(user.getCompanyId());
                if (booking.getRequestedCapacity() == null && listing.getLoadPost() != null) {
                    booking.setRequestedCapacity(listing.getLoadPost().getWeight());
                }
                // A pending request must not lock the load for everyone else: the listing is only
                // marked BOOKED when the owner accepts (see acceptBooking).
                if (listing.getStatus() == ListingStatus.PUBLISHED) {
                    listing.setStatus(ListingStatus.NEGOTIATING);
                }
            } else {
                booking.setShipperCompanyId(user.getCompanyId());
                booking.setTransporterCompanyId(listing.getCompanyId());
                
                TruckPost truckPost = truckPostRepository.findByListingId(listingId).orElse(null);
                if (truckPost != null) {
                    booking.setVehicleId(truckPost.getVehicleId());
                    booking.setDriverId(truckPost.getDriverId());
                    if (truckPost.getTruckStatus() == com.cargosetu.marketplace.enums.TruckAvailabilityStatus.BOOKED
                            || truckPost.getTruckStatus() == com.cargosetu.marketplace.enums.TruckAvailabilityStatus.UNAVAILABLE) {
                        response.setResponseCode(CommonStatusCode.CONFLICT);
                        response.setResponseMessege("Truck is no longer available for booking");
                        return response;
                    }
                    if (truckPost.getAvailableCapacity() != null) {
                        double availableCap = truckPost.getAvailableCapacity();
                        if (availableCap <= 0) {
                            response.setResponseCode(CommonStatusCode.FAIL);
                            response.setResponseMessege("Insufficient available capacity on truck");
                            return response;
                        }
                        double requestedCapacity = request.getRequestedCapacity() != null ? request.getRequestedCapacity() : availableCap;
                        if (requestedCapacity > availableCap) {
                            response.setResponseCode(CommonStatusCode.FAIL);
                            response.setResponseMessege("Insufficient available capacity on truck");
                            return response;
                        }
                        booking.setRequestedCapacity(requestedCapacity);
                        double remainingCapacity = availableCap - requestedCapacity;
                        truckPost.setAvailableCapacity(Math.max(0.0, remainingCapacity));
                        truckPost.setOccupiedCapacity((truckPost.getOccupiedCapacity() != null ? truckPost.getOccupiedCapacity() : 0.0) + requestedCapacity);
                        if (remainingCapacity <= 0) {
                            truckPost.setTruckStatus(com.cargosetu.marketplace.enums.TruckAvailabilityStatus.BOOKED);
                            listing.setStatus(ListingStatus.BOOKED);
                        } else {
                            truckPost.setTruckStatus(com.cargosetu.marketplace.enums.TruckAvailabilityStatus.PARTIALLY_LOADED);
                            listing.setStatus(ListingStatus.PUBLISHED);
                        }
                        truckPostRepository.save(truckPost);
                    } else {
                        truckPost.setTruckStatus(com.cargosetu.marketplace.enums.TruckAvailabilityStatus.BOOKED);
                        truckPostRepository.save(truckPost);
                        listing.setStatus(ListingStatus.BOOKED);
                    }
                } else {
                    listing.setStatus(ListingStatus.BOOKED);
                }
            }

            booking = bookingRepository.save(booking);

            BookingItem item = new BookingItem();
            item.setBookingId(booking.getId());
            if (booking.getRequestedCapacity() != null) {
                item.setLoadWeight(booking.getRequestedCapacity());
                item.setAllocatedCapacity(booking.getRequestedCapacity());
            }
            bookingItemRepository.save(item);

            listingRepository.save(listing);

            auditService.logEvent(user.getCompanyId(), user.getStaffId(), "MarketplaceBooking", booking.getId(), "CREATE", null, "PENDING_APPROVAL");

            com.cargosetu.marketplace.dto.BookingResponse bookingResponse = enrichBookingResponse(booking);
            response.setData(bookingResponse);
            response.setResponseCode(CommonStatusCode.CREATED);
            response.setResponseMessege("Booking created successfully");
        } catch (Exception e) {
            com.cargosetu.marketplace.util.MarketplaceResponses.rollback();
            log.error("Error creating booking", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("Failed to create booking");
        }
        return response;
    }

    private Integer resolveBidderCompanyId(MarketplaceOffer offer, Integer listingOwnerCompanyId) {
        MarketplaceOffer current = offer;
        int depth = 0;
        while (current != null && depth < 20) {
            if (current.getBidderCompanyId() != null && !current.getBidderCompanyId().equals(listingOwnerCompanyId)) {
                return current.getBidderCompanyId();
            }
            if (current.getParentOfferId() == null) {
                break;
            }
            current = offerRepository.findById(current.getParentOfferId()).orElse(null);
            depth++;
        }
        return offer != null ? offer.getBidderCompanyId() : null;
    }

    private Integer resolveRequesterCompanyId(MarketplaceBooking booking) {
        if (booking == null) return null;
        if (booking.getRequestedByCompanyId() != null) {
            return booking.getRequestedByCompanyId();
        }
        if (booking.getListing() != null && booking.getListing().getCompanyId() != null) {
            Integer ownerId = booking.getListing().getCompanyId();
            if (ownerId.equals(booking.getShipperCompanyId())) {
                return booking.getTransporterCompanyId();
            }
            if (ownerId.equals(booking.getTransporterCompanyId())) {
                return booking.getShipperCompanyId();
            }
        }
        return booking.getShipperCompanyId();
    }

    private boolean isParticipant(Integer companyId, MarketplaceBooking booking) {
        if (companyId == null || booking == null) return false;
        return companyId.equals(booking.getShipperCompanyId())
                || companyId.equals(booking.getTransporterCompanyId())
                || (booking.getListing() != null && companyId.equals(booking.getListing().getCompanyId()));
    }

    @Transactional
    public GenericDataDTO acceptBooking(LoggedInUser user, Long bookingId) {
        return acceptBooking(user, bookingId, null);
    }

    @Transactional
    public GenericDataDTO acceptBooking(LoggedInUser user, Long bookingId, AssignVehicleDriverRequest assignment) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            if (user == null || user.getCompanyId() == null) {
                response.setResponseCode(CommonStatusCode.UNAUTHORIZED);
                response.setResponseMessege("Authentication required");
                return response;
            }
            MarketplaceBooking booking = bookingRepository.findById(bookingId).orElse(null);
            if (booking == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Booking not found");
                return response;
            }
            if (!isParticipant(user.getCompanyId(), booking)) {
                response.setResponseCode(CommonStatusCode.FORBIDDEN);
                response.setResponseMessege("Unauthorized: only booking participants can accept this booking");
                return response;
            }

            com.cargosetu.marketplace.enums.BookingStatus currentStatus = booking.getStatus();
            if (currentStatus != com.cargosetu.marketplace.enums.BookingStatus.PENDING_APPROVAL
                    && currentStatus != com.cargosetu.marketplace.enums.BookingStatus.REQUESTED
                    && currentStatus != com.cargosetu.marketplace.enums.BookingStatus.COUNTERED
                    && currentStatus != com.cargosetu.marketplace.enums.BookingStatus.PENDING_PAYMENT) {
                response.setResponseCode(CommonStatusCode.FAIL);
                response.setResponseMessege("Cannot accept booking in status " + currentStatus);
                return response;
            }

            Integer requesterId = resolveRequesterCompanyId(booking);
            Integer listingOwnerId = booking.getListing() != null ? booking.getListing().getCompanyId() : null;

            if (currentStatus == com.cargosetu.marketplace.enums.BookingStatus.PENDING_APPROVAL
                    || currentStatus == com.cargosetu.marketplace.enums.BookingStatus.REQUESTED) {
                boolean isListingOwner = listingOwnerId != null
                        ? listingOwnerId.equals(user.getCompanyId())
                        : !user.getCompanyId().equals(requesterId);
                if (!isListingOwner) {
                    response.setResponseCode(CommonStatusCode.FORBIDDEN);
                    response.setResponseMessege("Only the listing owner can approve a pending booking request");
                    return response;
                }
            } else if (currentStatus == com.cargosetu.marketplace.enums.BookingStatus.COUNTERED) {
                if (booking.getLastActionByCompanyId() != null && booking.getLastActionByCompanyId().equals(user.getCompanyId())) {
                    response.setResponseCode(CommonStatusCode.FORBIDDEN);
                    response.setResponseMessege("Cannot accept your own counter-offer; waiting for the other party");
                    return response;
                }
                if (booking.getCounterFreight() != null) {
                    booking.setAgreedFreight(booking.getCounterFreight());
                }
            }

            MarketplaceListing listing = booking.getListing() != null
                    ? listingRepository.findByIdWithLock(booking.getListing().getId()).orElse(booking.getListing())
                    : null;
            boolean isLoadListing = listing != null
                    && com.cargosetu.marketplace.enums.ListingType.LOAD_POST.equals(listing.getType());
            if (isLoadListing && hasOtherConfirmedBooking(listing.getId(), booking.getId())) {
                response.setResponseCode(CommonStatusCode.CONFLICT);
                response.setResponseMessege("This load has already been booked by another transporter");
                return response;
            }

            // The transporter may assign their vehicle/driver while approving.
            if (assignment != null && (assignment.getVehicleId() != null || assignment.getDriverId() != null)) {
                if (!user.getCompanyId().equals(booking.getTransporterCompanyId())) {
                    response.setResponseCode(CommonStatusCode.FORBIDDEN);
                    response.setResponseMessege("Only the transporter can assign a vehicle or driver");
                    return response;
                }
                String assignError = validateFleetOwnership(assignment.getVehicleId(), assignment.getDriverId(), user.getCompanyId());
                if (assignError != null) {
                    response.setResponseCode(CommonStatusCode.FORBIDDEN);
                    response.setResponseMessege(assignError);
                    return response;
                }
                if (assignment.getVehicleId() != null) booking.setVehicleId(assignment.getVehicleId());
                if (assignment.getDriverId() != null) booking.setDriverId(assignment.getDriverId());
            }


            String prevStatus = currentStatus != null ? currentStatus.name() : null;
            booking.setStatus(com.cargosetu.marketplace.enums.BookingStatus.CONFIRMED);
            booking.setLastActionByCompanyId(user.getCompanyId());
            applyPlatformFee(booking);
            booking = bookingRepository.save(booking);

            if (isLoadListing) {
                listing.setStatus(ListingStatus.BOOKED);
                listingRepository.save(listing);
                closeCompetingNegotiations(listing.getId(), booking.getId(), booking.getOfferId());
            }

            tripService.createTripIfReady(booking);
            auditService.logEvent(user.getCompanyId(), user.getStaffId(), "MarketplaceBooking", booking.getId(), "ACCEPT", prevStatus, "CONFIRMED");

            response.setData(enrichBookingResponse(booking));
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Booking request accepted and confirmed");
        } catch (Exception e) {
            log.error("Error accepting booking", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("Failed to accept booking");
        }
        return response;
    }

    @Transactional
    public GenericDataDTO rejectBooking(LoggedInUser user, Long bookingId, com.cargosetu.marketplace.dto.RejectBookingRequest request) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            if (user == null || user.getCompanyId() == null) {
                response.setResponseCode(CommonStatusCode.UNAUTHORIZED);
                response.setResponseMessege("Authentication required");
                return response;
            }
            MarketplaceBooking booking = bookingRepository.findById(bookingId).orElse(null);
            if (booking == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Booking not found");
                return response;
            }
            if (!isParticipant(user.getCompanyId(), booking)) {
                response.setResponseCode(CommonStatusCode.FORBIDDEN);
                response.setResponseMessege("Unauthorized: only booking participants can reject this booking");
                return response;
            }

            com.cargosetu.marketplace.enums.BookingStatus currentStatus = booking.getStatus();
            if (currentStatus != com.cargosetu.marketplace.enums.BookingStatus.PENDING_APPROVAL
                    && currentStatus != com.cargosetu.marketplace.enums.BookingStatus.REQUESTED
                    && currentStatus != com.cargosetu.marketplace.enums.BookingStatus.COUNTERED
                    && currentStatus != com.cargosetu.marketplace.enums.BookingStatus.PENDING_PAYMENT) {
                response.setResponseCode(CommonStatusCode.FAIL);
                response.setResponseMessege("Cannot reject booking in status " + currentStatus);
                return response;
            }

            Integer requesterId = resolveRequesterCompanyId(booking);
            Integer listingOwnerId = booking.getListing() != null ? booking.getListing().getCompanyId() : null;
            if (currentStatus == com.cargosetu.marketplace.enums.BookingStatus.PENDING_APPROVAL
                    || currentStatus == com.cargosetu.marketplace.enums.BookingStatus.REQUESTED) {
                boolean isListingOwner = listingOwnerId != null
                        ? listingOwnerId.equals(user.getCompanyId())
                        : !user.getCompanyId().equals(requesterId);
                if (!isListingOwner) {
                    response.setResponseCode(CommonStatusCode.FORBIDDEN);
                    response.setResponseMessege("Only the listing owner can reject an incoming booking request");
                    return response;
                }
            }

            String prevStatus = currentStatus != null ? currentStatus.name() : null;
            booking.setStatus(com.cargosetu.marketplace.enums.BookingStatus.REJECTED);
            booking.setLastActionByCompanyId(user.getCompanyId());
            if (request != null && request.getReason() != null && !request.getReason().isBlank()) {
                booking.setRejectionReason(request.getReason().trim());
            } else {
                booking.setRejectionReason("Declined by participant");
            }

            releaseReservedCapacity(booking);
            booking = bookingRepository.save(booking);

            auditService.logEvent(user.getCompanyId(), user.getStaffId(), "MarketplaceBooking", booking.getId(), "REJECT", prevStatus, "REJECTED");

            response.setData(enrichBookingResponse(booking));
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Booking request rejected");
        } catch (Exception e) {
            log.error("Error rejecting booking", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("Failed to reject booking");
        }
        return response;
    }

    @Transactional
    public GenericDataDTO counterBooking(LoggedInUser user, Long bookingId, com.cargosetu.marketplace.dto.CounterBookingRequest request) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            if (user == null || user.getCompanyId() == null) {
                response.setResponseCode(CommonStatusCode.UNAUTHORIZED);
                response.setResponseMessege("Authentication required");
                return response;
            }
            if (request == null || request.getProposedFreight() == null
                    || request.getProposedFreight().compareTo(java.math.BigDecimal.ZERO) <= 0) {
                response.setResponseCode(CommonStatusCode.FAIL);
                response.setResponseMessege("Proposed counter freight must be greater than zero");
                return response;
            }

            MarketplaceBooking booking = bookingRepository.findById(bookingId).orElse(null);
            if (booking == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Booking not found");
                return response;
            }
            if (!isParticipant(user.getCompanyId(), booking)) {
                response.setResponseCode(CommonStatusCode.FORBIDDEN);
                response.setResponseMessege("Unauthorized: only booking participants can counter this booking");
                return response;
            }

            com.cargosetu.marketplace.enums.BookingStatus currentStatus = booking.getStatus();
            if (currentStatus != com.cargosetu.marketplace.enums.BookingStatus.PENDING_APPROVAL
                    && currentStatus != com.cargosetu.marketplace.enums.BookingStatus.REQUESTED
                    && currentStatus != com.cargosetu.marketplace.enums.BookingStatus.COUNTERED
                    && currentStatus != com.cargosetu.marketplace.enums.BookingStatus.PENDING_PAYMENT) {
                response.setResponseCode(CommonStatusCode.FAIL);
                response.setResponseMessege("Cannot counter booking in status " + currentStatus);
                return response;
            }

            String prevStatus = currentStatus != null ? currentStatus.name() : null;
            booking.setStatus(com.cargosetu.marketplace.enums.BookingStatus.COUNTERED);
            booking.setCounterFreight(request.getProposedFreight());
            // agreedFreight is only set once the counter is accepted (acceptBooking).
            booking.setLastActionByCompanyId(user.getCompanyId());
            if (request.getPaymentTerms() != null) {
                booking.setPaymentTerms(request.getPaymentTerms());
            }
            if (request.getAdvancePercentage() != null) {
                booking.setAdvancePercentage(request.getAdvancePercentage());
            }
            if (request.getRemarks() != null && !request.getRemarks().isBlank()) {
                booking.setRemarks(request.getRemarks().trim());
            }
            booking = bookingRepository.save(booking);

            auditService.logEvent(user.getCompanyId(), user.getStaffId(), "MarketplaceBooking", booking.getId(), "COUNTER", prevStatus, "COUNTERED");

            response.setData(enrichBookingResponse(booking));
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Counter price proposed successfully");
        } catch (Exception e) {
            log.error("Error countering booking", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("Failed to counter booking");
        }
        return response;
    }

    /**
     * Every 30 minutes, a booking request nobody has answered for {@code marketplace.booking-request-expiry-hours}
     * (default 24) is closed and the truck capacity it was holding goes back on the market.
     */
    @org.springframework.scheduling.annotation.Scheduled(
            fixedDelayString = "${marketplace.booking-expiry.interval-ms:1800000}", initialDelay = 90000)
    @Transactional
    public void expireStaleBookingRequests() {
        try {
            java.time.LocalDateTime cutoff = java.time.LocalDateTime.now().minusHours(bookingRequestExpiryHours);
            java.util.List<MarketplaceBooking> stale = bookingRepository.findByStatusInAndUpdatedAtBefore(java.util.List.of(
                    com.cargosetu.marketplace.enums.BookingStatus.REQUESTED,
                    com.cargosetu.marketplace.enums.BookingStatus.PENDING_APPROVAL,
                    com.cargosetu.marketplace.enums.BookingStatus.COUNTERED), cutoff);
            for (MarketplaceBooking booking : stale) {
                String prev = booking.getStatus().name();
                booking.setStatus(com.cargosetu.marketplace.enums.BookingStatus.REJECTED);
                booking.setRejectionReason("Expired: no response within " + bookingRequestExpiryHours + " hours");
                releaseReservedCapacity(booking);
                bookingRepository.save(booking);
                auditService.logEvent(null, null, "MarketplaceBooking", booking.getId(), "EXPIRE", prev, "REJECTED");
            }
            if (!stale.isEmpty()) {
                log.info("Expired {} unanswered marketplace booking requests", stale.size());
            }
        } catch (Exception e) {
            log.error("Booking request expiry job failed", e);
        }
    }

    private void releaseReservedCapacity(MarketplaceBooking booking) {
        if (booking == null || booking.getListing() == null) return;
        MarketplaceListing listing = booking.getListing();
        if (com.cargosetu.marketplace.enums.ListingType.TRUCK_POST.equals(listing.getType())) {
            TruckPost truckPost = truckPostRepository.findByListingId(listing.getId()).orElse(null);
            if (truckPost != null) {
                Double allocated = booking.getRequestedCapacity();
                if (allocated == null && booking.getId() != null) {
                    java.util.List<BookingItem> items = bookingItemRepository.findByBookingId(booking.getId());
                    if (items != null && !items.isEmpty() && items.get(0).getAllocatedCapacity() != null) {
                        allocated = items.get(0).getAllocatedCapacity();
                    }
                }
                if (allocated != null && allocated > 0 && truckPost.getAvailableCapacity() != null) {
                    double currentAvail = truckPost.getAvailableCapacity();
                    double totalCap = truckPost.getTotalCapacity() != null ? truckPost.getTotalCapacity() : (currentAvail + allocated);
                    double restoredAvail = Math.min(totalCap, currentAvail + allocated);
                    double currentOccupied = truckPost.getOccupiedCapacity() != null ? truckPost.getOccupiedCapacity() : 0.0;
                    double restoredOccupied = Math.max(0.0, currentOccupied - allocated);
                    truckPost.setAvailableCapacity(restoredAvail);
                    truckPost.setOccupiedCapacity(restoredOccupied);
                    if (restoredOccupied <= 0.0) {
                        truckPost.setTruckStatus(com.cargosetu.marketplace.enums.TruckAvailabilityStatus.EMPTY_STANDING);
                    } else {
                        truckPost.setTruckStatus(com.cargosetu.marketplace.enums.TruckAvailabilityStatus.PARTIALLY_LOADED);
                    }
                } else {
                    truckPost.setTruckStatus(com.cargosetu.marketplace.enums.TruckAvailabilityStatus.EMPTY_STANDING);
                }
                truckPostRepository.save(truckPost);
            }
            reopenListingIfFree(listing, booking.getId());
        } else {
            reopenListingIfFree(listing, booking.getId());
        }
    }

    private static final java.util.List<com.cargosetu.marketplace.enums.BookingStatus> ACTIVE_REQUEST_STATUSES = java.util.List.of(
            com.cargosetu.marketplace.enums.BookingStatus.REQUESTED,
            com.cargosetu.marketplace.enums.BookingStatus.PENDING_APPROVAL,
            com.cargosetu.marketplace.enums.BookingStatus.COUNTERED,
            com.cargosetu.marketplace.enums.BookingStatus.PENDING_PAYMENT);

    private static final java.util.List<com.cargosetu.marketplace.enums.BookingStatus> CONFIRMED_STATUSES = java.util.List.of(
            com.cargosetu.marketplace.enums.BookingStatus.ACCEPTED,
            com.cargosetu.marketplace.enums.BookingStatus.CONFIRMED,
            com.cargosetu.marketplace.enums.BookingStatus.IN_PROGRESS);

    private boolean hasOtherConfirmedBooking(Long listingId, Long excludeBookingId) {
        return bookingRepository.findByListingIdAndStatusIn(listingId, CONFIRMED_STATUSES).stream()
                .anyMatch(b -> !b.getId().equals(excludeBookingId));
    }

    /** Puts a BOOKED/NEGOTIATING listing back on the market when nothing else is holding it. */
    private void reopenListingIfFree(MarketplaceListing listing, Long releasedBookingId) {
        if (listing.getStatus() != ListingStatus.BOOKED && listing.getStatus() != ListingStatus.NEGOTIATING) {
            return; // never resurrect CLOSED / EXPIRED / CANCELLED / COMPLETED listings
        }
        if (hasOtherConfirmedBooking(listing.getId(), releasedBookingId)) {
            return;
        }
        boolean stillNegotiating = bookingRepository.findByListingIdAndStatusIn(listing.getId(), ACTIVE_REQUEST_STATUSES).stream()
                .anyMatch(b -> !b.getId().equals(releasedBookingId))
                || offerRepository.countByListingIdAndStatus(listing.getId(), com.cargosetu.marketplace.enums.OfferStatus.PENDING) > 0;
        listing.setStatus(stillNegotiating ? ListingStatus.NEGOTIATING : ListingStatus.PUBLISHED);
        listingRepository.save(listing);
    }

    /** After a load is booked, reject every other open booking request and pending offer on it. */
    private void closeCompetingNegotiations(Long listingId, Long keepBookingId, Long keepOfferId) {
        for (MarketplaceBooking other : bookingRepository.findByListingIdAndStatusIn(listingId, ACTIVE_REQUEST_STATUSES)) {
            if (other.getId().equals(keepBookingId)) continue;
            other.setStatus(com.cargosetu.marketplace.enums.BookingStatus.REJECTED);
            other.setRejectionReason("Listing was booked by another party");
            bookingRepository.save(other);
        }
        for (MarketplaceOffer offer : offerRepository.findByListingIdAndStatus(listingId, com.cargosetu.marketplace.enums.OfferStatus.PENDING)) {
            if (offer.getId().equals(keepOfferId)) continue;
            offer.setStatus(com.cargosetu.marketplace.enums.OfferStatus.REJECTED);
            offerRepository.save(offer);
        }
    }

    /** Returns an error message when the vehicle/driver do not belong to {@code companyId}, otherwise null. */
    private String validateFleetOwnership(Long vehicleId, Long driverId, Integer companyId) {
        if (vehicleId != null) {
            com.cargosetu.model.Vehicle vehicle = vehicleRepository.findById(vehicleId).orElse(null);
            if (vehicle == null) return "Selected vehicle not found";
            if (vehicle.getCompanyId() == null || !vehicle.getCompanyId().equals(companyId)) {
                return "Vehicle does not belong to your company";
            }
        }
        if (driverId != null) {
            com.cargosetu.model.Driver driver = driverRepository.findById(driverId).orElse(null);
            if (driver == null) return "Selected driver not found";
            if (driver.getCompanyId() == null || !driver.getCompanyId().equals(companyId)) {
                return "Driver does not belong to your company";
            }
        }
        return null;
    }

    /**
     * Creates the confirmed booking (and its trip) for an offer both parties have agreed on.
     * Called by {@link OfferService#acceptOffer} inside the same transaction, with the listing locked.
     */
    @Transactional
    public MarketplaceBooking createBookingFromAcceptedOffer(MarketplaceOffer offer, MarketplaceListing listing,
                                                             Integer bidderCompanyId, LoggedInUser actor) {
        MarketplaceBooking booking = new MarketplaceBooking();
        booking.setBookingNumber(com.cargosetu.marketplace.util.MarketplaceNumbers.next("BK"));
        booking.setListing(listing);
        booking.setOfferId(offer.getId());
        booking.setRequestedByCompanyId(bidderCompanyId);
        booking.setRequestedByStaffId(offer.getOfferedByStaffId());
        booking.setProposedFreight(offer.getAmount());
        booking.setAgreedFreight(offer.getAmount());
        booking.setPaymentTerms(offer.getPaymentTerms() != null ? offer.getPaymentTerms()
                : com.cargosetu.marketplace.enums.PaymentTermType.ADVANCE_PERCENT);
        booking.setAdvancePercentage(offer.getAdvancePercentage() != null ? offer.getAdvancePercentage() : 50);
        booking.setRemarks(offer.getMessage());
        booking.setLastActionByCompanyId(actor.getCompanyId());
        booking.setBookedAt(LocalDateTime.now());
        booking.setStatus(com.cargosetu.marketplace.enums.BookingStatus.CONFIRMED);
        applyPlatformFee(booking);

        if (com.cargosetu.marketplace.enums.ListingType.LOAD_POST.equals(listing.getType())) {
            booking.setShipperCompanyId(listing.getCompanyId());
            booking.setTransporterCompanyId(bidderCompanyId);
            if (listing.getLoadPost() != null) {
                booking.setRequestedCapacity(listing.getLoadPost().getWeight());
            }
        } else {
            booking.setShipperCompanyId(bidderCompanyId);
            booking.setTransporterCompanyId(listing.getCompanyId());
            TruckPost truckPost = truckPostRepository.findByListingId(listing.getId()).orElse(null);
            if (truckPost != null) {
                booking.setVehicleId(truckPost.getVehicleId());
                booking.setDriverId(truckPost.getDriverId());
                Double capacity = truckPost.getAvailableCapacity();
                booking.setRequestedCapacity(capacity);
                truckPost.setOccupiedCapacity((truckPost.getOccupiedCapacity() != null ? truckPost.getOccupiedCapacity() : 0.0)
                        + (capacity != null ? capacity : 0.0));
                truckPost.setAvailableCapacity(0.0);
                truckPost.setTruckStatus(com.cargosetu.marketplace.enums.TruckAvailabilityStatus.BOOKED);
                truckPostRepository.save(truckPost);
            }
        }
        booking = bookingRepository.save(booking);

        BookingItem item = new BookingItem();
        item.setBookingId(booking.getId());
        if (booking.getRequestedCapacity() != null) {
            item.setLoadWeight(booking.getRequestedCapacity());
            item.setAllocatedCapacity(booking.getRequestedCapacity());
        }
        bookingItemRepository.save(item);

        listing.setStatus(ListingStatus.BOOKED);
        listingRepository.save(listing);
        closeCompetingNegotiations(listing.getId(), booking.getId(), offer.getId());

        tripService.createTripIfReady(booking);
        auditService.logEvent(actor.getCompanyId(), actor.getStaffId(), "MarketplaceBooking", booking.getId(),
                "CREATE_FROM_OFFER", null, "CONFIRMED");
        return booking;
    }

    @Transactional
    public GenericDataDTO confirmBooking(Long bookingId) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            MarketplaceBooking booking = bookingRepository.findById(bookingId).orElse(null);
            if (booking != null) {
                booking.setStatus(com.cargosetu.marketplace.enums.BookingStatus.CONFIRMED);
                applyPlatformFee(booking);
                bookingRepository.save(booking);
                
                tripService.createTripIfReady(booking);
                
                response.setResponseCode(CommonStatusCode.SUCCESS);
            }
        } catch (Exception e) {
            log.error("Error confirming booking", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }

    @Transactional
    public GenericDataDTO cancelBooking(LoggedInUser user, Long bookingId, com.cargosetu.marketplace.dto.CancellationRequest request) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            MarketplaceBooking booking = bookingRepository.findById(bookingId).orElse(null);
            if (booking == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Booking not found");
                return response;
            }
            if (user != null && user.getCompanyId() != null) {
                if (!isParticipant(user.getCompanyId(), booking)) {
                    response.setResponseCode(CommonStatusCode.FORBIDDEN);
                    response.setResponseMessege("Not authorized to cancel this booking");
                    return response;
                }
            }
            if (booking.getStatus() == com.cargosetu.marketplace.enums.BookingStatus.COMPLETED
                    || booking.getStatus() == com.cargosetu.marketplace.enums.BookingStatus.CANCELLED
                    || booking.getStatus() == com.cargosetu.marketplace.enums.BookingStatus.REJECTED) {
                response.setResponseCode(CommonStatusCode.FAIL);
                response.setResponseMessege("Booking cannot be cancelled in status " + booking.getStatus());
                return response;
            }
            // Once the truck has reached the loading point the cargo is in the transporter's hands:
            // the job has to be finished or raised as a dispute, not cancelled.
            if (booking.getStatus() == com.cargosetu.marketplace.enums.BookingStatus.IN_PROGRESS
                    || booking.getStatus() == com.cargosetu.marketplace.enums.BookingStatus.DISPUTED
                    || tripService.hasTripStarted(booking.getId())) {
                response.setResponseCode(CommonStatusCode.FAIL);
                response.setResponseMessege("The trip has already started, so this booking can no longer be cancelled. Raise a dispute instead.");
                return response;
            }
            String reason = request != null && request.getReasonText() != null && !request.getReasonText().isBlank()
                    ? request.getReasonText().trim() : null;
            if (reason != null) {
                booking.setRejectionReason(reason);
            }
            com.cargosetu.marketplace.enums.BookingStatus prevStatus = booking.getStatus();
            releaseReservedCapacity(booking);
            booking.setStatus(com.cargosetu.marketplace.enums.BookingStatus.CANCELLED);
            booking.setLastActionByCompanyId(user != null ? user.getCompanyId() : null);
            bookingRepository.save(booking);
            tripService.cancelTripForBooking(booking.getId(), user, reason);
            auditService.logEvent(user != null ? user.getCompanyId() : null, user != null ? user.getStaffId() : null,
                    "MarketplaceBooking", booking.getId(), "CANCEL", prevStatus != null ? prevStatus.name() : null, "CANCELLED");
            response.setData(enrichBookingResponse(booking));
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Booking cancelled successfully");
        } catch (Exception e) {
            log.error("Error cancelling booking", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }

    public GenericDataDTO getBooking(LoggedInUser user, Long bookingId) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            MarketplaceBooking booking = bookingRepository.findById(bookingId).orElse(null);
            if (booking == null) {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Booking not found");
                return response;
            }
            if (user != null && user.getCompanyId() != null) {
                if (!isParticipant(user.getCompanyId(), booking)) {
                    response.setResponseCode(CommonStatusCode.FORBIDDEN);
                    response.setResponseMessege("Unauthorized to view this booking");
                    return response;
                }
            }
            response.setData(enrichBookingResponse(booking));
            response.setResponseCode(CommonStatusCode.SUCCESS);
        } catch (Exception e) {
            log.error("Error getting booking", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("Failed to get booking");
        }
        return response;
    }

    public GenericDataDTO getMyBookings(LoggedInUser user, String status) {
        return getMyBookings(user, status, null);
    }

    public GenericDataDTO getMyBookings(LoggedInUser user, String status, String role) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            if (user == null || user.getCompanyId() == null) {
                response.setResponseCode(CommonStatusCode.UNAUTHORIZED);
                response.setResponseMessege("Authentication required");
                return response;
            }
            Integer companyId = user.getCompanyId();
            java.util.List<MarketplaceBooking> rawBookings;
            if (status != null && !status.isBlank()) {
                com.cargosetu.marketplace.enums.BookingStatus bookingStatus = com.cargosetu.marketplace.enums.BookingStatus.valueOf(status.trim().toUpperCase());
                rawBookings = new java.util.ArrayList<>(bookingRepository.findByShipperCompanyIdAndStatus(companyId, bookingStatus));
                rawBookings.addAll(bookingRepository.findByTransporterCompanyIdAndStatus(companyId, bookingStatus));
            } else {
                rawBookings = bookingRepository.findByShipperCompanyIdOrTransporterCompanyId(companyId, companyId);
            }

            // Deduplicate by id while preserving order
            java.util.Map<Long, MarketplaceBooking> uniqueMap = new java.util.LinkedHashMap<>();
            if (rawBookings != null) {
                for (MarketplaceBooking b : rawBookings) {
                    if (b != null && b.getId() != null) {
                        uniqueMap.putIfAbsent(b.getId(), b);
                    }
                }
            }

            String normalizedRole = role != null ? role.trim().toUpperCase() : "ALL";
            java.util.List<com.cargosetu.marketplace.dto.BookingResponse> dtoList = uniqueMap.values().stream()
                    .filter(b -> {
                        Integer requesterId = resolveRequesterCompanyId(b);
                        Integer ownerId = b.getListing() != null ? b.getListing().getCompanyId() : null;
                        return switch (normalizedRole) {
                            case "OUTGOING", "REQUESTED_BY_ME", "MY_REQUESTS" -> companyId.equals(requesterId);
                            case "INCOMING", "RECEIVED" -> (ownerId != null && companyId.equals(ownerId))
                                    || (ownerId == null && !companyId.equals(requesterId));
                            case "SHIPPER" -> companyId.equals(b.getShipperCompanyId());
                            case "TRANSPORTER" -> companyId.equals(b.getTransporterCompanyId());
                            default -> true;
                        };
                    })
                    .sorted((a, b) -> {
                        if (a.getCreatedAt() != null && b.getCreatedAt() != null) {
                            int cmp = b.getCreatedAt().compareTo(a.getCreatedAt());
                            if (cmp != 0) return cmp;
                        }
                        if (a.getId() != null && b.getId() != null) {
                            return b.getId().compareTo(a.getId());
                        }
                        return 0;
                    })
                    .map(this::enrichBookingResponse)
                    .toList();
            response.setDataList(dtoList);
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Bookings retrieved successfully");
        } catch (Exception e) {
            log.error("Error fetching bookings", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
            response.setResponseMessege("Failed to get bookings");
        }
        return response;
    }

    @Transactional
    public GenericDataDTO assignVehicleDriver(LoggedInUser user, Long bookingId, AssignVehicleDriverRequest request) {
        GenericDataDTO response = new GenericDataDTO();
        try {
            MarketplaceBooking booking = bookingRepository.findById(bookingId).orElse(null);
            if (booking != null) {
                if (user == null || user.getCompanyId() == null || !user.getCompanyId().equals(booking.getTransporterCompanyId())) {
                    response.setResponseCode(CommonStatusCode.FORBIDDEN);
                    response.setResponseMessege("Only the transporter can assign a vehicle or driver");
                    return response;
                }
                String assignError = validateFleetOwnership(request.getVehicleId(), request.getDriverId(), user.getCompanyId());
                if (assignError != null) {
                    response.setResponseCode(CommonStatusCode.FORBIDDEN);
                    response.setResponseMessege(assignError);
                    return response;
                }
                booking.setVehicleId(request.getVehicleId());
                booking.setDriverId(request.getDriverId());
                booking = bookingRepository.save(booking);
                // Bookings confirmed without a vehicle/driver get their trip now.
                if (booking.getStatus() == com.cargosetu.marketplace.enums.BookingStatus.CONFIRMED) {
                    tripService.createTripIfReady(booking);
                }
                response.setData(enrichBookingResponse(booking));
                response.setResponseCode(CommonStatusCode.SUCCESS);
                response.setResponseMessege("Vehicle and driver assigned successfully");
            } else {
                response.setResponseCode(CommonStatusCode.NOT_FOUND);
                response.setResponseMessege("Booking not found");
            }
        } catch (Exception e) {
            log.error("Error assigning vehicle/driver", e);
            response.setResponseCode(CommonStatusCode.INTERNAL_SERVER_ERROR);
        }
        return response;
    }

    /**
     * Records CargoSetu's fee on a booking as it is confirmed, from the fee slabs in the database.
     * The fee is only recorded here (status DUE); collecting it comes with online payments.
     */
    void applyPlatformFee(MarketplaceBooking booking) {
        if (priceBreakupService == null || booking == null || booking.getPlatformFee() != null) return;
        java.math.BigDecimal freight = booking.getAgreedFreight();
        if (freight == null || freight.signum() <= 0) return;
        String listingType = booking.getListing() != null && booking.getListing().getType() != null
                ? booking.getListing().getType().name() : null;
        java.math.BigDecimal fee = priceBreakupService.platformFee(freight, listingType);
        if (fee == null) return;
        booking.setPlatformFee(fee);
        booking.setPlatformFeePayer(priceBreakupService.platformFeePayer(freight, listingType));
        booking.setPlatformFeeStatus(fee.signum() > 0 ? "DUE" : "WAIVED");
    }

    private com.cargosetu.marketplace.dto.BookingResponse enrichBookingResponse(MarketplaceBooking booking) {
        if (booking == null) return null;
        com.cargosetu.marketplace.dto.BookingResponse mapped = bookingMapper.toDto(booking);
        com.cargosetu.marketplace.dto.BookingResponse dto = mapped != null ? mapped : new com.cargosetu.marketplace.dto.BookingResponse();
        dto.setId(booking.getId());
        dto.setBookingNumber(booking.getBookingNumber());
        dto.setOfferId(booking.getOfferId());
        dto.setShipperCompanyId(booking.getShipperCompanyId());
        dto.setTransporterCompanyId(booking.getTransporterCompanyId());
        dto.setRequestedByCompanyId(resolveRequesterCompanyId(booking));
        dto.setRequestedByStaffId(booking.getRequestedByStaffId());
        dto.setRequestedCapacity(booking.getRequestedCapacity());
        dto.setVehicleId(booking.getVehicleId());
        dto.setDriverId(booking.getDriverId());
        dto.setProposedFreight(booking.getProposedFreight() != null ? booking.getProposedFreight() : booking.getAgreedFreight());
        dto.setAgreedFreight(booking.getAgreedFreight());
        dto.setCounterFreight(booking.getCounterFreight());
        dto.setLastActionByCompanyId(booking.getLastActionByCompanyId());
        dto.setPaymentTerms(booking.getPaymentTerms());
        dto.setAdvancePercentage(booking.getAdvancePercentage());
        dto.setStatus(booking.getStatus());
        dto.setBookedAt(booking.getBookedAt());
        dto.setRejectionReason(booking.getRejectionReason());
        dto.setRemarks(booking.getRemarks());
        dto.setCreatedAt(booking.getCreatedAt());
        dto.setUpdatedAt(booking.getUpdatedAt());
        dto.setPlatformFee(booking.getPlatformFee());
        dto.setPlatformFeePayer(booking.getPlatformFeePayer());
        dto.setPlatformFeeStatus(booking.getPlatformFeeStatus());
        dto.setInstantBooked(Boolean.TRUE.equals(booking.getInstantBooked()));
        dto.setTripStep(0);
        if (tripService != null) {
            java.util.Optional<com.cargosetu.marketplace.entity.MarketplaceTrip> trip = tripService.findByBooking(booking.getId());
            if (trip != null) {
                trip.ifPresent(t -> {
                    dto.setTripId(t.getId());
                    dto.setTripState(t.getStatus() != null ? t.getStatus().name() : null);
                    dto.setTripStep(com.cargosetu.marketplace.util.TripSteps.stepOf(t.getStatus()));
                });
            }
        }
        if (priceBreakupService != null && booking.getAgreedFreight() != null) {
            try {
                com.cargosetu.marketplace.dto.PriceBreakupResponse pb = priceBreakupService.breakup(
                        booking.getAgreedFreight(), booking.getPaymentTerms(), booking.getAdvancePercentage(), null);
                if (pb != null && booking.getPlatformFee() != null) {
                    // A confirmed booking keeps the fee it was confirmed with, even if the slabs change later.
                    pb.setPlatformFee(booking.getPlatformFee());
                    String payer = booking.getPlatformFeePayer();
                    if (payer != null) pb.setPlatformFeePayer(payer);
                    boolean transporterPays = !PriceBreakupService.PAYER_SHIPPER.equals(pb.getPlatformFeePayer());
                    pb.setTransporterReceives(transporterPays ? pb.getFreight().subtract(booking.getPlatformFee()) : pb.getFreight());
                    pb.setShipperPays(transporterPays ? pb.getFreight() : pb.getFreight().add(booking.getPlatformFee()));
                }
                dto.setPriceBreakup(pb);
            } catch (Exception e) {
                log.warn("Could not work out the price breakup of booking {}: {}", booking.getId(), e.getMessage());
            }
        }

        if (booking.getShipperCompanyId() != null) {
            companyRepository.findById(booking.getShipperCompanyId())
                    .ifPresent(c -> dto.setShipperCompanyName(c.getCompanyName()));
        }
        if (booking.getTransporterCompanyId() != null) {
            companyRepository.findById(booking.getTransporterCompanyId())
                    .ifPresent(c -> dto.setTransporterCompanyName(c.getCompanyName()));
        }
        if (booking.getVehicleId() != null) {
            vehicleRepository.findById(booking.getVehicleId()).ifPresent(v -> {
                dto.setVehicleNumber(v.getRegistrationNumber());
                dto.setVehicleType(v.getVehicleType());
            });
        }
        if (booking.getDriverId() != null) {
            driverRepository.findById(booking.getDriverId()).ifPresent(d -> {
                dto.setDriverName(d.getName());
            });
        }
        if (booking.getListing() != null) {
            dto.setListingId(booking.getListing().getId());
            dto.setListingNumber(booking.getListing().getListingNumber());
            dto.setListingType(booking.getListing().getType());
            dto.setListingOwnerCompanyId(booking.getListing().getCompanyId());
            dto.setListingPostedByStaffId(booking.getListing().getPostedByStaffId());
            if (booking.getListing().getLoadPost() != null) {
                LoadPost lp = booking.getListing().getLoadPost();
                dto.setOriginCity(lp.getOriginCity());
                dto.setOriginState(lp.getOriginState());
                dto.setDestinationCity(lp.getDestinationCity());
                dto.setDestinationState(lp.getDestinationState());
                dto.setCargoType(lp.getCargoType());
                dto.setWeight(lp.getWeight());
                dto.setCapacityUnit(lp.getWeightUnit());
                if (dto.getRequestedCapacity() == null) {
                    dto.setRequestedCapacity(lp.getWeight());
                }
            } else if (booking.getListing().getTruckPost() != null) {
                TruckPost tp = booking.getListing().getTruckPost();
                dto.setOriginCity(tp.getRouteFrom() != null && !tp.getRouteFrom().isBlank() ? tp.getRouteFrom() : tp.getCurrentCity());
                dto.setOriginState(tp.getRouteFromState() != null ? tp.getRouteFromState() : tp.getCurrentState());
                dto.setDestinationCity(tp.getRouteTo());
                dto.setDestinationState(tp.getRouteToState());
                dto.setCapacityUnit(tp.getCapacityUnit());
                if (dto.getWeight() == null) {
                    dto.setWeight(dto.getRequestedCapacity() != null ? dto.getRequestedCapacity() : tp.getAvailableCapacity());
                }
            }
        }
        return dto;
    }
}
