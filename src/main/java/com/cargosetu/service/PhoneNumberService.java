package com.cargosetu.service;

import com.cargosetu.model.OptionItem;
import com.cargosetu.utils.OptionLists;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.Optional;

/**
 * Splits phone numbers into a dial code (from option list COUNTRY_DIAL_CODE, e.g. +91)
 * and the national number, so every client stores and compares them the same way.
 * Accepts "+919876543210", "919876543210", "09876543210" or "9876543210" with a code.
 */
@Service
@RequiredArgsConstructor
public class PhoneNumberService {

    private final OptionListService optionListService;

    /** A phone number as dial code + national digits. */
    public record Phone(String countryCode, String number) {
        public String full() {
            return countryCode + number;
        }
    }

    /** Result of {@link #normalize}: the phone, or an error message for the user. */
    public record Result(Phone phone, String error) {
        static Result ok(Phone p) { return new Result(p, null); }
        static Result fail(String e) { return new Result(null, e); }
    }

    public String defaultCode() {
        String code = optionListService.defaultCode(OptionLists.COUNTRY_DIAL_CODE);
        return code != null ? code : "+91";
    }

    /** Digits expected after the dial code (meta "digits"), or 0 when any length is allowed. */
    public int digitsFor(String code) {
        return optionListService.meta(OptionLists.COUNTRY_DIAL_CODE, code).path("digits").asInt(0);
    }

    /**
     * Strict normalisation used when saving. A blank number gives a null phone and no error.
     *
     * @param code   dial code chosen by the user, may be null (taken from a leading "+" or the default)
     * @param number what the user typed
     */
    public Result normalize(String code, String number) {
        Phone p = split(code, number);
        if (p == null) return Result.ok(null);
        if (!optionListService.isValid(OptionLists.COUNTRY_DIAL_CODE, p.countryCode())) {
            return Result.fail("Unknown country code " + p.countryCode() + ".");
        }
        int digits = digitsFor(p.countryCode());
        if (digits > 0 && p.number().length() != digits) {
            return Result.fail("Mobile number must be " + digits + " digits for " + p.countryCode() + ".");
        }
        if (digits == 0 && (p.number().length() < 6 || p.number().length() > 14)) {
            return Result.fail("Mobile number looks wrong.");
        }
        return Result.ok(p);
    }

    /** Lenient split for old data and searches: never fails, returns null only for a blank number. */
    public Phone split(String code, String number) {
        if (number == null || number.isBlank()) return null;
        String raw = number.trim();
        String digits = raw.replaceAll("[^0-9]", "");
        if (digits.isEmpty()) return null;
        String chosen = cleanCode(code);

        if (raw.startsWith("+") || raw.startsWith("00")) {
            String intl = raw.startsWith("00") ? digits.substring(2) : digits;
            Optional<String> match = longestCodePrefix(intl);
            if (match.isPresent()) {
                return new Phone(match.get(), intl.substring(match.get().length() - 1));
            }
            return new Phone(chosen != null ? chosen : defaultCode(), intl);
        }

        String dial = chosen != null ? chosen : defaultCode();
        String codeDigits = dial.substring(1);
        int expected = digitsFor(dial);
        if (expected > 0) {
            // Country code typed without "+", e.g. 919876543210.
            if (digits.length() == expected + codeDigits.length() && digits.startsWith(codeDigits)) {
                digits = digits.substring(codeDigits.length());
            // Trunk prefix 0, e.g. 09876543210.
            } else if (digits.length() == expected + 1 && digits.startsWith("0")) {
                digits = digits.substring(1);
            }
        }
        return new Phone(dial, digits);
    }

    private Optional<String> longestCodePrefix(String intlDigits) {
        return optionListService.list(OptionLists.COUNTRY_DIAL_CODE).stream()
                .map(OptionItem::getCode)
                .filter(c -> c.length() > 1 && intlDigits.startsWith(c.substring(1)))
                .max(Comparator.comparingInt(String::length));
    }

    private static String cleanCode(String code) {
        if (code == null || code.isBlank()) return null;
        String d = code.replaceAll("[^0-9]", "");
        return d.isEmpty() ? null : "+" + d;
    }
}
