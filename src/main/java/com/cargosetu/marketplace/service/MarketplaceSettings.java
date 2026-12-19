package com.cargosetu.marketplace.service;

import com.cargosetu.marketplace.entity.MarketplaceConfig;
import com.cargosetu.marketplace.repository.MarketplaceConfigRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * Typed reads of marketplace_config rows, each with a safe default so a missing or bad row
 * never breaks a request. Values are read on every call, so an edit in the table applies at once.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class MarketplaceSettings {

    public static final String BID_STEP = "bid.step";
    public static final String BID_MIN_PERCENT = "bid.min.percent";
    public static final String BID_MAX_PERCENT = "bid.max.percent";
    public static final String ADVANCE_DEFAULT_PERCENT = "payment.advance.default.percent";
    public static final String ADVANCE_DUE_HOURS = "payment.advance.due.hours";
    public static final String BALANCE_DUE_HOURS = "payment.balance.due.hours";
    public static final String PLATFORM_FEE_ENABLED = "platform.fee.enabled";

    private final MarketplaceConfigRepository configRepository;

    public String text(String key) {
        try {
            return configRepository.findByConfigKey(key).map(MarketplaceConfig::getConfigValue)
                    .map(String::trim).filter(v -> !v.isEmpty()).orElse(null);
        } catch (Exception e) {
            log.warn("Could not read marketplace setting {}: {}", key, e.getMessage());
            return null;
        }
    }

    public int integer(String key, int fallback) {
        String v = text(key);
        if (v == null) return fallback;
        try {
            return new BigDecimal(v).intValue();
        } catch (NumberFormatException e) {
            log.warn("Marketplace setting {} is not a number: {}", key, v);
            return fallback;
        }
    }

    public boolean flag(String key, boolean fallback) {
        String v = text(key);
        return v == null ? fallback : Boolean.parseBoolean(v);
    }
}
