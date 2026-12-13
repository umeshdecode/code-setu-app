package com.cargosetu.verify;

import com.cargosetu.i18n.I18nService;
import com.cargosetu.i18n.Lang;
import com.cargosetu.utils.IndianMoney;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.time.format.DateTimeFormatter;
import java.util.Optional;

/** Public page behind the QR on each document. No login; shows no private details. */
@RestController
@RequiredArgsConstructor
public class VerifyController {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");

    private final DocumentVerifyService service;
    private final I18nService i18n;

    @GetMapping(value = "/public/verify/{token}", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> verify(@PathVariable String token) {
        String lang = Lang.current();
        Optional<DocumentVerifyService.Summary> found = service.find(token);
        StringBuilder body = new StringBuilder();
        if (found.isEmpty()) {
            body.append("<div class='card bad'><h1>").append(t("Document not found", lang)).append("</h1><p>")
                    .append(t("This document is not in our records. Please check with the company that sent it.", lang))
                    .append("</p></div>");
            return page(body.toString(), lang, 404);
        }
        DocumentVerifyService.Summary s = found.get();
        boolean cancelled = "CANCELLED".equals(s.status());
        boolean draft = "DRAFT".equals(s.status());
        String cls = cancelled ? "bad" : draft ? "warn" : "ok";
        String headline = cancelled ? "This document was cancelled" : draft ? "This is a draft, not an issued document"
                : "Document verified";
        body.append("<div class='card ").append(cls).append("'><h1>").append(t(headline, lang)).append("</h1>");
        body.append("<table>");
        row(body, t("Issued by", lang), s.companyName());
        row(body, "GSTIN", s.companyGstin());
        row(body, t("Document", lang), t(s.kind(), lang));
        row(body, t("Number", lang), s.number());
        row(body, t("Date", lang), s.date() == null ? null : DATE.format(s.date()));
        row(body, t("Amount", lang), s.amount() == null ? null : "Rs " + new IndianMoney().format(s.amount()));
        row(body, t("Status", lang), s.status() == null ? null : t(pretty(s.status()), lang));
        body.append("</table></div>");
        return page(body.toString(), lang, 200);
    }

    private String t(String english, String lang) {
        return escape(i18n.message(english, lang));
    }

    private static void row(StringBuilder b, String label, String value) {
        if (value == null || value.isBlank()) return;
        b.append("<tr><td>").append(label).append("</td><td><b>").append(escape(value)).append("</b></td></tr>");
    }

    private static String pretty(String status) {
        String s = status.replace('_', ' ').toLowerCase();
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static ResponseEntity<String> page(String content, String lang, int status) {
        String html = "<!DOCTYPE html><html lang='" + (Lang.HI.equals(lang) ? "hi" : "en") + "'><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width, initial-scale=1'><title>CargoSetu verify</title>"
                + "<style>body{font-family:system-ui,-apple-system,'Noto Sans Devanagari',Arial,sans-serif;background:#f3f5f8;margin:0;padding:24px;color:#1a1d24}"
                + ".card{max-width:420px;margin:0 auto;background:#fff;border-radius:12px;padding:20px;border-top:6px solid #15803d;box-shadow:0 2px 8px rgba(0,0,0,.08)}"
                + ".card.bad{border-color:#b91c1c}.card.warn{border-color:#b45309}h1{font-size:20px;margin:0 0 14px}"
                + "table{width:100%;border-collapse:collapse}td{padding:7px 0;border-bottom:1px solid #eef0f3;vertical-align:top}"
                + "td:first-child{color:#666;width:40%}</style></head><body>" + content + "</body></html>";
        return ResponseEntity.status(status).contentType(MediaType.TEXT_HTML).body(html);
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "&#39;").replace("\"", "&quot;");
    }
}
