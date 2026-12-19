package com.cargosetu.marketplace.service;

import com.cargosetu.model.OptionItem;
import com.cargosetu.service.OptionListService;
import com.cargosetu.utils.OptionLists;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Marketplace truck types: a body type (VEHICLE_BODY_TYPE) and a length bucket (VEHICLE_LENGTH),
 * both option lists in the database. A fleet vehicle's truck_type is its body code, and its
 * length in feet falls into one bucket (meta minFt..maxFt).
 */
@Service
@RequiredArgsConstructor
public class VehicleCatalog {

    private final OptionListService options;

    public boolean isBody(String code) {
        return code != null && options.isValid(OptionLists.VEHICLE_BODY_TYPE, code);
    }

    public boolean isLength(String code) {
        return code != null && options.isValid(OptionLists.VEHICLE_LENGTH, code);
    }

    /** Length bucket holding this many feet, or null. */
    public String lengthCodeForFeet(Double feet) {
        if (feet == null || feet <= 0) return null;
        for (OptionItem o : options.list(OptionLists.VEHICLE_LENGTH)) {
            JsonNode meta = OptionListService.parseMeta(o);
            double min = meta.path("minFt").asDouble(0);
            double max = meta.path("maxFt").asDouble(Double.MAX_VALUE);
            if (feet >= min && feet <= max) return o.getCode();
        }
        return null;
    }

    /** "Open · 19-22 ft", "Container", or null when neither code is known. */
    public String label(String bodyCode, String lengthCode) {
        String body = isBody(bodyCode) ? options.labelOf(OptionLists.VEHICLE_BODY_TYPE, bodyCode) : null;
        String length = isLength(lengthCode) ? options.labelOf(OptionLists.VEHICLE_LENGTH, lengthCode) : null;
        if (body == null && length == null) return null;
        if (body == null) return length;
        return length == null ? body : body + " · " + length;
    }
}
