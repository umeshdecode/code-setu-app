package com.cargosetu.utils.utillity;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.Margin;
import com.microsoft.playwright.options.WaitUntilState;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class PdfGenerator {

    /**
     * Footer of paginated documents. {@code PAGE} and {@code PAGES} become the page number and
     * page count; Playwright prints the footer in the page's bottom margin.
     */
    public static final String FOOTER_EN = "Page PAGE of PAGES";
    public static final String FOOTER_NUMBERS = "PAGE / PAGES";

    /** One long page as tall as the content (older uploaded templates without page rules). */
    public byte[] generatePdf(String html) {
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(
                    new BrowserType.LaunchOptions().setArgs(List.of("--no-sandbox"))
            );
            Page page = browser.newPage();
            page.setContent(html, new Page.SetContentOptions().setWaitUntil(WaitUntilState.NETWORKIDLE));
            int height = ((Number) page.evaluate(
                    "() => Math.ceil(document.documentElement.scrollHeight)"
            )).intValue();
            byte[] pdf = page.pdf(new Page.PdfOptions()
                    .setFormat("A4")
                    .setPrintBackground(true)
                    .setWidth("210mm")
                    .setHeight(height + "px")
                    .setMargin(new Margin().setTop("0mm").setBottom("0mm").setLeft("0mm").setRight("0mm")));

            browser.close();
            return pdf;
        }
    }

    /**
     * A4 pages as the template's {@code @page} rule sets them, with "Page x of y" in the bottom
     * margin. Templates without an {@code @page} rule keep the single tall page.
     */
    public byte[] generateDocumentPdf(String html, String footer) {
        if (html == null || !html.contains("@page")) {
            return generatePdf(html);
        }
        try (Playwright playwright = Playwright.create()) {
            Browser browser = playwright.chromium().launch(
                    new BrowserType.LaunchOptions().setArgs(List.of("--no-sandbox"))
            );
            Page page = browser.newPage();
            page.setContent(html, new Page.SetContentOptions().setWaitUntil(WaitUntilState.NETWORKIDLE));
            Page.PdfOptions options = new Page.PdfOptions()
                    .setFormat("A4")
                    .setPrintBackground(true)
                    .setPreferCSSPageSize(true);
            if (footer != null && !footer.isBlank()) {
                String text = footer.replace("PAGES", "<span class=\"totalPages\"></span>")
                        .replace("PAGE", "<span class=\"pageNumber\"></span>");
                options.setDisplayHeaderFooter(true)
                        .setHeaderTemplate("<span></span>")
                        .setFooterTemplate("<div style=\"width:100%;font-size:7px;color:#888;font-family:Arial,sans-serif;"
                                + "text-align:right;padding:0 9mm 2mm 0;\">" + text + "</div>");
            }
            byte[] pdf = page.pdf(options);
            browser.close();
            return pdf;
        }
    }
}
