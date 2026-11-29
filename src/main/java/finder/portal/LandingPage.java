package finder.portal;

import finder.crawl.Program;
import finder.portal.Views.Page;
import finder.universities.Corpus;

import java.util.List;
import java.util.Map;

import static finder.portal.Views.*;
import static finder.portal.Web.escape;

/** The sign-in / create-account page. */
final class LandingPage {
    private LandingPage() {}

    record Model(String csrf, String tab, String loginError, String username, Map<String, String> signup,
                 Map<String, String> signupErrors, String notice, List<Corpus.UniversityStats> stats,
                 int programs, int savedPages, int terms) {}

    static String render(Page page, Model m) {
        StringBuilder out = new StringBuilder();
        out.append("<section class=\"hero\"><div class=\"hero-copy\">")
                .append("<p class=\"eyebrow\">COMP 8547 · Graduate Program Finder</p>")
                .append("<h1>Find the graduate program that fits your next step.</h1>")
                .append("<p class=\"lead\">Search ").append(m.programs()).append(" programs from ")
                .append(m.stats().size()).append(" Canadian universities, compare them by budget, deadline and format, ")
                .append("and apply, all in one place for alumni.</p><ul class=\"hero-stats\">");
        for (Corpus.UniversityStats stat : m.stats()) {
            out.append("<li><strong>").append(stat.programs()).append("</strong><span>")
                    .append(escape(stat.name())).append("</span></li>");
        }
        out.append("</ul><ul class=\"ticks\">")
                .append("<li>Search the official program pages, with suggestions and spelling fixes as you type</li>")
                .append("<li>See deadlines, fees, requirements and contacts pulled from each page</li>")
                .append("<li>Filter results by tuition budget, level and open deadlines, and compare schools side by side</li></ul>")
                .append("<p class=\"muted small\">").append(m.savedPages()).append(" program pages saved for offline use</p></div>");

        boolean signup = "signup".equals(m.tab());
        out.append("<div class=\"card auth\"><div class=\"tabs\" role=\"tablist\">")
                .append("<a role=\"tab\" href=\"/\" aria-selected=\"").append(!signup).append("\">Sign in</a>")
                .append("<a role=\"tab\" href=\"/?tab=signup\" aria-selected=\"").append(signup).append("\">Create alumni account</a></div>");
        if (m.notice() != null && !m.notice().isBlank()) {
            out.append("<p class=\"notice\">").append(escape(m.notice())).append("</p>");
        }
        if (!signup) {
            out.append("<form method=\"post\" action=\"/login\" class=\"stack\" novalidate>").append(csrf(m.csrf()));
            if (m.loginError() != null && !m.loginError().isBlank()) {
                out.append("<p class=\"form-error\" role=\"alert\">").append(escape(m.loginError())).append("</p>");
            }
            out.append(field("username", "Username", "text", m.username(), "", "autocomplete=\"username\" required", null))
                    .append(field("password", "Password", "password", "", "", "autocomplete=\"current-password\" required", null))
                    .append("<button class=\"btn primary block\" type=\"submit\">Sign in</button>")
                    .append("<p class=\"muted small\">Demo: <code>alumni</code> (alumnus) or <code>advisor</code> (advisor). ")
                    .append("Passwords are in the README.</p></form>");
        } else {
            Map<String, String> v = m.signup();
            Map<String, String> e = m.signupErrors();
            out.append("<form method=\"post\" action=\"/signup\" class=\"stack\" novalidate>").append(csrf(m.csrf()));
            if (!e.isEmpty()) {
                out.append("<p class=\"form-error\" role=\"alert\">Please fix the highlighted fields.</p>");
            }
            out.append(field("fullName", "Full name", "text", v.get("fullName"), e.get("fullName"),
                            "autocomplete=\"name\" data-validate=\"fullName\" required", null))
                    .append("<div class=\"row2\">")
                    .append(field("username", "Username", "text", v.get("username"), e.get("username"),
                            "autocomplete=\"username\" data-validate=\"username\" required", "3–32 characters, starts with a letter"))
                    .append(field("graduation", "Graduated (month)", "month", v.get("graduation"), e.get("graduation"),
                            "data-validate=\"graduation\" placeholder=\"2024-04\" required", null))
                    .append("</div>")
                    .append(field("email", "Email", "email", v.get("email"), e.get("email"),
                            "autocomplete=\"email\" data-validate=\"email\" required", null))
                    .append(field("phone", "Phone (optional)", "tel", v.get("phone"), e.get("phone"),
                            "autocomplete=\"tel\" data-validate=\"phoneOptional\" placeholder=\"519-253-3000\"", null))
                    .append("<div class=\"row2\">")
                    .append(field("password", "Password", "password", "", e.get("password"),
                            "autocomplete=\"new-password\" data-validate=\"password\" required", "8+ characters, a letter and a digit"))
                    .append(field("confirm", "Confirm password", "password", "", e.get("confirm"),
                            "autocomplete=\"new-password\" data-match=\"password\" required", null))
                    .append("</div><button class=\"btn primary block\" type=\"submit\">Create account</button></form>");
        }
        out.append("</div></section>");
        return layout(page, out.toString());
    }
}
