package com.cargosetu.notification.service;

import com.cargosetu.customer.repository.CustomerRepository;
import com.cargosetu.i18n.Lang;
import com.cargosetu.repo.StaffRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Language a notification goes out in. PUSH recipients are "STAFF:12" / "CUSTOMER:7" and use
 * their saved preferred_language; email and SMS recipients use the event's language (the caller
 * passes the customer's or staff member's language). English when nothing is set.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RecipientLanguageResolver {

    private final StaffRepository staffRepository;
    private final CustomerRepository customerRepository;

    public String languageOf(String recipient, String eventLanguage) {
        String fallback = Lang.normalize(eventLanguage) == null ? Lang.EN : Lang.normalize(eventLanguage);
        if (recipient == null) return fallback;
        try {
            if (recipient.startsWith("STAFF:")) {
                Long id = Long.valueOf(recipient.substring(6));
                return staffRepository.findById(id)
                        .map(s -> orDefault(s.getPreferredLanguage(), fallback)).orElse(fallback);
            }
            if (recipient.startsWith("CUSTOMER:")) {
                Long id = Long.valueOf(recipient.substring(9));
                return customerRepository.findById(id)
                        .map(c -> orDefault(c.getPreferredLanguage(), fallback)).orElse(fallback);
            }
        } catch (RuntimeException e) {
            log.debug("Could not read the language of {}: {}", recipient, e.getMessage());
        }
        return fallback;
    }

    private static String orDefault(String saved, String fallback) {
        String lang = Lang.normalize(saved);
        return lang != null ? lang : fallback;
    }
}
