package com.cargosetu.i18n;

import org.springframework.context.i18n.LocaleContextHolder;

import java.util.Locale;

/**
 * Language codes. Users and option translations use APP_LANGUAGE codes (EN, HI);
 * HTTP requests carry the locale in Accept-Language (en, hi).
 */
public final class Lang {
    public static final String EN = "EN";
    public static final String HI = "HI";

    private Lang() {
    }

    /** Language of the current request, from Accept-Language: HI for Hindi, else EN. */
    public static String current() {
        return of(LocaleContextHolder.getLocale());
    }

    public static String of(Locale locale) {
        return locale != null && "hi".equals(locale.getLanguage()) ? HI : EN;
    }

    /** EN, HI from any spelling (en, hi, hi-IN, Hindi); null for blank, EN for unknown. */
    public static String normalize(String value) {
        if (value == null || value.isBlank()) return null;
        String v = value.trim().toLowerCase(Locale.ROOT);
        return v.startsWith("hi") ? HI : EN;
    }

    public static boolean isEnglish(String lang) {
        return lang == null || EN.equals(lang);
    }
}
