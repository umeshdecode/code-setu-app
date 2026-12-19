package com.cargosetu.marketplace.service;

import com.cargosetu.marketplace.dto.PriceBreakupResponse;
import com.cargosetu.marketplace.entity.LoadPost;
import com.cargosetu.marketplace.entity.MarketplaceListing;
import com.cargosetu.marketplace.entity.PlatformFeeSlab;
import com.cargosetu.marketplace.entity.TruckPost;
import com.cargosetu.marketplace.enums.ListingType;
import com.cargosetu.marketplace.enums.PaymentTermType;
import com.cargosetu.marketplace.repository.PlatformFeeSlabRepository;
import com.cargosetu.marketplace.repository.TruckPostRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Works out the payment breakup of a freight amount (advance, balance, platform fee, what each
 * side pays or keeps) and the bid limits of a listing. All rates come from the database:
 * tblm_mkt_platform_fee for the fee and marketplace_config for the rest.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PriceBreakupService {

    public static final String PAYER_TRANSPORTER = "TRANSPORTER";
    public static final String PAYER_SHIPPER = "SHIPPER";
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final PlatformFeeSlabRepository feeRepository;
    private final MarketplaceSettings settings;
    private final TruckPostRepository truckPostRepository;

    /** Breakup for a freight amount, with the listing's own terms and bid limits when given. */
    public PriceBreakupResponse breakup(BigDecimal freight, PaymentTermType terms, Integer advancePercent,
                                        MarketplaceListing listing) {
        BigDecimal amount = whole(freight == null ? BigDecimal.ZERO : freight.max(BigDecimal.ZERO));
        LoadPost load = listing != null ? listing.getLoadPost() : null;
        TruckPost truck = listing != null && ListingType.TRUCK_POST.equals(listing.getType())
                ? (listing.getTruckPost() != null ? listing.getTruckPost()
                    : truckPostRepository.findByListingId(listing.getId()).orElse(null))
                : null;
        if (terms == null && load != null) terms = load.getPaymentTerms();
        if (advancePercent == null && load != null) advancePercent = load.getAdvancePercentage();

        int advPct = advancePercentFor(terms, advancePercent);
        BigDecimal advance = whole(amount.multiply(BigDecimal.valueOf(advPct)).divide(HUNDRED, 2, RoundingMode.HALF_UP));
        BigDecimal balance = amount.subtract(advance);

        String listingType = listing != null && listing.getType() != null ? listing.getType().name() : null;
        PlatformFeeSlab slab = slabFor(amount, listingType);
        BigDecimal fee = feeFor(amount, slab);
        String payer = slab != null && PAYER_SHIPPER.equalsIgnoreCase(slab.getPayer()) ? PAYER_SHIPPER : PAYER_TRANSPORTER;

        PriceBreakupResponse.PriceBreakupResponseBuilder b = PriceBreakupResponse.builder()
                .freight(amount)
                .paymentTerms(terms != null ? terms.name() : PaymentTermType.ADVANCE_PERCENT.name())
                .advancePercent(advPct)
                .advanceAmount(advance)
                .advanceDueHours(advPct > 0 ? settings.integer(MarketplaceSettings.ADVANCE_DUE_HOURS, 24) : 0)
                .balanceAmount(balance)
                .balanceDueHours(settings.integer(MarketplaceSettings.BALANCE_DUE_HOURS, 48))
                .platformFee(fee)
                .platformFeePayer(payer)
                .transporterReceives(PAYER_TRANSPORTER.equals(payer) ? amount.subtract(fee) : amount)
                .shipperPays(PAYER_SHIPPER.equals(payer) ? amount.add(fee) : amount)
                .bidStep(Math.max(1, settings.integer(MarketplaceSettings.BID_STEP, 100)));

        BigDecimal asking = askingPrice(listing, load, truck);
        if (asking != null) {
            boolean negotiable = negotiable(listing, load, truck);
            b.askingPrice(asking)
             .instantBook(instantBookOn(listing, load, truck))
             .priceNegotiable(negotiable)
             .minBid(negotiable ? whole(asking.multiply(BigDecimal.valueOf(settings.integer(MarketplaceSettings.BID_MIN_PERCENT, 70)))
                     .divide(HUNDRED, 2, RoundingMode.HALF_UP)) : asking)
             .maxBid(negotiable ? whole(asking.multiply(BigDecimal.valueOf(settings.integer(MarketplaceSettings.BID_MAX_PERCENT, 150)))
                     .divide(HUNDRED, 2, RoundingMode.HALF_UP)) : asking);
        } else if (listing != null) {
            b.instantBook(false).priceNegotiable(true);
        }
        return b.build();
    }

    /** Platform fee on a freight amount, or zero when fees are switched off or no slab matches. */
    public BigDecimal platformFee(BigDecimal freight, String listingType) {
        return feeFor(whole(freight == null ? BigDecimal.ZERO : freight), slabFor(freight, listingType));
    }

    /** Who pays the platform fee for this freight amount. */
    public String platformFeePayer(BigDecimal freight, String listingType) {
        PlatformFeeSlab slab = slabFor(freight, listingType);
        return slab != null && PAYER_SHIPPER.equalsIgnoreCase(slab.getPayer()) ? PAYER_SHIPPER : PAYER_TRANSPORTER;
    }

    /** The rate a bid must reach to book instantly, or null when the listing has none. */
    public BigDecimal askingPrice(MarketplaceListing listing) {
        if (listing == null) return null;
        TruckPost truck = ListingType.TRUCK_POST.equals(listing.getType())
                ? (listing.getTruckPost() != null ? listing.getTruckPost()
                    : truckPostRepository.findByListingId(listing.getId()).orElse(null))
                : null;
        return askingPrice(listing, listing.getLoadPost(), truck);
    }

    /** True when the poster fixed the price: offers must equal the asking price. */
    public boolean priceLocked(MarketplaceListing listing) {
        if (listing == null) return false;
        TruckPost truck = truckOf(listing);
        return askingPrice(listing, listing.getLoadPost(), truck) != null && !negotiable(listing, listing.getLoadPost(), truck);
    }

    private TruckPost truckOf(MarketplaceListing listing) {
        return ListingType.TRUCK_POST.equals(listing.getType())
                ? (listing.getTruckPost() != null ? listing.getTruckPost()
                    : truckPostRepository.findByListingId(listing.getId()).orElse(null))
                : null;
    }

    private boolean negotiable(MarketplaceListing listing, LoadPost load, TruckPost truck) {
        if (listing != null && ListingType.LOAD_POST.equals(listing.getType())) {
            return load == null || !Boolean.FALSE.equals(load.getPriceNegotiable());
        }
        return truck == null || !Boolean.FALSE.equals(truck.getPriceNegotiable());
    }

    /** True when a bid at exactly the asking rate confirms the booking at once. */
    public boolean instantBookOn(MarketplaceListing listing) {
        if (listing == null) return false;
        TruckPost truck = ListingType.TRUCK_POST.equals(listing.getType())
                ? (listing.getTruckPost() != null ? listing.getTruckPost()
                    : truckPostRepository.findByListingId(listing.getId()).orElse(null))
                : null;
        return askingPrice(listing, listing.getLoadPost(), truck) != null && instantBookOn(listing, listing.getLoadPost(), truck);
    }

    /** Lowest and highest bid allowed on a listing with an asking rate; null bounds mean no limit. */
    public BigDecimal[] bidLimits(MarketplaceListing listing) {
        BigDecimal asking = askingPrice(listing);
        if (asking == null) return new BigDecimal[]{null, null};
        if (priceLocked(listing)) return new BigDecimal[]{asking, asking};
        return new BigDecimal[]{
                whole(asking.multiply(BigDecimal.valueOf(settings.integer(MarketplaceSettings.BID_MIN_PERCENT, 70))).divide(HUNDRED, 2, RoundingMode.HALF_UP)),
                whole(asking.multiply(BigDecimal.valueOf(settings.integer(MarketplaceSettings.BID_MAX_PERCENT, 150))).divide(HUNDRED, 2, RoundingMode.HALF_UP))
        };
    }

    // ───────────────────────────── helpers ─────────────────────────────

    int advancePercentFor(PaymentTermType terms, Integer requested) {
        if (terms != null) {
            switch (terms) {
                case FULL_ADVANCE, CASH_TO_DRIVER: return 100;
                case HALF_ADVANCE: return 50;
                case TO_PAY, CREDIT: return 0;
                default: break;
            }
        }
        int pct = requested != null ? requested : settings.integer(MarketplaceSettings.ADVANCE_DEFAULT_PERCENT, 50);
        return Math.max(0, Math.min(100, pct));
    }

    private BigDecimal askingPrice(MarketplaceListing listing, LoadPost load, TruckPost truck) {
        BigDecimal price = null;
        if (listing != null && ListingType.LOAD_POST.equals(listing.getType()) && load != null) {
            price = load.getAskingPrice();
        } else if (truck != null) {
            price = truck.getFixedFreight();
        }
        return price != null && price.compareTo(BigDecimal.ZERO) > 0 ? whole(price) : null;
    }

    private boolean instantBookOn(MarketplaceListing listing, LoadPost load, TruckPost truck) {
        if (listing != null && ListingType.LOAD_POST.equals(listing.getType())) {
            return load != null && !Boolean.FALSE.equals(load.getInstantBook());
        }
        return truck != null && !Boolean.FALSE.equals(truck.getInstantBook());
    }

    PlatformFeeSlab slabFor(BigDecimal freight, String listingType) {
        if (freight == null || !settings.flag(MarketplaceSettings.PLATFORM_FEE_ENABLED, true)) return null;
        List<PlatformFeeSlab> slabs;
        try {
            slabs = feeRepository.findByActiveTrueOrderByMinFreightAsc();
        } catch (Exception e) {
            log.warn("Could not read platform fee slabs: {}", e.getMessage());
            return null;
        }
        PlatformFeeSlab generic = null;
        for (PlatformFeeSlab s : slabs) {
            if (!inSlab(freight, s)) continue;
            String type = s.getListingType() == null ? "ALL" : s.getListingType();
            if (listingType != null && type.equalsIgnoreCase(listingType)) return s; // exact type wins
            if ("ALL".equalsIgnoreCase(type) && generic == null) generic = s;
        }
        return generic;
    }

    private static boolean inSlab(BigDecimal freight, PlatformFeeSlab s) {
        BigDecimal min = s.getMinFreight() == null ? BigDecimal.ZERO : s.getMinFreight();
        if (freight.compareTo(min) < 0) return false;
        return s.getMaxFreight() == null || freight.compareTo(s.getMaxFreight()) < 0;
    }

    static BigDecimal feeFor(BigDecimal freight, PlatformFeeSlab slab) {
        if (slab == null || slab.getFeeValue() == null || freight == null || freight.signum() <= 0) return BigDecimal.ZERO;
        BigDecimal fee = PlatformFeeSlab.PERCENT.equalsIgnoreCase(slab.getFeeType())
                ? freight.multiply(slab.getFeeValue()).divide(HUNDRED, 2, RoundingMode.HALF_UP)
                : slab.getFeeValue();
        if (slab.getMinFee() != null) fee = fee.max(slab.getMinFee());
        if (slab.getMaxFee() != null) fee = fee.min(slab.getMaxFee());
        return whole(fee.min(freight).max(BigDecimal.ZERO));
    }

    static BigDecimal whole(BigDecimal v) {
        return v == null ? null : v.setScale(0, RoundingMode.HALF_UP);
    }
}
