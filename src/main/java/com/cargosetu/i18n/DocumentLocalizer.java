package com.cargosetu.i18n;

import java.io.IOException;
import java.io.InputStream;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Prints a rendered document in Hindi or in Hindi and English. Every piece of text between
 * tags that matches a phrase is replaced (bilingual keeps the English: "Date / तारीख").
 * What people typed (names, addresses, notes) has no phrase, so it stays as written.
 * Hindi output gets the Noto Sans Devanagari font embedded, so it never prints as boxes,
 * whatever fonts the server has.
 */
public final class DocumentLocalizer {

    /** Document languages (option list DOCUMENT_LANGUAGE). */
    public static final String EN = "EN";
    public static final String HI = "HI";
    public static final String BILINGUAL = "BILINGUAL";

    private static final Pattern SKIP = Pattern.compile("(?is)<(style|script)\\b.*?</\\1>");
    private static final Pattern TEXT = Pattern.compile(">([^<>]+)<");
    private static final Pattern FONT_FAMILY = Pattern.compile("font-family\\s*:\\s*");
    private static final String FONT_NAME = "CS Devanagari";

    private static volatile String fontCss;

    private DocumentLocalizer() {
    }

    /** EN, HI or BILINGUAL from any spelling; null or unknown gives EN. */
    public static String normalize(String lang) {
        if (lang == null || lang.isBlank()) return EN;
        String v = lang.trim().toUpperCase();
        if (v.startsWith("BI")) return BILINGUAL;
        if (v.startsWith("HI")) return HI;
        return EN;
    }

    public static String localize(String html, PhraseBook phrases, String docLang) {
        String lang = normalize(docLang);
        if (EN.equals(lang) || html == null) return html;
        boolean bilingual = BILINGUAL.equals(lang);
        StringBuilder out = new StringBuilder(html.length() + 1024);
        Matcher skip = SKIP.matcher(html);
        int last = 0;
        while (skip.find()) {
            out.append(translateText(html.substring(last, skip.start()), phrases, bilingual));
            out.append(withDevanagariFont(skip.group()));
            last = skip.end();
        }
        out.append(translateText(html.substring(last), phrases, bilingual));
        return addFont(out.toString());
    }

    private static String translateText(String part, PhraseBook phrases, boolean bilingual) {
        Matcher m = TEXT.matcher(part);
        StringBuilder sb = new StringBuilder(part.length());
        int last = 0;
        while (m.find()) {
            String raw = m.group(1);
            String replacement = raw;
            if (!raw.isBlank()) {
                String text = unescape(raw);
                String hindi = phrases.translate(text);
                if (hindi != null && !hindi.equals(text.trim())) {
                    String lead = raw.substring(0, raw.length() - raw.stripLeading().length());
                    String trail = raw.substring(raw.stripTrailing().length());
                    // Bilingual repeats fixed labels in both languages; text holding data
                    // (amounts, names, counts) is shown once, in Hindi, so values don't print twice.
                    String shown = bilingual && phrases.isExact(text) ? text.trim() + " / " + hindi : hindi;
                    replacement = lead + escape(shown) + trail;
                }
            }
            sb.append(part, last, m.start(1)).append(replacement);
            last = m.end(1);
        }
        sb.append(part.substring(last));
        // Inline style="font-family: ..." attributes get the Hindi font too.
        return withDevanagariFont(sb.toString());
    }

    /** Puts the Devanagari face first in every font stack; it only covers Hindi letters. */
    static String withDevanagariFont(String css) {
        if (!css.contains("font-family")) return css;
        return FONT_FAMILY.matcher(css).replaceAll("font-family: \"" + FONT_NAME + "\", ");
    }

    private static String addFont(String html) {
        String style = "<style>" + fontCss() + " body { font-family: \"" + FONT_NAME + "\", Arial, sans-serif; }</style>";
        int head = html.indexOf("<head>");
        if (head >= 0) {
            return html.substring(0, head + 6) + style + html.substring(head + 6);
        }
        return style + html;
    }

    private static String fontCss() {
        String css = fontCss;
        if (css == null) {
            String range = "unicode-range: U+0900-097F, U+1CD0-1CFF, U+200C-200D, U+20B9, U+25CC, U+A830-A839, U+A8E0-A8FF;";
            css = "@font-face { font-family: \"" + FONT_NAME + "\"; font-weight: 400; " + range
                    + " src: url(data:font/ttf;base64," + base64("fonts/NotoSansDevanagari-Regular.ttf") + ") format(\"truetype\"); }"
                    + "@font-face { font-family: \"" + FONT_NAME + "\"; font-weight: 700; " + range
                    + " src: url(data:font/ttf;base64," + base64("fonts/NotoSansDevanagari-Bold.ttf") + ") format(\"truetype\"); }";
            fontCss = css;
        }
        return css;
    }

    private static String base64(String resource) {
        try (InputStream in = DocumentLocalizer.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) throw new IllegalStateException("Missing font " + resource);
            return Base64.getEncoder().encodeToString(in.readAllBytes());
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read font " + resource, e);
        }
    }

    static String unescape(String s) {
        if (s.indexOf('&') < 0) return s;
        return s.replace("&#160;", " ").replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'").replace("&amp;", "&");
    }

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
