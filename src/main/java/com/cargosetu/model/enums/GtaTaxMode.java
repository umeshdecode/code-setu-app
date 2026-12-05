package com.cargosetu.model.enums;

/**
 * How a goods transport agency charges GST on freight.
 * RCM: recipient pays under reverse charge (default).
 * FORWARD_5: GTA charges 5% without ITC.
 * FORWARD_18: GTA charges 18% with ITC (replaced the 12% slab from 22 Sep 2025).
 */
public enum GtaTaxMode {
    RCM,
    FORWARD_5,
    FORWARD_18
}
