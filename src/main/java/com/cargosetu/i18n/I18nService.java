package com.cargosetu.i18n;

import com.cargosetu.model.OptionItem;
import com.cargosetu.model.OptionItemI18n;
import com.cargosetu.service.OptionCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Map;

/**
 * Hindi for server messages, option labels and document labels. English is the source:
 * anything without a translation stays English, so a new screen or option never breaks.
 */
@Service
@RequiredArgsConstructor
public class I18nService {

    public static final String PHRASES_HI = "i18n/phrases_hi.tsv";

    private static final PhraseBook HINDI = PhraseBook.load(PHRASES_HI);

    private final OptionCatalog catalog;

    /** The message in the request's language (Accept-Language). */
    public String message(String english) {
        return message(english, Lang.current());
    }

    public String message(String english, String lang) {
        if (english == null || Lang.isEnglish(lang)) return english;
        String hi = HINDI.translate(english);
        return hi != null ? hi : english;
    }

    /** Label of an option in a language, falling back to the English label. */
    public String optionLabel(OptionItem o, String lang) {
        if (Lang.isEnglish(lang)) return o.getLabel();
        OptionItemI18n t = catalog.translations(lang).get(o.getListCode() + "|" + o.getCode());
        return t != null && StringUtils.hasText(t.getLabel()) ? t.getLabel() : o.getLabel();
    }

    public String optionDescription(OptionItem o, String lang) {
        if (Lang.isEnglish(lang)) return o.getDescription();
        OptionItemI18n t = catalog.translations(lang).get(o.getListCode() + "|" + o.getCode());
        return t != null && StringUtils.hasText(t.getDescription()) ? t.getDescription() : o.getDescription();
    }

    /**
     * Phrases for printing a document in Hindi: the phrase file plus every translated option
     * label and description (copy names, packing conditions, payment modes, declarations ...).
     */
    public PhraseBook documentPhrases(String lang) {
        PhraseBook book = new PhraseBook();
        if (Lang.isEnglish(lang)) return book;
        for (Map.Entry<String, OptionItemI18n> e : catalog.translations(lang).entrySet()) {
            OptionItemI18n t = e.getValue();
            for (OptionItem o : catalog.activeList(t.getListCode())) {
                if (!o.getCode().equals(t.getCode())) continue;
                book.put(o.getLabel(), t.getLabel());
                book.put(o.getDescription(), t.getDescription());
            }
        }
        // The phrase file wins over option labels that happen to read the same.
        book.putAll(HINDI);
        return book;
    }

    /** Hindi for a fixed message without a Spring bean (filters, static helpers); English otherwise. */
    public static String translate(String english, String lang) {
        if (english == null || Lang.isEnglish(lang)) return english;
        String hi = HINDI.translate(english);
        return hi != null ? hi : english;
    }

    static PhraseBook hindiPhrases() {
        return HINDI;
    }
}
