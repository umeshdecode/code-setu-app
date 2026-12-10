package com.cargosetu.sms;

/**
 * Sends one SMS. Pick the implementation with {@code app.sms.provider}
 * (log, android_gateway, later msg91); switching needs no code change.
 */
public interface SmsProvider {

    /** Value of app.sms.provider that selects this provider. */
    String name();

    /**
     * @param phoneE164 recipient, e.g. +919876543210
     * @throws SmsSendException when the provider refused or could not be reached
     */
    void send(String phoneE164, String text) throws SmsSendException;

    /** Whether sends count against app.sms.daily-cap (true for a SIM with a daily quota). */
    default boolean capped() {
        return true;
    }
}
