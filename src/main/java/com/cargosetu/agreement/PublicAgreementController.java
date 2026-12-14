package com.cargosetu.agreement;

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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.cargosetu.lr.controller.LrControllerSupport.data;
import static com.cargosetu.lr.controller.LrControllerSupport.fail;

/**
 * The customer's signing page for a service agreement (Phase G6): public, no login. The token in the
 * link is the only key; it stops working once signed, cancelled or replaced.
 */
@RestController
public class PublicAgreementController {

    private static final Pattern TEXT = Pattern.compile("\\{\\{([^@}][^}]*)}}");
    private static final String PAGE = "templates/public/agreement.html";

    private final ServiceAgreementService service;
    private final I18nService i18n;
    private final RateLimiter limiter;

    public PublicAgreementController(ServiceAgreementService service, I18nService i18n, RateLimiter limiter) {
        this.service = service;
        this.i18n = i18n;
        this.limiter = limiter;
    }

    @GetMapping(value = "/public/agreement/{token}", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> page(@PathVariable String token, @RequestParam(required = false) String lang) {
        String l = lang(lang);
        String html;
        try {
            html = new String(new ClassPathResource(PAGE).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Agreement page missing");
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

    @GetMapping("/public/agreement/{token}/data")
    public GenericDataDTO view(@PathVariable String token, @RequestParam(required = false) String lang, HttpServletRequest request) {
        if (!limiter.tryAcquire("agreement-view:" + RateLimiter.clientIp(request), 60, Duration.ofMinutes(1))) {
            return fail(429, i18n.message("Too many requests. Please try again in a minute.", lang(lang)));
        }
        return data("Agreement", () -> service.publicView(token, lang(lang)));
    }

    @PostMapping("/public/agreement/{token}/sign")
    public GenericDataDTO sign(@PathVariable String token, @RequestBody(required = false) ServiceAgreementData.PublicSign body,
                               HttpServletRequest request) {
        String ip = RateLimiter.clientIp(request);
        if (!limiter.tryAcquire("agreement-sign:" + ip, 10, Duration.ofMinutes(10))) {
            return fail(429, "Too many requests. Please try again in a minute.");
        }
        return data("Thank you! The agreement is signed.", () -> service.publicSign(token, body, ip, request.getHeader("User-Agent")));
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
