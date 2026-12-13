package com.cargosetu.i18n;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * English to Hindi phrases, read from a tab separated file such as
 * {@code i18n/phrases_hi.tsv}. A line is {@code English<TAB>Hindi}; {@code #} starts a comment.
 * <p>
 * Matching ignores case and extra spaces. A phrase may hold {@code {}} placeholders, for example
 * {@code Subject to {} jurisdiction<TAB>{} न्यायक्षेत्र के अधीन}: the words in the placeholder are
 * kept (and translated too when they are a known phrase) and put into the Hindi in the same order.
 */
public final class PhraseBook {

    private static final Pattern SPACES = Pattern.compile("\\s+");

    private final Map<String, String> exact = new HashMap<>();
    private final List<PatternPhrase> patterns = new ArrayList<>();

    private record PatternPhrase(Pattern pattern, String target) {
    }

    public static PhraseBook load(String resource) {
        PhraseBook book = new PhraseBook();
        try (InputStream in = PhraseBook.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) return book;
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) continue;
                int tab = line.indexOf('\t');
                if (tab <= 0) continue;
                book.put(line.substring(0, tab), line.substring(tab + 1).trim());
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + resource, e);
        }
        return book;
    }

    /** Adds one phrase. Later entries replace earlier ones with the same English. */
    public void put(String english, String hindi) {
        if (english == null || hindi == null || english.isBlank() || hindi.isBlank()) return;
        String key = key(english);
        if (key.contains("{}")) {
            StringBuilder regex = new StringBuilder("^");
            String[] parts = key.split("\\{}", -1);
            for (int i = 0; i < parts.length; i++) {
                regex.append(Pattern.quote(parts[i]));
                if (i < parts.length - 1) regex.append("(.+?)");
            }
            regex.append("$");
            patterns.add(new PatternPhrase(Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE | Pattern.DOTALL), hindi.trim()));
        } else {
            exact.put(key, hindi.trim());
        }
    }

    public void putAll(PhraseBook other) {
        exact.putAll(other.exact);
        patterns.addAll(other.patterns);
    }

    public int size() {
        return exact.size() + patterns.size();
    }

    /** True when the whole text is a fixed phrase (no placeholder holding data). */
    public boolean isExact(String text) {
        return text != null && exact.containsKey(key(text));
    }

    /** Hindi for the text, or null when the phrase book has no match. */
    public String translate(String text) {
        if (text == null) return null;
        String k = key(text);
        if (k.isEmpty()) return null;
        String hit = exact.get(k);
        if (hit != null) return hit;
        for (PatternPhrase p : patterns) {
            Matcher m = p.pattern.matcher(k);
            if (!m.matches()) continue;
            StringBuilder out = new StringBuilder();
            String target = p.target;
            int group = 1;
            int from = 0;
            int at;
            while ((at = target.indexOf("{}", from)) >= 0 && group <= m.groupCount()) {
                out.append(target, from, at);
                String value = original(text, m, group);
                String inner = exact.get(key(value));
                out.append(inner != null ? inner : value);
                from = at + 2;
                group++;
            }
            out.append(target.substring(from));
            return out.toString();
        }
        return null;
    }

    /** The placeholder's words as the caller wrote them (matching ran on a lower-cased copy). */
    private static String original(String text, Matcher m, int group) {
        String normalized = SPACES.matcher(text.trim()).replaceAll(" ");
        int start = m.start(group);
        int end = m.end(group);
        if (normalized.length() == m.group().length() && end <= normalized.length()) {
            return normalized.substring(start, end);
        }
        return m.group(group);
    }

    static String key(String s) {
        return SPACES.matcher(s.trim()).replaceAll(" ").toLowerCase(Locale.ROOT);
    }
}
