# Marketplace M1: vehicle catalogue, price breakup, platform fee, instant book

## Vehicle catalogue
- Option lists `VEHICLE_BODY_TYPE` (meta.shape = picture the app draws) and `VEHICLE_LENGTH`
  (meta.minFt / maxFt / bodies). Load posts store codes in `required_body_type` and `required_length_code`.
- `ListingService` rejects unknown codes and fills `required_truck_type` with the label ("Container · 19-22 ft")
  so older apps still show something. Load search filters by `bodyTypes` and `lengthCodes` (comma separated).
- Cargo and payment-term labels come from `MKT_CARGO_TYPE` and `MKT_PAYMENT_TERM` (codes match the enums).

## Price breakup
`GET /api/v2/cargosetu/marketplace/price-breakup?amount=&listingId=&paymentTerms=&advancePercentage=`
returns freight, advance (amount + due hours), balance, platform fee and payer, what the transporter receives,
what the shipper pays, plus the listing's asking price, instant-book flag and bid limits.
Built by `PriceBreakupService`; bookings return it as `priceBreakup`.

## Platform fee
- Slabs in `tblm_mkt_platform_fee` (min/max freight, flat fee or percent with min/max, payer, listing type).
  Seeded values are placeholders: edit the table, no code change needed.
- `marketplace_config` key `platform.fee.enabled` switches it off.
- Every booking that becomes CONFIRMED stores `platform_fee`, `platform_fee_payer` and `platform_fee_status = DUE`.
  Collecting the fee (UPI / wallet at booking) is M3.

## Instant book and bid limits
- `load_post.instant_book` / `truck_post.instant_book` (default true).
- An offer at or above the asking rate on an instant-book listing is accepted and booked at once
  (`booking.instant_booked = true`).
- Offers must be between `bid.min.percent` and `bid.max.percent` of the asking rate; the app steps by `bid.step`.
