package finder.portal;

import finder.crawl.Program;

import finder.AppConfig;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;

import static finder.portal.Web.escape;

/**
 * Shared HTML building blocks: the page layout, form fields, facts and safe links. Each page has its
 * own class ({@link LandingPage}, {@link SearchPage}, {@link ProgramPage}, {@link ApplicationsPage},
 * {@link AdminPage}). Every value that came from a user, a crawled page or a
 * file goes through {@link Web#escape}; there are no inline scripts, so the Content-Security-Policy
 * can forbid them.
 */
final class Views {
    static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);
    static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a z", Locale.ENGLISH);

    /**
     * A stored timestamp ("2026-11-29T20:36:03Z", with or without fractions; old files without the
     * zone are UTC) as Toronto time: "29 Nov 2026, 3:36 PM EST". Text that is not a time is returned as is.
     */
    static final int TITLE_MAX = 60;
    private static final String SITE = " · Graduate Program Finder";

    /**
     * The browser tab title, at most {@link #TITLE_MAX} characters: the page name and the site name, or
     * just the page name (cut at a word, with an ellipsis) when both do not fit.
     */
    static String documentTitle(String title) {
        String name = title == null ? "" : title.replaceAll("\\s+", " ").trim();
        if (name.isEmpty()) {
            return SITE.substring(3);
        }
        if (name.length() + SITE.length() <= TITLE_MAX) {
            return name + SITE;
        }
        if (name.length() <= TITLE_MAX) {
            return name;
        }
        int cut = name.lastIndexOf(' ', TITLE_MAX - 1);
        if (cut < TITLE_MAX / 2) {
            cut = TITLE_MAX - 1;
        }
        return name.substring(0, cut).replaceAll("[\\s,;:·–-]+$", "") + "…";
    }

    static String when(String stored) {
        if (stored == null || stored.isBlank()) {
            return "";
        }
        String value = stored.trim();
        Instant instant;
        try {
            instant = Instant.parse(value);
        } catch (DateTimeParseException notAnInstant) {
            try {
                instant = LocalDateTime.parse(value).toInstant(ZoneOffset.UTC);
            } catch (DateTimeParseException notATime) {
                return value;
            }
        }
        return WHEN.format(instant.atZone(AppConfig.ZONE));
    }

    private Views() {}

    record Page(String title, AuthStore.User user, String csrf, String nav, String flash, String flashKind,
                String footer) {}

    // =================================================================== layout

    static String layout(Page page, String body) {
        StringBuilder out = new StringBuilder(body.length() + 4096);
        out.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
                .append("<title>").append(escape(documentTitle(page.title()))).append("</title>")
                .append("<link rel=\"stylesheet\" href=\"/static/app.css\">")
                .append("<script src=\"/static/app.js\" defer></script></head><body>");
        out.append("<header class=\"topbar\"><div class=\"topbar-inner\">")
                .append("<a class=\"brand\" href=\"").append(page.user() == null ? "/" : "/app").append("\">")
                .append("<span class=\"logo\" aria-hidden=\"true\">GP</span><span>Graduate Program Finder")
                .append("<small>").append(page.user() != null && page.user().isAdmin() ? "Advisor desk" : "Alumni portal")
                .append("</small></span></a>");
        if (page.user() != null) {
            out.append("<nav class=\"mainnav\" aria-label=\"Main\">");
            nav(out, page, "search", "/app", "Search");
            if (!page.user().isAdmin()) {
                nav(out, page, "applications", "/applications", "My applications");
            } else {
                nav(out, page, "admin", "/admin", "Advisor desk");
            }
            out.append("</nav><div class=\"who\"><span class=\"avatar\" aria-hidden=\"true\">")
                    .append(escape(initials(page.user().displayName()))).append("</span><span class=\"who-name\">")
                    .append(escape(page.user().displayName())).append("<small>")
                    .append(page.user().isAdmin() ? "Graduate advisor" : "Alumni").append("</small></span>")
                    .append("<form method=\"post\" action=\"/logout\">").append(csrf(page.csrf()))
                    .append("<button class=\"btn ghost small\" type=\"submit\">Sign out</button></form></div>");
        }
        out.append("</div></header><main class=\"wrap\">");
        if (page.flash() != null && !page.flash().isBlank()) {
            out.append("<div class=\"flash ").append(escape(page.flashKind() == null ? "info" : page.flashKind()))
                    .append("\" role=\"status\">").append(escape(page.flash())).append("</div>");
        }
        out.append(body).append("</main><footer class=\"footer\"><div class=\"wrap\">")
                .append(escape(page.footer() == null ? "" : page.footer()))
                .append("</div></footer></body></html>");
        return out.toString();
    }

    static void nav(StringBuilder out, Page page, String key, String href, String label) {
        out.append("<a href=\"").append(href).append("\"").append(key.equals(page.nav()) ? " aria-current=\"page\"" : "")
                .append(">").append(label).append("</a>");
    }

    static String csrf(String token) {
        return "<input type=\"hidden\" name=\"csrf\" value=\"" + escape(token) + "\">";
    }

    static String initials(String name) {
        StringBuilder out = new StringBuilder();
        for (String part : name.trim().split("\\s+")) {
            if (!part.isEmpty() && out.length() < 2) {
                out.appendCodePoint(Character.toUpperCase(part.codePointAt(0)));
            }
        }
        return out.isEmpty() ? "?" : out.toString();
    }

    /** A labelled input with its inline error slot. */
    static String field(String name, String label, String type, String value, String error, String attrs, String hint) {
        boolean bad = error != null && !error.isBlank();
        StringBuilder out = new StringBuilder("<div class=\"field").append(bad ? " invalid" : "").append("\">")
                .append("<label for=\"f-").append(name).append("\">").append(escape(label)).append("</label>")
                .append("<input id=\"f-").append(name).append("\" name=\"").append(name).append("\" type=\"")
                .append(type).append("\" value=\"").append(escape(value)).append("\" ")
                .append(attrs == null ? "" : attrs).append(" aria-describedby=\"e-").append(name).append("\"")
                .append(bad ? " aria-invalid=\"true\"" : "").append(">");
        if (hint != null) {
            out.append("<small class=\"hint\">").append(escape(hint)).append("</small>");
        }
        out.append("<small class=\"field-error\" id=\"e-").append(name).append("\" aria-live=\"polite\">")
                .append(bad ? escape(error) : "").append("</small></div>");
        return out.toString();
    }

    static String timeline(String status) {
        List<String> steps = List.of(ApplicationStore.SUBMITTED, ApplicationStore.UNDER_REVIEW, "decision");
        int at = switch (status) {
            case ApplicationStore.SUBMITTED -> 0;
            case ApplicationStore.UNDER_REVIEW -> 1;
            default -> 2;
        };
        StringBuilder out = new StringBuilder("<ol class=\"timeline\">");
        for (int i = 0; i < steps.size(); i++) {
            String label = i == 2 && at == 2 ? status : steps.get(i);
            out.append("<li class=\"").append(i < at ? "done" : i == at ? "now" : "").append(i == 2 && at == 2 ? " s-" + status : "")
                    .append("\">").append(escape(label)).append("</li>");
        }
        return out.append("</ol>").toString();
    }

    static void fact(StringBuilder out, String label, String value) {
        out.append("<div><dt>").append(escape(label)).append("</dt><dd>").append(escape(value)).append("</dd></div>");
    }

    static String orDash(String value) {
        return value == null || value.isBlank() ? "Not published" : value;
    }

    static String firstNonBlank(String a, String b) {
        return a != null && !a.isBlank() ? a : b;
    }

    /** Only http(s) links are rendered as links; anything else becomes "#". */
    static String safeUrl(String url) {
        return url != null && url.matches("(?i)^https?://[^\\s\"<>]+$") ? url : "#";
    }

    // =================================================================== errors

    static String error(Page page, int status, String title, String message, String reference) {
        StringBuilder out = new StringBuilder("<section class=\"card empty errorpage\"><p class=\"eyebrow\">Error ").append(status)
                .append("</p><h1>").append(escape(title)).append("</h1><p>").append(escape(message)).append("</p>");
        if (reference != null) {
            out.append("<p class=\"muted small\">Reference <code>").append(escape(reference))
                    .append("</code>. The details are in the server log.</p>");
        }
        out.append("<p><a class=\"btn\" href=\"/\">Back to the portal</a></p></section>");
        return layout(page, out.toString());
    }

    static String radio(String name, String value, String label, boolean checked) {
        return "<label><input type=\"radio\" name=\"" + name + "\" value=\"" + value + "\"" + (checked ? " checked" : "")
                + "><span>" + escape(label) + "</span></label>";
    }

    static String select(String name, String label, String current, String[][] options) {
        StringBuilder out = new StringBuilder("<div class=\"field\"><label for=\"f-").append(name).append("\">").append(escape(label))
                .append("</label><select id=\"f-").append(name).append("\" name=\"").append(name).append("\">");
        for (String[] option : options) {
            out.append("<option value=\"").append(escape(option[0])).append("\"")
                    .append(option[0].equals(current == null ? options[0][0] : current) ? " selected" : "").append(">")
                    .append(escape(option[1])).append("</option>");
        }
        return out.append("</select></div>").toString();
    }
}
