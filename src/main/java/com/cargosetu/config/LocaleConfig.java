package com.cargosetu.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;

import java.util.List;
import java.util.Locale;

/**
 * The apps send Accept-Language (en or hi) on every call. Option list labels, server
 * messages and PDFs follow it; anything else falls back to English.
 */
@Configuration
public class LocaleConfig {

    public static final Locale HINDI = Locale.forLanguageTag("hi");

    @Bean
    public LocaleResolver localeResolver() {
        AcceptHeaderLocaleResolver resolver = new AcceptHeaderLocaleResolver();
        resolver.setSupportedLocales(List.of(Locale.ENGLISH, HINDI));
        resolver.setDefaultLocale(Locale.ENGLISH);
        return resolver;
    }
}
