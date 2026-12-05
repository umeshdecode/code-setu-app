package com.cargosetu.model.enums;

/**
 * What kind of logistics business a company runs. Chosen in the first step of
 * company onboarding; drives which modules, customer forms and documents the
 * company sees.
 */
public enum BusinessType {
    PACKERS_MOVERS,
    TRANSPORT,
    BOTH;

    public boolean hasPackersMovers() {
        return this == PACKERS_MOVERS || this == BOTH;
    }

    public boolean hasTransport() {
        return this == TRANSPORT || this == BOTH;
    }
}
