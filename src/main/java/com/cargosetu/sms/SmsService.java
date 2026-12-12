package com.cargosetu.sms;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Sends SMS through the configured {@link SmsProvider} (app.sms.provider) and stops before the
 * SIM's daily quota: at most app.sms.daily-cap messages a day (counted from tblt_sms_log,
 * day boundary in app.sms.cap-zone), with a warning at 80%.
 */
@Slf4j
@Service
public class SmsService {

    private final SmsProvider provider;
    private final SmsLogRepository logRepository;
    private final int dailyCap;
    private final ZoneId capZone;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public SmsService(List<SmsProvider> providers,
                      SmsLogRepository logRepository,
                      @Value("${app.sms.provider:log}") String providerName,
                      @Value("${app.sms.daily-cap:90}") int dailyCap,
                      @Value("${app.sms.cap-zone:Asia/Kolkata}") String capZone) {
        this(providers, logRepository, providerName, dailyCap, ZoneId.of(capZone), Clock.systemDefaultZone());
    }

    SmsService(List<SmsProvider> providers, SmsLogRepository logRepository, String providerName,
               int dailyCap, ZoneId capZone, Clock clock) {
        this.provider = providers.stream()
                .filter(p -> p.name().equalsIgnoreCase(providerName.trim()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Unknown app.sms.provider '" + providerName
                        + "'; use one of " + providers.stream().map(SmsProvider::name).toList()));
        this.logRepository = logRepository;
        this.dailyCap = dailyCap;
        this.capZone = capZone;
        this.clock = clock;
        log.info("SMS provider: {} (daily cap {})", provider.name(), provider.capped() ? dailyCap : "none");
    }

    public String providerName() {
        return provider.name();
    }

    /** SMS sent today by the current provider. */
    public long sentToday() {
        LocalDateTime startOfDay = LocalDate.now(clock.withZone(capZone)).atStartOfDay(capZone)
                .withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime();
        return logRepository.countByProviderAndStatusAndCreatedAtGreaterThanEqual(
                provider.name(), SmsLog.Status.SENT, startOfDay);
    }

    /**
     * @throws SmsCapReachedException when today's cap is used up (nothing sent)
     * @throws SmsSendException       when the provider failed
     */
    public void send(String phoneE164, String text, String purpose) throws SmsCapReachedException, SmsSendException {
        if (provider.capped() && dailyCap > 0) {
            long sent = sentToday();
            if (sent >= dailyCap) {
                record(phoneE164, purpose, SmsLog.Status.CAP_REACHED, "daily cap " + dailyCap);
                log.error("Daily SMS cap reached ({} of {}) for provider {}", sent, dailyCap, provider.name());
                throw new SmsCapReachedException("Daily SMS limit reached");
            }
            if (sent + 1 == (long) Math.ceil(dailyCap * 0.8)) {
                log.warn("SMS usage at 80% of today's cap ({} of {})", sent + 1, dailyCap);
            }
        }
        try {
            provider.send(phoneE164, text);
        } catch (SmsSendException e) {
            record(phoneE164, purpose, SmsLog.Status.FAILED, e.getMessage());
            log.error("SMS via {} failed: {}", provider.name(), e.getMessage());
            throw e;
        }
        record(phoneE164, purpose, SmsLog.Status.SENT, null);
    }

    private void record(String phone, String purpose, SmsLog.Status status, String error) {
        SmsLog row = new SmsLog();
        row.setProvider(provider.name());
        row.setPhoneE164(phone);
        row.setPurpose(purpose);
        row.setStatus(status);
        row.setError(error != null && error.length() > 500 ? error.substring(0, 500) : error);
        logRepository.save(row);
    }
}
