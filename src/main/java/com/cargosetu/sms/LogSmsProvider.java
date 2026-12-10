package com.cargosetu.sms;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/** Local runs and CI: writes the message to the server log, sends nothing. */
@Slf4j
@Component
public class LogSmsProvider implements SmsProvider {

    @Override
    public String name() {
        return "log";
    }

    @Override
    public void send(String phoneE164, String text) {
        log.warn("[SMS log provider] to {}: {}", phoneE164, text);
    }

    @Override
    public boolean capped() {
        return false;
    }
}
