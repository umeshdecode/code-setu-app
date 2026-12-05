package com.cargosetu.quotation.service;

import com.cargosetu.model.OptionItem;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;

/**
 * Suggests a truck for a move from its surveyed volume and weight. Truck sizes and the
 * packing margin come from the TRUCK_SIZE and QUOTATION_RULE option lists.
 */
@Service
public class TruckSuggestionService {

    private final OptionListService options;

    public TruckSuggestionService(OptionListService options) {
        this.options = options;
    }

    public record Suggestion(String truckCode, String truckLabel, int trips, BigDecimal neededCft) {
    }

    /** Smallest truck that fits volume + margin and weight in one trip, else the largest one with enough trips. */
    public Suggestion suggest(BigDecimal totalCft, BigDecimal totalKg) {
        if (totalCft == null || totalCft.signum() <= 0) return null;
        BigDecimal margin = BigDecimal.valueOf(options.meta(OptionLists.QUOTATION_RULE, "PACKING_MARGIN_PERCENT")
                .path("value").asDouble(20));
        BigDecimal needed = totalCft.multiply(BigDecimal.ONE.add(margin.movePointLeft(2))).setScale(0, RoundingMode.CEILING);
        double kg = totalKg == null ? 0 : totalKg.doubleValue();
        List<OptionItem> trucks = options.list(OptionLists.TRUCK_SIZE).stream()
                .filter(t -> cft(t) > 0)
                .sorted(Comparator.comparingDouble(TruckSuggestionService::cft))
                .toList();
        if (trucks.isEmpty()) return null;
        for (OptionItem t : trucks) {
            double payload = OptionListService.parseMeta(t).path("payloadKg").asDouble(Double.MAX_VALUE);
            if (cft(t) >= needed.doubleValue() && payload >= kg) {
                return new Suggestion(t.getCode(), t.getLabel(), 1, needed);
            }
        }
        OptionItem largest = trucks.get(trucks.size() - 1);
        JsonNode meta = OptionListService.parseMeta(largest);
        int byVolume = (int) Math.ceil(needed.doubleValue() / cft(largest));
        double payload = meta.path("payloadKg").asDouble(0);
        int byWeight = payload > 0 ? (int) Math.ceil(kg / payload) : 1;
        return new Suggestion(largest.getCode(), largest.getLabel(), Math.max(byVolume, byWeight), needed);
    }

    /** Default volume of one item of an ITEM_VOLUME type, or null. */
    public BigDecimal defaultCft(String itemType) {
        if (itemType == null) return null;
        JsonNode v = options.meta(OptionLists.ITEM_VOLUME, itemType).path("cft");
        return v.isNumber() ? BigDecimal.valueOf(v.asDouble()) : null;
    }

    public BigDecimal defaultKg(String itemType) {
        if (itemType == null) return null;
        JsonNode v = options.meta(OptionLists.ITEM_VOLUME, itemType).path("kg");
        return v.isNumber() ? BigDecimal.valueOf(v.asDouble()) : null;
    }

    private static double cft(OptionItem t) {
        return OptionListService.parseMeta(t).path("cft").asDouble(0);
    }
}
