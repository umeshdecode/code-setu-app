package com.cargosetu.movedocs;

import com.cargosetu.i18n.I18nService;
import com.cargosetu.i18n.Lang;
import com.cargosetu.ratelimit.RateLimiter;
import com.cargosetu.utils.GenericDataDTO;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.cargosetu.lr.controller.LrControllerSupport.data;
import static com.cargosetu.lr.controller.LrControllerSupport.fail;

/**
 * The customer's survey form (Phase G4c): a public page, no login. The token in the link is the only
 * key; the page shows the company and the customer's first name and cities, nothing else.
 */
@RestController
public class PublicSurveyController {

    private static final Pattern TEXT = Pattern.compile("\\{\\{([^@}][^}]*)}}");
    private static final String PAGE = "templates/public/survey.html";

    private final SurveyLinkService service;
    private final I18nService i18n;
    private final RateLimiter limiter;

    public PublicSurveyController(SurveyLinkService service, I18nService i18n, RateLimiter limiter) {
        this.service = service;
        this.i18n = i18n;
        this.limiter = limiter;
    }

    @GetMapping(value = "/public/survey/{token}", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> page(@PathVariable String token, @RequestParam(required = false) String lang) {
        String l = lang(lang);
        String html;
        try {
            html = new String(new ClassPathResource(PAGE).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Survey page missing");
        }
        Matcher m = TEXT.matcher(html);
        StringBuilder out = new StringBuilder();
        while (m.find()) m.appendReplacement(out, Matcher.quoteReplacement(escape(i18n.message(m.group(1), l))));
        m.appendTail(out);
        String page = out.toString()
                .replace("{{@lang}}", Lang.HI.equals(l) ? "hi" : "en")
                .replace("{{@token}}", escape(token.replaceAll("[^A-Za-z0-9]", "")));
        return ResponseEntity.ok().contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                .header("X-Robots-Tag", "noindex").header("Referrer-Policy", "no-referrer").body(page);
    }

    @GetMapping("/public/survey/{token}/form")
    public GenericDataDTO form(@PathVariable String token, @RequestParam(required = false) String lang, HttpServletRequest request) {
        if (!limiter.tryAcquire("survey-form:" + RateLimiter.clientIp(request), 60, Duration.ofMinutes(1))) {
            return fail(429, i18n.message("Too many requests. Please try again in a minute.", lang(lang)));
        }
        return data("Survey form", () -> service.form(token, lang(lang)));
    }

    @PostMapping("/public/survey/{token}")
    public GenericDataDTO submit(@PathVariable String token, @RequestBody(required = false) SurveyLinkData.Submission body,
                                 HttpServletRequest request) {
        if (!limiter.tryAcquire("survey-submit:" + RateLimiter.clientIp(request), 10, Duration.ofMinutes(10))) {
            return fail(429, "Too many requests. Please try again in a minute.");
        }
        return data("Thank you! Your list was sent.", () -> Map.of("items", service.submit(token, body)));
    }

    private static String lang(String lang) {
        String l = Lang.normalize(lang);
        return l != null ? l : Lang.current();
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }
}
