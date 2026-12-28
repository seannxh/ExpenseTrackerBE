package com.springboot.api.expensetracker.mail;

import org.springframework.web.util.HtmlUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Ledgerly's email layout: a walnut header with the logo, a warm white card, and a plain-text copy for mail apps that
 * don't show HTML.
 *
 * <p>Email clients are not browsers. Gmail strips style sheets and Outlook ignores most modern CSS, so the layout uses
 * tables and inline styles, and the logo is drawn with text instead of an image that might be blocked.
 * Every piece of text is escaped, because expense titles come from users and banks.
 *
 * <pre>
 * BrandedEmail.builder()
 *     .preheader("Netflix renews on Fri, Jan 2")
 *     .heading("A subscription renews soon")
 *     .paragraph("Hi Sean, ...")
 *     .row("Netflix", "$15.49", "Fri, Jan 2")
 *     .closing("Still using it?")
 *     .button("Open Ledgerly", "https://...")
 *     .footer("You get these because ...")
 *     .build();
 * </pre>
 */
public final class BrandedEmail {

    // The app's wood theme (see the frontend's index.css).
    private static final String WALNUT = "#5a341e";
    private static final String WOOD = "#9c4a1a";
    private static final String PAGE = "#f4ece1";
    private static final String CARD = "#fcf9f5";
    private static final String LINE = "#e6dacb";
    private static final String TEXT = "#2b1d13";
    private static final String MUTED = "#6b5747";
    private static final String HEADER_MUTED = "#ecd3bd";
    private static final String FONT = "-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif";

    public record Rendered(String text, String html) {
    }

    private record Row(String name, String amount, String detail) {
    }

    private String preheader = "";
    private String heading = "";
    private final List<String> paragraphs = new ArrayList<>();
    private final List<String> closing = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private String total;
    private String buttonLabel;
    private String buttonUrl;
    private String footer = "";

    private BrandedEmail() {
    }

    public static BrandedEmail builder() {
        return new BrandedEmail();
    }

    /** The grey line inboxes show after the subject. */
    public BrandedEmail preheader(String text) {
        this.preheader = text;
        return this;
    }

    public BrandedEmail heading(String text) {
        this.heading = text;
        return this;
    }

    /** Text above the table. */
    public BrandedEmail paragraph(String text) {
        paragraphs.add(text);
        return this;
    }

    /** Text below the table, above the button. */
    public BrandedEmail closing(String text) {
        closing.add(text);
        return this;
    }

    /** One line of a summary table: what, how much, and a short detail such as a date. */
    public BrandedEmail row(String name, String amount, String detail) {
        rows.add(new Row(name, amount, detail));
        return this;
    }

    public BrandedEmail total(String amount) {
        this.total = amount;
        return this;
    }

    public BrandedEmail button(String label, String url) {
        this.buttonLabel = label;
        this.buttonUrl = url;
        return this;
    }

    public BrandedEmail footer(String text) {
        this.footer = text;
        return this;
    }

    public Rendered build() {
        return new Rendered(text(), html());
    }

    private String text() {
        StringBuilder t = new StringBuilder("LEDGERLY\n\n").append(heading).append("\n\n");
        paragraphs.forEach(p -> t.append(p).append("\n\n"));
        rows.forEach(r -> t.append("- ").append(r.name()).append(": ").append(r.amount())
                .append(r.detail() == null || r.detail().isBlank() ? "" : ", " + r.detail()).append('\n'));
        if (total != null) {
            t.append("Total: ").append(total).append('\n');
        }
        if (!rows.isEmpty()) {
            t.append('\n');
        }
        closing.forEach(p -> t.append(p).append("\n\n"));
        if (buttonUrl != null) {
            t.append(buttonLabel).append(": ").append(buttonUrl).append("\n\n");
        }
        if (!footer.isBlank()) {
            t.append("--\n").append(footer).append('\n');
        }
        return t.toString();
    }

    private String html() {
        StringBuilder h = new StringBuilder();
        h.append("<!DOCTYPE html><html lang=\"en\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
                .append("<meta name=\"color-scheme\" content=\"light\"><title>").append(e(heading)).append("</title></head>")
                .append("<body style=\"margin:0;padding:0;background:").append(PAGE).append(";\">")
                // Hidden preview text, padded so the inbox doesn't fill the preview with body text.
                .append("<div style=\"display:none;max-height:0;overflow:hidden;opacity:0;\">").append(e(preheader))
                .append("&#8199;&#65279;&#847;".repeat(30)).append("</div>")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:")
                .append(PAGE).append(";\"><tr><td align=\"center\" style=\"padding:32px 16px;\">")
                .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" ")
                .append("style=\"max-width:560px;border-collapse:separate;\">");

        // Header: logo mark and wordmark on walnut.
        h.append("<tr><td style=\"background:").append(WALNUT).append(";border-radius:12px 12px 0 0;padding:22px 28px;\">")
                .append("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\"><tr>")
                .append("<td width=\"36\" height=\"36\" align=\"center\" valign=\"middle\" style=\"width:36px;height:36px;")
                .append("background:").append(WOOD).append(";border-radius:8px;color:#ffffff;font:800 20px/36px ")
                .append(FONT).append(";\">L</td>")
                .append("<td style=\"padding-left:12px;color:#ffffff;font:800 22px/1 ").append(FONT)
                .append(";letter-spacing:-0.3px;\">Ledgerly</td></tr></table>")
                .append("<div style=\"padding-top:6px;color:").append(HEADER_MUTED).append(";font:500 13px/1.4 ").append(FONT)
                .append(";\">Your money, clearly</div></td></tr>");

        // Body card.
        h.append("<tr><td style=\"background:").append(CARD).append(";border:1px solid ").append(LINE)
                .append(";border-top:0;border-radius:0 0 12px 12px;padding:32px 28px;\">")
                .append("<h1 style=\"margin:0 0 16px;color:").append(TEXT).append(";font:800 24px/1.25 ").append(FONT)
                .append(";letter-spacing:-0.3px;\">").append(e(heading)).append("</h1>");
        for (String p : paragraphs) {
            h.append("<p style=\"margin:0 0 16px;color:").append(TEXT).append(";font:400 16px/1.6 ").append(FONT)
                    .append(";\">").append(e(p)).append("</p>");
        }
        if (!rows.isEmpty()) {
            h.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin:8px 0 24px;")
                    .append("border:1px solid ").append(LINE).append(";border-radius:10px;border-collapse:separate;\">");
            for (int i = 0; i < rows.size(); i++) {
                Row r = rows.get(i);
                String divider = i == 0 ? "" : "border-top:1px solid " + LINE + ";";
                h.append("<tr><td style=\"").append(divider).append("padding:14px 16px;\">")
                        .append("<div style=\"color:").append(TEXT).append(";font:600 15px/1.4 ").append(FONT).append(";\">")
                        .append(e(r.name())).append("</div>");
                if (r.detail() != null && !r.detail().isBlank()) {
                    h.append("<div style=\"color:").append(MUTED).append(";font:400 13px/1.4 ").append(FONT).append(";\">")
                            .append(e(r.detail())).append("</div>");
                }
                h.append("</td><td align=\"right\" valign=\"top\" style=\"").append(divider)
                        .append("padding:14px 16px;white-space:nowrap;color:").append(TEXT).append(";font:700 15px/1.4 ")
                        .append(FONT).append(";\">").append(e(r.amount())).append("</td></tr>");
            }
            if (total != null) {
                h.append("<tr><td style=\"border-top:1px solid ").append(LINE).append(";background:").append(PAGE)
                        .append(";padding:14px 16px;border-radius:0 0 0 10px;color:").append(MUTED).append(";font:600 14px/1.4 ")
                        .append(FONT).append(";\">Total</td><td align=\"right\" style=\"border-top:1px solid ").append(LINE)
                        .append(";background:").append(PAGE).append(";padding:14px 16px;border-radius:0 0 10px 0;color:")
                        .append(WOOD).append(";font:800 16px/1.4 ").append(FONT).append(";\">").append(e(total))
                        .append("</td></tr>");
            }
            h.append("</table>");
        }
        for (String p : closing) {
            h.append("<p style=\"margin:0 0 20px;color:").append(TEXT).append(";font:400 16px/1.6 ").append(FONT)
                    .append(";\">").append(e(p)).append("</p>");
        }
        if (buttonUrl != null) {
            h.append("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin:4px 0 8px;\"><tr>")
                    .append("<td style=\"background:").append(WOOD).append(";border-radius:8px;\">")
                    .append("<a href=\"").append(e(buttonUrl)).append("\" style=\"display:inline-block;padding:13px 22px;")
                    .append("color:#ffffff;text-decoration:none;font:700 15px/1 ").append(FONT).append(";\">")
                    .append(e(buttonLabel)).append("</a></td></tr></table>");
        }
        h.append("</td></tr>");

        // Footer.
        h.append("<tr><td style=\"padding:20px 28px 0;color:").append(MUTED).append(";font:400 12px/1.6 ").append(FONT)
                .append(";text-align:center;\">").append(e(footer)).append("<br>Ledgerly</td></tr>")
                .append("</table></td></tr></table></body></html>");
        return h.toString();
    }

    private static String e(String s) {
        return s == null ? "" : HtmlUtils.htmlEscape(s);
    }
}
