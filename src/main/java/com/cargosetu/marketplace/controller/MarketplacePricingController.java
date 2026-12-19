package com.cargosetu.marketplace.controller;

import com.cargosetu.config.utils.UrlConstants.MarketplaceUrlConstants;
import com.cargosetu.marketplace.dto.PriceBreakupResponse;
import com.cargosetu.marketplace.entity.MarketplaceListing;
import com.cargosetu.marketplace.enums.PaymentTermType;
import com.cargosetu.marketplace.repository.MarketplaceListingRepository;
import com.cargosetu.marketplace.service.PriceBreakupService;
import com.cargosetu.marketplace.util.MarketplaceResponses;
import com.cargosetu.utils.BaseURL;
import com.cargosetu.utils.CommonStatusCode;
import com.cargosetu.utils.GenericDataDTO;
import com.cargosetu.utils.PermissionConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

/**
 * GET /marketplace/price-breakup?amount=33100[&listingId=..][&paymentTerms=..][&advancePercentage=..]
 * returns the advance, balance, platform fee and net amounts for a freight amount, plus the
 * listing's asking rate, instant-book flag and bid limits when a listing is given.
 */
@RestController
@Slf4j
@RequiredArgsConstructor
@RequestMapping(BaseURL.BASE_URL + MarketplaceUrlConstants.MARKETPLACE)
public class MarketplacePricingController {

    private final PriceBreakupService priceBreakupService;
    private final MarketplaceListingRepository listingRepository;

    @GetMapping("/price-breakup")
    @PreAuthorize("hasAnyAuthority('" + PermissionConstants.MARKETPLACE_LOAD_READ + "','"
            + PermissionConstants.MARKETPLACE_TRUCK_READ + "')")
    public ResponseEntity<?> priceBreakup(@RequestParam(value = "amount", required = false) BigDecimal amount,
                                          @RequestParam(value = "listingId", required = false) Long listingId,
                                          @RequestParam(value = "paymentTerms", required = false) String paymentTerms,
                                          @RequestParam(value = "advancePercentage", required = false) Integer advancePercentage) {
        try {
            MarketplaceListing listing = listingId != null ? listingRepository.findById(listingId).orElse(null) : null;
            if (listingId != null && listing == null) {
                return MarketplaceResponses.of(MarketplaceResponses.fail(CommonStatusCode.NOT_FOUND, "Listing not found"));
            }
            if (advancePercentage != null && (advancePercentage < 0 || advancePercentage > 100)) {
                return MarketplaceResponses.of(MarketplaceResponses.fail(CommonStatusCode.FAIL,
                        "Advance percentage must be between 0 and 100"));
            }
            BigDecimal freight = amount;
            if (freight == null && listing != null) freight = priceBreakupService.askingPrice(listing);
            PaymentTermType terms = paymentTerms == null || paymentTerms.isBlank() ? null : PaymentTermType.fromString(paymentTerms);
            PriceBreakupResponse breakup = priceBreakupService.breakup(freight, terms, advancePercentage, listing);

            GenericDataDTO response = new GenericDataDTO();
            response.setData(breakup);
            response.setResponseCode(CommonStatusCode.SUCCESS);
            response.setResponseMessege("Price breakup worked out");
            return MarketplaceResponses.of(response);
        } catch (Exception e) {
            log.error("Error working out price breakup", e);
            return MarketplaceResponses.error();
        }
    }
}
