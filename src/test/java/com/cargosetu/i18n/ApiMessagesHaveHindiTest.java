package com.cargosetu.i18n;

import com.cargosetu.notification.config.StaticNotificationTemplates;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase G5 guard: every English message the server can send to the apps has a Hindi phrase in
 * {@code i18n/phrases_hi.tsv}, and every notification text has a Hindi version.
 * <p>
 * The test reads the Java sources and takes the first string argument of the usual message
 * calls (setResponseMessege, ok("..."), exceptions ...). Text joined with code becomes {}
 * ("Invoice " + no + " not found" is "Invoice {} not found"). Messages users never see are
 * listed in {@code src/test/resources/i18n/english-only-messages.txt}.
 */
class ApiMessagesHaveHindiTest {

    private static final Pattern SINK = Pattern.compile(
            "\\b(setResponseMessege|setResponseMessage|responseMessage|responseMessege|CustomValidationException"
                    + "|ForbiddenAccessException|IllegalArgumentException|IllegalStateException|ResponseStatusException"
                    + "|RuntimeException|NoSuchElementException|EntityNotFoundException|ok|run|data|fail|notFound|invalid"
                    + "|badRequest|forbidden|TripRuleViolation|ApiResponseDto|GenericDataDTO)\\s*\\(");
    private static final Pattern LITERAL = Pattern.compile("(\"(?:[^\"\\\\]|\\\\.)*\")");
    private static final Pattern WORD = Pattern.compile("[A-Za-z]{3}");

    @Test
    void everyServerMessageHasHindi() throws IOException {
        PhraseBook hindi = I18nService.hindiPhrases();
        Set<String> skip = new HashSet<>();
        for (String line : Files.readAllLines(Path.of("src/test/resources/i18n/english-only-messages.txt"))) {
            if (!line.isBlank() && !line.startsWith("#")) skip.add(line.trim());
        }
        Set<String> missing = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String src = Files.readString(p, StandardCharsets.UTF_8);
                for (String message : messages(src)) {
                    if (skip.contains(message)) continue;
                    String sample = message.replace("{}", "X1");
                    if (hindi.translate(sample) == null) missing.add(message + "    <- " + p.getFileName());
                }
            }
        }
        assertTrue(missing.isEmpty(), "Add Hindi to src/main/resources/i18n/phrases_hi.tsv (or, for text no user sees, "
                + "to src/test/resources/i18n/english-only-messages.txt):\n" + String.join("\n", missing));
    }

    @Test
    void everyNotificationTextHasHindi() throws IOException {
        assertTrue(StaticNotificationTemplates.missingHindi().isEmpty(),
                "Add Hindi SMS/push texts for " + StaticNotificationTemplates.missingHindi());
        Set<String> englishOnly = Set.of("inquiry_created_support.html"); // goes to the CargoSetu support team
        List<String> missing = new ArrayList<>();
        Path dir = Path.of("src/main/resources/templates/email/events");
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".html")).toList()) {
                String name = p.getFileName().toString();
                if (!englishOnly.contains(name) && !Files.exists(dir.resolve("hi").resolve(name))) missing.add(name);
            }
        }
        assertTrue(missing.isEmpty(), "Add Hindi emails under templates/email/events/hi/ for " + missing);
    }

    @Test
    void placeholdersMatchInEveryPhrase() throws IOException {
        List<String> bad = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of("src/main/resources/" + I18nService.PHRASES_HI))) {
            if (line.isBlank() || line.startsWith("#") || !line.contains("\t")) continue;
            String[] parts = line.split("\t", 2);
            if (count(parts[0]) != count(parts[1])) bad.add(line);
        }
        assertTrue(bad.isEmpty(), "English and Hindi need the same number of {}:\n" + String.join("\n", bad));
    }

    private static int count(String s) {
        int n = 0;
        for (int i = s.indexOf("{}"); i >= 0; i = s.indexOf("{}", i + 2)) n++;
        return n;
    }

    /** First string-holding argument of each message call, as a skeleton with {} for code. */
    static List<String> messages(String src) {
        List<String> out = new ArrayList<>();
        Matcher m = SINK.matcher(src);
        while (m.find()) {
            String args = argumentList(src, m.end());
            for (String part : splitTopLevel(args)) {
                if (!part.contains("\"")) continue;
                String skeleton = skeleton(part);
                if (skeleton == null) continue;
                out.add(skeleton);
                break;
            }
        }
        return out;
    }

    private static String argumentList(String s, int from) {
        int depth = 1;
        boolean inString = false;
        int j = from;
        while (j < s.length() && depth > 0) {
            char c = s.charAt(j);
            if (inString) {
                if (c == '\\') j++;
                else if (c == '"') inString = false;
            } else if (c == '"') inString = true;
            else if (c == '(' || c == '[' || c == '{') depth++;
            else if (c == ')' || c == ']' || c == '}') depth--;
            j++;
        }
        return s.substring(from, Math.max(from, j - 1));
    }

    private static List<String> splitTopLevel(String args) {
        List<String> parts = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int depth = 0;
        boolean inString = false;
        for (int k = 0; k < args.length(); k++) {
            char c = args.charAt(k);
            if (inString) {
                cur.append(c);
                if (c == '\\' && k + 1 < args.length()) cur.append(args.charAt(++k));
                else if (c == '"') inString = false;
            } else if (c == '"') {
                inString = true;
                cur.append(c);
            } else if (c == '(' || c == '[' || c == '{') {
                depth++;
                cur.append(c);
            } else if (c == ')' || c == ']' || c == '}') {
                depth--;
                cur.append(c);
            } else if (c == ',' && depth == 0) {
                parts.add(cur.toString());
                cur.setLength(0);
            } else cur.append(c);
        }
        parts.add(cur.toString());
        return parts;
    }

    /** "Invoice " + no + " not found" becomes "Invoice {} not found"; null when it is no message. */
    private static String skeleton(String part) {
        StringBuilder out = new StringBuilder();
        Matcher lit = LITERAL.matcher(part);
        int last = 0;
        while (lit.find()) {
            appendCode(out, part.substring(last, lit.start()));
            String body = lit.group(1);
            out.append(body, 1, body.length() - 1);
            last = lit.end();
        }
        appendCode(out, part.substring(last));
        String s = out.toString().replaceAll("(\\{})+", "{}").replace("\\\"", "\"").replace("\\n", " ").trim();
        if (!WORD.matcher(s).find()) return null;
        if (s.matches("[A-Z_]+")) return null;
        if (!s.contains(" ") && s.matches("[a-zA-Z0-9_./{}-]+")) return null;
        return s;
    }

    private static void appendCode(StringBuilder out, String code) {
        if (!code.replace("+", "").isBlank()) out.append("{}");
    }
}
