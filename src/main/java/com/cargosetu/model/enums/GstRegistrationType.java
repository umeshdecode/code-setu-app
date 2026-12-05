package com.cargosetu.model.enums;

/** GST registration status of a company. UNREGISTERED companies issue a bill of supply without GST. */
public enum GstRegistrationType {
    REGULAR,
    COMPOSITION,
    UNREGISTERED;

    public boolean requiresGstin() {
        return this != UNREGISTERED;
    }
}
