package com.cargosetu.sms;

/** The provider's daily SMS cap (app.sms.daily-cap) is used up for today. */
public class SmsCapReachedException extends Exception {
    public SmsCapReachedException(String message) {
        super(message);
    }
}
