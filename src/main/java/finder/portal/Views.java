package finder.portal;

import finder.crawl.Columns;
import finder.crawl.Program;
import finder.index.FrequencyCount;
import finder.index.SearchFrequency;
import finder.match.ProgramFit;
import finder.regex.FieldValidator;
import finder.regex.PatternFinder;
import finder.sources.CrawlStatusStore;
import finder.text.Snippet;
import finder.text.SpellChecker;
import finder.universities.Corpus;
import finder.universities.ProgramProfile;
import finder.universities.SearchDocument;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static finder.portal.Web.encode;
import static finder.portal.Web.escape;

/**
 * Server-rendered HTML for every page. Every value that came from a user, a crawled page or a
 * file goes through {@link Web#escape}; there are no inline scripts, so the Content-Security-Policy
 * can forbid them.
 */
final class Views {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private Views() {}

    record Page(String title, AuthStore.User user, String csrf, String nav, String flash, String flashKind,
                String footer) {}

    // =================================================================== layout

    static String layout(Page page, String body) {
        StringBuilder out = new StringBuilder(body.length() + 4096);
        out.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
                .append("<title>").append(escape(page.title())).append(" · Graduate Program Finder</title>")
                .append("<link rel=\"stylesheet\" href=\"/static/app.css\">")
                .append("<script src=\"/static/app.js\" defer></script></head><body>");
        out.append("<header class=\"topbar\"><div class=\"topbar-inner\">")
                .append("<a class=\"brand\" href=\"").append(page.user() == null ? "/" : "/app").append("\">")
                .append("<span class=\"logo\" aria-hidden=\"true\">GP</span><span>Graduate Program Finder")
                .append("<small>Alumni portal</small></span></a>");
        if (page.user() != null) {
            out.append("<nav class=\"mainnav\" aria-label=\"Main\">");
            nav(out, page, "search", "/app", "Search");
            nav(out, page, "match", "/match", "Program fit");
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

    private static void nav(StringBuilder out, Page page, String key, String href, String label) {
        out.append("<a href=\"").append(href).append("\"").append(key.equals(page.nav()) ? " aria-current=\"page\"" : "")
                .append(">").append(label).append("</a>");
    }

    static String csrf(String token) {
        return "<input type=\"hidden\" name=\"csrf\" value=\"" + escape(token) + "\">";
    }

    private static String initials(String name) {
        StringBuilder out = new StringBuilder();
        for (String part : name.trim().split("\\s+")) {
            if (!part.isEmpty() && out.length() < 2) {
                out.appendCodePoint(Character.toUpperCase(part.codePointAt(0)));
            }
        }
        return out.isEmpty() ? "?" : out.toString();
    }

    // =================================================================== landing

    record Landing(String csrf, String tab, String loginError, String username, Map<String, String> signup,
                   Map<String, String> signupErrors, String notice, List<Corpus.UniversityStats> stats,
                   int programs, int savedPages, int terms) {}

    static String landing(Page page, Landing m) {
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
                .append("<li>Program fit compares schools on your budget and timeline</li></ul>")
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

    // =================================================================== search

    record SearchView(SearchService.Result result, String q, String uni, SearchService.Sort sort,
                      boolean international, List<Corpus.UniversityStats> stats, List<String> recent,
                      List<SearchFrequency.Entry> trending, int totalSearches) {}

    static String search(Page page, SearchView m) {
        StringBuilder out = new StringBuilder();
        boolean hasQuery = m.result() != null;
        out.append("<section class=\"searchhead").append(hasQuery ? " compact" : "").append("\">");
        if (!hasQuery) {
            out.append("<h1>Hi ").append(escape(page.user().firstName())).append(", what do you want to study next?</h1>")
                    .append("<p class=\"lead\">Search every program page we crawled. Start typing for suggestions.</p>");
        }
        out.append("<form class=\"searchbar\" method=\"get\" action=\"/app\" role=\"search\">")
                .append("<div class=\"complete\"><input name=\"q\" id=\"q\" type=\"search\" value=\"").append(escape(m.q()))
                .append("\" placeholder=\"e.g. machine learning, public health, MBA\" autocomplete=\"off\" ")
                .append("data-complete=\"/api/complete\" data-recent=\"").append(escape(jsonArray(m.recent())))
                .append("\" aria-label=\"Search programs\" maxlength=\"200\"")
                .append(hasQuery ? "" : " autofocus").append("></div>");
        if (!m.uni().isEmpty()) {
            out.append("<input type=\"hidden\" name=\"uni\" value=\"").append(escape(m.uni())).append("\">");
        }
        out.append("<select name=\"sort\" aria-label=\"Sort\"><option value=\"relevance\"")
                .append(m.sort() == SearchService.Sort.RELEVANCE ? " selected" : "").append(">Most mentions</option>")
                .append("<option value=\"value\"").append(m.sort() == SearchService.Sort.VALUE ? " selected" : "")
                .append(">Best value</option></select>")
                .append("<button class=\"btn primary\" type=\"submit\">Search</button></form>");

        out.append("<div class=\"chips unis\" aria-label=\"Filter by university\">");
        Map<String, Integer> counts = new java.util.HashMap<>();
        if (hasQuery) {
            m.result().facets().forEach(facet -> counts.put(facet.universityId(), facet.matches()));
        }
        String base = "/app?q=" + encode(m.q()) + (m.sort() == SearchService.Sort.VALUE ? "&sort=value" : "");
        out.append("<a class=\"chip").append(m.uni().isEmpty() ? " on" : "").append("\" href=\"")
                .append(escape(hasQuery ? base : "/app")).append("\">All universities");
        if (hasQuery) {
            int sum = counts.values().stream().mapToInt(Integer::intValue).sum();
            out.append(" <b>").append(sum).append("</b>");
        }
        out.append("</a>");
        for (Corpus.UniversityStats stat : m.stats()) {
            boolean on = stat.id().equals(m.uni());
            String href = hasQuery ? base + "&uni=" + encode(stat.id()) : "/app?uni=" + encode(stat.id());
            out.append("<a class=\"chip").append(on ? " on" : "").append("\" href=\"").append(escape(href)).append("\">")
                    .append(escape(stat.name()));
            if (hasQuery) {
                out.append(" <b>").append(counts.getOrDefault(stat.id(), 0)).append("</b>");
            }
            out.append("</a>");
        }
        out.append("</div>");
        if (hasQuery && !m.recent().isEmpty()) {
            out.append("<div class=\"recentrow\"><span class=\"muted small\">Recent:</span>");
            m.recent().stream().filter(r -> !r.equalsIgnoreCase(m.q().trim())).limit(5).forEach(r ->
                    out.append("<a class=\"chip soft small\" href=\"/app?q=").append(escape(encode(r))).append("\">")
                            .append(escape(r)).append("</a>"));
            out.append("</div>");
        }
        out.append("</section>");

        if (!hasQuery) {
            out.append("<section class=\"grid2\">");
            out.append("<div class=\"card\"><h2>Your recent searches</h2>");
            if (m.recent().isEmpty()) {
                out.append("<p class=\"muted\">Nothing yet. Your last ").append(finder.index.SearchFrequency.RECENT_PER_USER)
                        .append(" searches will appear here.</p>");
            } else {
                out.append("<div class=\"chips\">");
                for (String recent : m.recent()) {
                    out.append("<a class=\"chip soft\" href=\"/app?q=").append(escape(encode(recent))).append("\">")
                            .append(escape(recent)).append("</a>");
                }
                out.append("</div>");
            }
            out.append("</div><div class=\"card\"><h2>Trending with alumni</h2>");
            if (m.trending().isEmpty()) {
                out.append("<p class=\"muted\">Search counts appear here as alumni search.</p>");
            } else {
                out.append("<ol class=\"trend\">");
                int max = m.trending().get(0).count();
                for (SearchFrequency.Entry entry : m.trending()) {
                    out.append("<li><a href=\"/app?q=").append(escape(encode(entry.word()))).append("\">")
                            .append(escape(entry.word())).append("</a><span class=\"bar\"><i style=\"width:")
                            .append(Math.max(6, entry.count() * 100 / Math.max(1, max))).append("%\"></i></span><b>")
                            .append(entry.count()).append("×</b></li>");
                }
                out.append("</ol><p class=\"muted small\">").append(m.totalSearches())
                        .append(" searched words so far, counted per word.</p>");
            }
            out.append("</div></section>");
            out.append("<section class=\"card tips\"><h2>Not sure what to search?</h2><div class=\"chips\">");
            for (String idea : List.of("data science", "public health", "engineering thesis", "online", "education",
                    "finance", "computer science", "nursing")) {
                out.append("<a class=\"chip soft\" href=\"/app?q=").append(escape(encode(idea))).append("\">")
                        .append(escape(idea)).append("</a>");
            }
            out.append("</div><p class=\"muted\">Or let <a href=\"/match\">Program fit</a> compare programs across ")
                    .append("universities for your budget and timeline.</p></section>");
            return layout(page, out.toString());
        }

        SearchService.Result r = m.result();
        if (!r.ok()) {
            out.append("<div class=\"empty\"><h2>").append(escape(r.error())).append("</h2></div>");
            return layout(page, out.toString());
        }
        if (r.autoCorrected() && r.correction() != null) {
            out.append("<div class=\"didyoumean\">Showing results for <strong>")
                    .append(escape(r.correction().query())).append("</strong> · <a href=\"")
                    .append(escape(base + "&exact=1")).append("\">search <s>").append(escape(m.q()))
                    .append("</s> instead</a></div>");
        } else if (r.correction() != null) {
            out.append("<div class=\"didyoumean\">Did you mean <a href=\"/app?q=")
                    .append(escape(encode(r.correction().query()))).append("\"><strong>")
                    .append(escape(r.correction().query())).append("</strong></a>?</div>");
        }
        if (r.total() == 0) {
            out.append("<div class=\"empty\"><h2>No programs mention “").append(escape(m.q())).append("”")
                    .append(m.uni().isEmpty() ? "" : " at this university").append(".</h2>");
            if (!r.alternatives().isEmpty()) {
                out.append("<p>Did you mean one of these?</p><ul class=\"alts\">");
                for (Map.Entry<String, List<SpellChecker.Suggestion>> entry : r.alternatives().entrySet()) {
                    out.append("<li><code>").append(escape(entry.getKey())).append("</code> → ");
                    if (entry.getValue().isEmpty()) {
                        out.append("<span class=\"muted\">no close word</span>");
                    }
                    for (SpellChecker.Suggestion s : entry.getValue()) {
                        out.append("<a class=\"chip soft\" href=\"/app?q=").append(escape(encode(s.word())))
                                .append("\" title=\"").append(s.distance()).append(s.distance() == 1 ? " letter" : " letters")
                                .append(" different · used ").append(s.frequency()).append(s.frequency() == 1 ? " time" : " times")
                                .append("\">").append(escape(s.word())).append("</a>");
                    }
                    out.append("</li>");
                }
                out.append("</ul>");
            } else if (!m.uni().isEmpty()) {
                out.append("<p><a href=\"").append(escape(base)).append("\">Search all universities</a> instead.</p>");
            }
            out.append("</div>");
            return layout(page, out.toString());
        }
        out.append("<p class=\"resultinfo\"><strong>").append(r.total()).append("</strong> program")
                .append(r.total() == 1 ? "" : "s").append(" mention ").append(termList(r.terms()));
        if (!r.missingTerms().isEmpty()) {
            out.append(" <span class=\"muted\">(not found anywhere: ").append(escape(String.join(", ", r.missingTerms())))
                    .append(")</span>");
        }
        out.append(" · ").append(m.sort() == SearchService.Sort.VALUE
                ? "closest matches first, then best value: tuition, minimum time and offer rate"
                : "most relevant first")
                .append(" · ").append(String.format(Locale.US, "%.1f ms", r.micros() / 1000.0)).append("</p>");
        out.append("<ol class=\"results\">");
        int rank = (r.page() - 1) * SearchService.PAGE_SIZE;
        for (SearchService.Hit hit : r.hits()) {
            rank++;
            out.append(resultCard(hit, rank, m.q()));
        }
        out.append("</ol>");
        if (r.pages() > 1) {
            out.append("<nav class=\"pager\" aria-label=\"Pages\">");
            String pageBase = base + (m.uni().isEmpty() ? "" : "&uni=" + encode(m.uni()));
            for (int p = 1; p <= r.pages(); p++) {
                out.append(p == r.page() ? "<span aria-current=\"page\">" + p + "</span>"
                        : "<a href=\"" + escape(pageBase + "&page=" + p) + "\">" + p + "</a>");
            }
            out.append("</nav>");
        }
        return layout(page, out.toString());
    }

    private static String jsonArray(List<String> values) {
        StringBuilder out = new StringBuilder("[");
        for (String value : values) {
            if (out.length() > 1) {
                out.append(',');
            }
            out.append(Web.jsonString(value));
        }
        return out.append(']').toString();
    }

    private static String termList(List<String> terms) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < terms.size(); i++) {
            if (i > 0) {
                out.append(i == terms.size() - 1 ? " or " : ", ");
            }
            out.append("<mark>").append(escape(terms.get(i))).append("</mark>");
        }
        return out.toString();
    }

    private static String resultCard(SearchService.Hit hit, int rank, String q) {
        Program program = hit.program();
        ProgramProfile profile = hit.profile();
        StringBuilder out = new StringBuilder("<li class=\"result card\"><div class=\"result-rank\">").append(rank)
                .append("</div><div class=\"result-body\"><div class=\"result-top\"><span class=\"uni-badge u-")
                .append(escape(program.getUniversityId())).append("\">").append(escape(hit.universityName()))
                .append("</span>");
        if (profile != null) {
            out.append("<span class=\"tag\">").append(escape(profile.level().label())).append("</span>");
            if (profile.format() != ProgramProfile.Format.UNKNOWN) {
                out.append("<span class=\"tag\">").append(escape(profile.format().label())).append("</span>");
            }
            if (profile.delivery() != ProgramProfile.Delivery.UNKNOWN) {
                out.append("<span class=\"tag\">").append(escape(profile.delivery().label())).append("</span>");
            }
        }
        out.append("</div><h3><a href=\"/program?id=").append(escape(encode(program.getId()))).append("&q=")
                .append(escape(encode(q))).append("\">").append(escape(program.getName())).append("</a></h3>");
        if (!program.getFaculty().isBlank()) {
            out.append("<p class=\"unit\">").append(escape(program.getFaculty())).append("</p>");
        }
        out.append("<p class=\"snippet\">");
        for (Snippet.Part part : hit.snippet()) {
            if (part.hit()) {
                out.append("<mark>").append(escape(part.text())).append("</mark>");
            } else {
                out.append(escape(part.text()));
            }
        }
        out.append("</p><div class=\"result-foot\"><span class=\"freq\" title=\"How many times each of your words appears on this program's page\">");
        for (Map.Entry<String, Integer> count : hit.termCounts().entrySet()) {
            out.append("<span class=\"count").append(count.getValue() == 0 ? " zero" : "").append("\">")
                    .append(escape(count.getKey())).append(" <b>×").append(count.getValue()).append("</b></span>");
        }
        out.append("</span>");
        if (hit.phraseHits() > 0) {
            out.append("<span class=\"count\">“").append(escape(hit.phrase())).append("” <b>×").append(hit.phraseHits())
                    .append("</b> as a phrase</span>");
        }
        if (profile != null) {
            Double tuition = profile.tuitionDomestic();
            if (tuition != null) {
                out.append("<span class=\"meta\">").append(ProgramFit.money(tuition)).append("/yr domestic</span>");
            }
            ProgramProfile.Deadline deadline = profile.deadline(false, LocalDate.now());
            if (deadline != null) {
                out.append("<span class=\"meta ").append(deadline.open() ? "open" : "closed").append("\">")
                        .append(deadline.open() ? "Apply by " : "Closed ").append(DAY.format(deadline.date())).append("</span>");
            }
        }
        for (String requirement : hit.requirements().subList(0, Math.min(2, hit.requirements().size()))) {
            out.append("<span class=\"meta\" title=\"Found in the program page text\">").append(escape(requirement)).append("</span>");
        }
        if (hit.value() != null && Double.isFinite(hit.value().score())) {
            out.append("<span class=\"meta\">value score ").append(String.format(Locale.US, "%.2f", hit.value().score()))
                    .append("</span>");
        }
        out.append("<span class=\"prov\" title=\"").append(hit.document().savedPage()
                        ? "Text read from the saved copy of the official page" : "Only the catalog listing was available")
                .append("\">").append(hit.document().savedPage() ? "official page" : "catalog listing")
                .append("</span></div>").append(whyThisRank(hit)).append("</div></li>");
        return out.toString();
    }

    private static String whyThisRank(SearchService.Hit hit) {
        int words = hit.termCounts().size();
        long matched = hit.termCounts().values().stream().filter(n -> n > 0).count();
        StringBuilder out = new StringBuilder("<details class=\"rankwhy\"><summary>Why this rank?</summary><ul>");
        out.append("<li>Mentions ").append(matched == words ? (words == 1 ? "your word" : "all " + words + " of your words")
                : matched + " of your " + words + " words").append("</li>");
        if (hit.nameTerms() > 0) {
            out.append("<li>").append(hit.nameTerms()).append(hit.nameTerms() == 1 ? " word is" : " words are")
                    .append(" in the program name</li>");
        }
        if (hit.phraseHits() > 0) {
            out.append("<li>Uses “").append(escape(hit.phrase())).append("” as a phrase ").append(hit.phraseHits())
                    .append(hit.phraseHits() == 1 ? " time" : " times").append("</li>");
        }
        out.append("<li>").append(hit.score()).append(" mentions in total</li>");
        if (hit.value() != null && Double.isFinite(hit.value().score())) {
            out.append("<li>Value score ").append(String.format(java.util.Locale.ROOT, "%.2f", hit.value().score()))
                    .append(": cost, minimum time and offer rate compared with the other matches</li></ul>")
                    .append("<p class=\"muted small\">Programs that mention every word come first, then those that use ")
                    .append("your words as a phrase; within each group the best value comes first.</p></details>");
            return out.toString();
        }
        return out.append("</ul><p class=\"muted small\">Programs that mention every word come first, then programs with ")
                .append("those words in their name, then exact phrases, then the most mentions.</p></details>").toString();
    }

    // =================================================================== program

    record ProgramView(Program program, SearchDocument document, ProgramProfile profile, String universityName,
                       PatternFinder.Facts facts, List<FrequencyCount.WordCount> topWords,
                       ApplicationStore.Application existing, Map<String, String> form,
                       Map<String, String> errors, Map<String, Integer> termCounts, String backQuery, List<String> startTerms,
                       LocalDate today) {}

    static String program(Page page, ProgramView m) {
        Program p = m.program();
        ProgramProfile profile = m.profile();
        StringBuilder out = new StringBuilder();
        out.append("<nav class=\"crumbs\"><a href=\"").append(m.backQuery().isBlank() ? "/app"
                        : escape("/app?q=" + encode(m.backQuery()))).append("\">← ")
                .append(m.backQuery().isBlank() ? "Search" : "Results for “" + escape(m.backQuery()) + "”")
                .append("</a></nav>");
        out.append("<header class=\"programhead\"><span class=\"uni-badge u-").append(escape(p.getUniversityId())).append("\">")
                .append(escape(m.universityName())).append("</span><h1>").append(escape(p.getName())).append("</h1><p class=\"unit\">")
                .append(escape(p.getFaculty())).append("</p><p><a class=\"btn ghost small\" href=\"").append(escape(safeUrl(p.getUrl())))
                .append("\" target=\"_blank\" rel=\"noopener noreferrer\">Official program page ↗</a></p></header>");
        out.append("<div class=\"programgrid\"><div class=\"col-main\">");

        out.append("<section class=\"card\"><h2>Key facts</h2><dl class=\"facts\">");
        fact(out, "Level", profile.level().label());
        fact(out, "Format", profile.format().label());
        fact(out, "Delivery", profile.delivery() == ProgramProfile.Delivery.UNKNOWN ? "Not published"
                : orDash(p.getDetail(Columns.MODE_OF_DELIVERY)));
        fact(out, "Tuition (domestic)", profile.tuitionDomestic() == null ? "Not published" : ProgramFit.money(profile.tuitionDomestic()) + " per year");
        fact(out, "Tuition (international)", profile.tuitionInternational() == null ? "Not published" : ProgramFit.money(profile.tuitionInternational()) + " per year");
        ProgramProfile.Deadline deadline = profile.deadline(false, m.today());
        fact(out, "Application deadline", deadline == null ? "Not published" : DAY.format(deadline.date())
                + (deadline.open() ? " · " + ChronoUnit.DAYS.between(m.today(), deadline.date()) + " days left" : " · passed")
                + " (" + deadline.source() + ")");
        fact(out, "Minimum time", orDash(p.getDetail(Columns.MIN_TIME)));
        if (profile.offerRate() != null) {
            fact(out, "Offer rate", String.format(Locale.US, "%.0f%% (%s offers / %s applications)", profile.offerRate() * 100,
                    p.getDetail(Columns.OFFERS), p.getDetail(Columns.APPLICATIONS)));
        }
        fact(out, "Components", orDash(firstNonBlank(p.getDetail(Columns.PROGRAM_COMPONENTS), p.getDetail(Columns.PROGRAM_TYPE))));
        fact(out, "Program id", p.getId());
        out.append("</dl></section>");

        PatternFinder.Facts f = m.facts();
        out.append("<section class=\"card\"><h2>From the official page <span class=\"how\" tabindex=\"0\" title=\"")
                .append("Read automatically from the saved page text by matching date, money, email, phone and test-score patterns. ")
                .append("Check the official page before you rely on them.\">how?</span></h2>");
        if (f.isEmpty()) {
            out.append("<p class=\"muted\">The page text does not mention dates, fees or contacts.</p>");
        } else {
            if (!f.deadlines().isEmpty()) {
                out.append("<h3>Deadlines</h3><ul class=\"found\">");
                for (PatternFinder.Dated d : f.deadlines()) {
                    out.append("<li><strong>").append(escape(d.text())).append("</strong><small>")
                            .append(escape(d.snippet())).append("</small></li>");
                }
                out.append("</ul>");
            }
            foundChips(out, "Admission requirements", f.requirements(), null);
            foundChips(out, "Fees mentioned", f.amounts(), null);
            foundChips(out, "Other dates", f.dates(), null);
            foundChips(out, "Email the program", f.emails(), "mailto:");
            foundChips(out, "Call", f.phones(), "tel:");
            if (!f.urls().isEmpty()) {
                out.append("<h3>Links</h3><ul class=\"links\">");
                for (String url : f.urls()) {
                    out.append("<li><a href=\"").append(escape(safeUrl(url))).append("\" rel=\"noopener noreferrer\" target=\"_blank\">")
                            .append(escape(url)).append("</a></li>");
                }
                out.append("</ul>");
            }
        }
        out.append("</section>");

        out.append("<section class=\"card\"><h2>What this page talks about</h2>");
        if (!m.termCounts().isEmpty()) {
            out.append("<p class=\"yourwords\">Your search “").append(escape(m.backQuery())).append("” on this page: ");
            m.termCounts().forEach((term, n) -> out.append("<span class=\"count").append(n == 0 ? " zero" : "").append("\">")
                    .append(escape(term)).append(" <b>×").append(n).append("</b></span> "));
            out.append("</p>");
        }
        if (m.topWords().isEmpty()) {
            out.append("<p class=\"muted\">The page has too little text to summarise.</p>");
        } else {
            out.append("<p class=\"muted small\">Most mentioned topics. Pick one to find similar programs.</p><div class=\"chips\">");
            for (FrequencyCount.WordCount wc : m.topWords()) {
                out.append("<a class=\"chip soft\" href=\"/app?q=").append(escape(encode(wc.word())))
                        .append("\" title=\"Mentioned ").append(wc.count()).append(" times on this page\">")
                        .append(escape(wc.word())).append(" <b>").append(wc.count()).append("</b></a>");
            }
            out.append("</div>");
        }
        out.append("</section>");

        SearchDocument doc = m.document();
        out.append("<section class=\"card provenance\"><h2>Where this comes from</h2><dl class=\"facts\">");
        fact(out, "Text source", doc.source().label());
        fact(out, "Page", doc.url());
        if (!doc.snapshot().isBlank()) {
            fact(out, "Saved snapshot", "data/pages/" + doc.snapshot());
        }
        if (!doc.fetchedAt().isBlank()) {
            fact(out, "Fetched", doc.fetchedAt());
        }
        out.append("</dl></section></div>");

        out.append("<aside class=\"col-side\">");
        out.append(applyPanel(page, m));
        out.append("</aside></div>");
        return layout(page, out.toString());
    }

    private static String applyPanel(Page page, ProgramView m) {
        StringBuilder out = new StringBuilder("<section class=\"card apply\" id=\"apply\">");
        if (page.user().isAdmin()) {
            return out.append("<h2>Applications</h2><p class=\"muted\">Advisors review applications on the ")
                    .append("<a href=\"/admin\">advisor desk</a>.</p></section>").toString();
        }
        ApplicationStore.Application existing = m.existing();
        if (existing != null) {
            out.append("<h2>Your application</h2>");
            if (m.errors().containsKey(ApplicationStore.FORM_ERROR)) {
                out.append("<p class=\"form-error\" role=\"alert\">").append(escape(m.errors().get(ApplicationStore.FORM_ERROR)))
                        .append("</p>");
            }
            out.append("<p><span class=\"pill s-").append(escape(existing.status().replace(' ', '-')))
                    .append("\">").append(escape(existing.status())).append("</span> <code>").append(escape(existing.id()))
                    .append("</code></p>").append(timeline(existing.status()))
                    .append("<p class=\"muted small\">Submitted ").append(escape(existing.createdAt().replace('T', ' ')))
                    .append(". You can only have one application per program.</p>")
                    .append("<a class=\"btn block\" href=\"/applications\">View my applications</a></section>");
            return out.toString();
        }
        Map<String, String> v = m.form();
        Map<String, String> e = m.errors();
        out.append("<h2>Apply to this program</h2><p class=\"muted small\">We check each field as you fill it in, ")
                .append("so you can fix mistakes before you submit.</p>");
        if (e.containsKey(ApplicationStore.FORM_ERROR)) {
            out.append("<p class=\"form-error\" role=\"alert\">").append(escape(e.get(ApplicationStore.FORM_ERROR))).append("</p>");
        } else if (!e.isEmpty()) {
            out.append("<p class=\"form-error\" role=\"alert\">Please fix the highlighted fields.</p>");
        }
        out.append("<form method=\"post\" action=\"/apply\" class=\"stack\" novalidate>").append(csrf(page.csrf()))
                .append("<input type=\"hidden\" name=\"id\" value=\"").append(escape(m.program().getId())).append("\">")
                .append(m.backQuery().isBlank() ? "" : "<input type=\"hidden\" name=\"q\" value=\"" + escape(m.backQuery()) + "\">")
                .append(field("fullName", "Full name", "text", v.get("fullName"), e.get("fullName"), "data-validate=\"fullName\" required", null))
                .append(field("email", "Email", "email", v.get("email"), e.get("email"), "data-validate=\"email\" required", null))
                .append(field("phone", "Phone", "tel", v.get("phone"), e.get("phone"), "data-validate=\"phone\" placeholder=\"(519) 253-3000\" required", null))
                .append("<div class=\"row2\">")
                .append(field("gpa", "GPA (out of 4.33)", "text", v.get("gpa"), e.get("gpa"), "data-validate=\"gpa\" inputmode=\"decimal\" placeholder=\"3.70\" required", null));
        boolean bad = e.containsKey("startTerm");
        out.append("<div class=\"field").append(bad ? " invalid" : "").append("\"><label for=\"f-startTerm\">Start term</label>")
                .append("<select id=\"f-startTerm\" name=\"startTerm\" data-validate=\"startTerm\" aria-describedby=\"e-startTerm\">")
                .append("<option value=\"\">Choose…</option>");
        for (String term : m.startTerms()) {
            out.append("<option").append(term.equals(v.get("startTerm")) ? " selected" : "").append(">").append(escape(term)).append("</option>");
        }
        out.append("</select><small class=\"field-error\" id=\"e-startTerm\" aria-live=\"polite\">")
                .append(bad ? escape(e.get("startTerm")) : "").append("</small></div></div>")
                .append(field("website", "LinkedIn or portfolio (optional)", "url", v.get("website"), e.get("website"),
                        "data-validate=\"website\" placeholder=\"https://\"", null));
        boolean badStatement = e.containsKey("statement");
        out.append("<div class=\"field").append(badStatement ? " invalid" : "").append("\"><label for=\"f-statement\">Why this program?</label>")
                .append("<textarea id=\"f-statement\" name=\"statement\" rows=\"6\" maxlength=\"2000\" data-validate=\"statement\" data-counter=\"50\" aria-describedby=\"e-statement\">")
                .append(escape(v.get("statement"))).append("</textarea><small class=\"hint counter\"></small>")
                .append("<small class=\"field-error\" id=\"e-statement\" aria-live=\"polite\">")
                .append(badStatement ? escape(e.get("statement")) : "").append("</small></div>")
                .append("<button class=\"btn primary block\" type=\"submit\">Submit application</button></form></section>");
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

    private static void foundChips(StringBuilder out, String title, List<String> values, String scheme) {
        if (values.isEmpty()) {
            return;
        }
        out.append("<h3>").append(title).append("</h3><div class=\"chips\">");
        for (String value : values) {
            if (scheme != null) {
                String target = scheme.equals("tel:") ? value.replaceAll("[^0-9+]", "") : value;
                out.append("<a class=\"chip soft\" href=\"").append(escape(scheme + target)).append("\">").append(escape(value)).append("</a>");
            } else {
                out.append("<span class=\"chip soft\">").append(escape(value)).append("</span>");
            }
        }
        out.append("</div>");
    }

    private static void fact(StringBuilder out, String label, String value) {
        out.append("<div><dt>").append(escape(label)).append("</dt><dd>").append(escape(value)).append("</dd></div>");
    }

    private static String orDash(String value) {
        return value == null || value.isBlank() ? "Not published" : value;
    }

    private static String firstNonBlank(String a, String b) {
        return a != null && !a.isBlank() ? a : b;
    }

    /** Only http(s) links are rendered as links; anything else becomes "#". */
    static String safeUrl(String url) {
        return url != null && url.matches("(?i)^https?://[^\\s\"<>]+$") ? url : "#";
    }

    // =================================================================== program fit

    record MatchView(Map<String, String> form, Map<String, String> errors, ProgramFit.Result result,
                     List<Corpus.UniversityStats> universities, LocalDate today) {}

    static String match(Page page, MatchView m) {
        Map<String, String> v = m.form();
        StringBuilder out = new StringBuilder("<section class=\"pagehead\"><h1>Program fit</h1><p class=\"lead\">Tell us what ")
                .append("matters and we compare every university's programs side by side. Missing data never hides a ")
                .append("program; it is marked instead.</p></section><div class=\"matchgrid\">");
        out.append("<form class=\"card stack fitform\" method=\"get\" action=\"/match\" novalidate>")
                .append("<input type=\"hidden\" name=\"run\" value=\"1\">")
                .append(field("interests", "Interests", "text", v.get("interests"), m.errors().get("interests"),
                        "placeholder=\"e.g. data science, health policy\" data-complete=\"/api/complete\" autocomplete=\"off\" maxlength=\"120\"", null))
                .append(field("maxTuition", "Yearly tuition budget", "text", v.get("maxTuition"), m.errors().get("maxTuition"),
                        "placeholder=\"$15,000\" inputmode=\"decimal\" data-validate=\"maxTuition\"", "Leave empty for no limit"))
                .append("<fieldset class=\"seg\"><legend>I would pay</legend>")
                .append(radio("residency", "domestic", "Domestic fees", !"international".equals(v.get("residency"))))
                .append(radio("residency", "international", "International fees", "international".equals(v.get("residency"))))
                .append("</fieldset><div class=\"row2\">")
                .append(select("level", "Level", v.get("level"), new String[][] {{"any", "Any level"}, {"master", "Master's"},
                        {"doctoral", "Doctoral"}, {"certificate", "Certificate / diploma"}}))
                .append(select("format", "Format", v.get("format"), new String[][] {{"any", "Course or thesis"},
                        {"course", "Course-based"}, {"thesis", "Thesis / research"}}))
                .append("</div><div class=\"row2\">")
                .append(select("delivery", "Delivery", v.get("delivery"), new String[][] {{"any", "Any"}, {"in_person", "In person"},
                        {"online", "Online"}, {"hybrid", "Hybrid"}}));
        String[][] unis = new String[m.universities().size() + 1][];
        unis[0] = new String[] {"", "All universities"};
        for (int i = 0; i < m.universities().size(); i++) {
            unis[i + 1] = new String[] {m.universities().get(i).id(), m.universities().get(i).name()};
        }
        out.append(select("uni", "University", v.get("uni"), unis)).append("</div>")
                .append("<label class=\"check\"><input type=\"checkbox\" name=\"openOnly\"")
                .append(v.isEmpty() || "on".equals(v.get("openOnly")) ? " checked" : "")
                .append("> Only programs whose deadline has not passed</label>")
                .append("<button class=\"btn primary block\" type=\"submit\">Find my fit</button>")
                .append("<details class=\"formula\"><summary>How the fit score works</summary><pre>")
                .append("fit = 0.45·interest + 0.30·cost\n    + 0.15·deadline + 0.10·admission\n\n")
                .append("interest  = mentions + phrase + name\ncost      = cheaper is better (min–max)\n")
                .append("deadline  = 1 open · 0.5 unknown · 0 passed\nadmission = offer rate (min–max)\n\n")
                .append("Unknown values score 0.5 and are\nflagged on the card.</pre></details></form>");

        out.append("<div class=\"matchresults\">");
        ProgramFit.Result r = m.result();
        if (r == null) {
            out.append("<div class=\"card empty\"><h2>Your shortlist appears here</h2><p class=\"muted\">Try interests like ")
                    .append("“computer science” with a $20,000 budget, or leave everything empty to compare all programs.</p></div>");
        } else {
            if (r.correction() != null) {
                out.append("<div class=\"didyoumean\">Interpreted your interests as <strong>").append(escape(r.correction().query()))
                        .append("</strong> (we fixed the spelling).</div>");
            }
            out.append("<section class=\"card\"><h2>Across universities</h2><div class=\"tablewrap\"><table class=\"compare\">")
                    .append("<thead><tr><th>University</th><th>Matches</th><th>Best fit</th><th>Lowest tuition</th><th>Earliest open deadline</th></tr></thead><tbody>");
            for (ProgramFit.UniversitySummary s : r.comparison()) {
                out.append("<tr><td><span class=\"uni-badge u-").append(escape(s.universityId())).append("\">")
                        .append(escape(s.name())).append("</span></td><td>").append(s.matches()).append("</td><td>");
                if (s.best() != null) {
                    out.append("<a href=\"/program?id=").append(escape(encode(s.best().program().getId()))).append("\">")
                            .append(escape(s.best().program().getName())).append("</a>");
                } else {
                    out.append("<span class=\"muted\">none</span>");
                }
                out.append("</td><td>").append(s.lowestTuition() == null ? "<span class=\"muted\">not published</span>" : ProgramFit.money(s.lowestTuition()))
                        .append("</td><td>").append(s.earliestOpenDeadline() == null ? "<span class=\"muted\">—</span>" : DAY.format(s.earliestOpenDeadline()))
                        .append("</td></tr>");
            }
            out.append("</tbody></table></div><p class=\"muted small\">").append(r.matched()).append(" of ").append(r.considered())
                    .append(" programs fit");
            if (!r.excluded().isEmpty()) {
                out.append(" · left out: ");
                StringBuilder parts = new StringBuilder();
                r.excluded().forEach((reason, count) -> parts.append(parts.isEmpty() ? "" : ", ").append(count).append(' ').append(reason));
                out.append(escape(parts.toString()));
            }
            out.append(".</p></section>");
            if (r.picks().isEmpty()) {
                out.append("<div class=\"card empty\"><h2>No program fits all of that.</h2><p>Try a higher budget, ")
                        .append("“Course or thesis”, or fewer interest words.</p></div>");
            }
            out.append("<ol class=\"picks\">");
            for (ProgramFit.Pick pick : r.picks()) {
                int pct = (int) Math.round(pick.score() * 100);
                out.append("<li class=\"card pick\"><div class=\"fit\"><div class=\"ring\" data-pct=\"").append(pct)
                        .append("\" style=\"--p:").append(pct).append("\"><span>").append(pct).append("</span></div><small>fit</small></div>")
                        .append("<div><div class=\"result-top\"><span class=\"uni-badge u-").append(escape(pick.program().getUniversityId()))
                        .append("\">").append(escape(pick.document() == null ? "" : shortName(m, pick.program().getUniversityId())))
                        .append("</span><span class=\"tag\">").append(escape(pick.profile().level().label())).append("</span>");
                if (pick.profile().format() != ProgramProfile.Format.UNKNOWN) {
                    out.append("<span class=\"tag\">").append(escape(pick.profile().format().label())).append("</span>");
                }
                out.append("</div><h3><a href=\"/program?id=").append(escape(encode(pick.program().getId()))).append("\">")
                        .append(escape(pick.program().getName())).append("</a></h3><ul class=\"why\">");
                for (String reason : pick.reasons()) {
                    out.append("<li class=\"yes\">").append(escape(reason)).append("</li>");
                }
                for (String flag : pick.flags()) {
                    out.append("<li class=\"flag\">").append(escape(flag)).append("</li>");
                }
                out.append("</ul></div></li>");
            }
            out.append("</ol>");
        }
        out.append("</div></div>");
        return layout(page, out.toString());
    }

    private static String shortName(MatchView m, String id) {
        for (Corpus.UniversityStats stats : m.universities()) {
            if (stats.id().equals(id)) {
                return stats.name();
            }
        }
        return id;
    }

    private static String radio(String name, String value, String label, boolean checked) {
        return "<label><input type=\"radio\" name=\"" + name + "\" value=\"" + value + "\"" + (checked ? " checked" : "")
                + "><span>" + escape(label) + "</span></label>";
    }

    private static String select(String name, String label, String current, String[][] options) {
        StringBuilder out = new StringBuilder("<div class=\"field\"><label for=\"f-").append(name).append("\">").append(escape(label))
                .append("</label><select id=\"f-").append(name).append("\" name=\"").append(name).append("\">");
        for (String[] option : options) {
            out.append("<option value=\"").append(escape(option[0])).append("\"")
                    .append(option[0].equals(current == null ? options[0][0] : current) ? " selected" : "").append(">")
                    .append(escape(option[1])).append("</option>");
        }
        return out.append("</select></div>").toString();
    }

    // =================================================================== applications

    static String applications(Page page, List<ApplicationStore.Application> applications, Corpus corpus) {
        StringBuilder out = new StringBuilder("<section class=\"pagehead\"><h1>My applications</h1><p class=\"lead\">")
                .append("Track every program you applied to. One application per program.</p></section>");
        if (applications.isEmpty()) {
            out.append("<div class=\"card empty\"><h2>You have not applied yet.</h2><p><a href=\"/app\">Search programs</a> or ")
                    .append("let <a href=\"/match\">Program fit</a> build a shortlist, then apply from the program page.</p></div>");
            return layout(page, out.toString());
        }
        out.append("<ol class=\"apps\">");
        for (ApplicationStore.Application a : applications) {
            Program program = corpus.programById(a.programId());
            String name = program != null ? program.getName() : (a.programName().isBlank() ? a.programId() : a.programName());
            out.append("<li class=\"card app\"><div class=\"app-main\"><div class=\"result-top\"><code>").append(escape(a.id()))
                    .append("</code><span class=\"pill s-").append(escape(a.status().replace(' ', '-'))).append("\">")
                    .append(escape(a.status())).append("</span></div><h3>");
            if (program != null) {
                out.append("<a href=\"/program?id=").append(escape(encode(a.programId()))).append("\">").append(escape(name)).append("</a>");
            } else {
                out.append(escape(name));
            }
            out.append("</h3><p class=\"unit\">").append(escape(program == null ? a.universityId() : corpus.universityName(program.getUniversityId())))
                    .append(" · ").append(escape(a.startTerm())).append(" · GPA ").append(escape(a.gpa())).append("</p>")
                    .append(timeline(a.status()));
            if (!a.note().isBlank()) {
                out.append("<p class=\"note\"><strong>Advisor note:</strong> ").append(escape(a.note())).append("</p>");
            }
            out.append("<p class=\"muted small\">Submitted ").append(escape(a.createdAt().replace('T', ' ')))
                    .append(" · updated ").append(escape(a.updatedAt().replace('T', ' '))).append("</p></div>");
            if (a.withdrawable()) {
                out.append("<form method=\"post\" action=\"/applications/withdraw\" data-confirm=\"Withdraw this application?\">")
                        .append(csrf(page.csrf())).append("<input type=\"hidden\" name=\"id\" value=\"").append(escape(a.id()))
                        .append("\"><button class=\"btn ghost small danger\" type=\"submit\">Withdraw</button></form>");
            }
            out.append("</li>");
        }
        out.append("</ol>");
        return layout(page, out.toString());
    }

    // =================================================================== advisor

    record AdminView(List<ApplicationStore.Application> applications, Map<String, Integer> statusCounts,
                     Corpus corpus, Map<String, CrawlStatusStore.Entry> crawlStatus, CrawlService.Status crawl,
                     FieldValidator.Report quality) {}

    static String admin(Page page, AdminView m) {
        StringBuilder out = new StringBuilder("<section class=\"pagehead\"><h1>Advisor desk</h1><p class=\"lead\">Review ")
                .append("alumni applications and keep program information up to date.</p><nav class=\"chips\">")
                .append("<a class=\"chip soft\" href=\"#review\">Applications</a><a class=\"chip soft\" href=\"#data\">Program data</a>")
                .append("</nav></section>");

        out.append("<section class=\"card\" id=\"review\"><h2>Applications</h2><div class=\"stats\">");
        m.statusCounts().forEach((status, count) -> out.append("<span class=\"pill s-").append(escape(status.replace(' ', '-')))
                .append("\">").append(escape(status)).append(" <b>").append(count).append("</b></span>"));
        out.append("</div>");
        if (m.applications().isEmpty()) {
            out.append("<p class=\"muted\">No applications yet.</p>");
        } else {
            out.append("<div class=\"tablewrap\"><table><thead><tr><th>Application</th><th>Applicant</th><th>Program</th>")
                    .append("<th>Statement</th><th>Status</th><th>Decision</th></tr></thead><tbody>");
            for (ApplicationStore.Application a : m.applications()) {
                Program program = m.corpus().programById(a.programId());
                out.append("<tr><td><code>").append(escape(a.id())).append("</code><br><small class=\"muted\">")
                        .append(escape(a.createdAt().replace('T', ' '))).append("</small></td><td><strong>")
                        .append(escape(a.fullName().isBlank() ? a.username() : a.fullName())).append("</strong><br><small>")
                        .append(escape(a.email())).append("<br>").append(escape(a.formattedPhone())).append("<br>GPA ")
                        .append(escape(a.gpa())).append(" · ").append(escape(a.startTerm())).append("</small></td><td>");
                if (program != null) {
                    out.append("<a href=\"/program?id=").append(escape(encode(a.programId()))).append("\">")
                            .append(escape(program.getName())).append("</a><br><small class=\"muted\">")
                            .append(escape(m.corpus().universityName(program.getUniversityId()))).append("</small>");
                } else {
                    out.append(escape(a.programId()));
                }
                out.append("</td><td><details><summary>").append(escape(preview(a.statement()))).append("</summary><p>")
                        .append(escape(a.statement())).append("</p>");
                if (!a.website().isBlank()) {
                    out.append("<a href=\"").append(escape(safeUrl(a.website()))).append("\" rel=\"noopener noreferrer\" target=\"_blank\">")
                            .append(escape(a.website())).append("</a>");
                }
                out.append("</details></td><td><span class=\"pill s-").append(escape(a.status().replace(' ', '-'))).append("\">")
                        .append(escape(a.status())).append("</span></td><td>");
                if (ApplicationStore.SUBMITTED.equals(a.status()) || ApplicationStore.UNDER_REVIEW.equals(a.status())) {
                    out.append("<form method=\"post\" action=\"/admin/decide\" class=\"decide\">").append(csrf(page.csrf()))
                            .append("<input type=\"hidden\" name=\"id\" value=\"").append(escape(a.id())).append("\">")
                            .append("<input name=\"note\" maxlength=\"300\" placeholder=\"Note to applicant (optional)\" aria-label=\"Note\">")
                            .append("<div class=\"btnrow\">");
                    if (ApplicationStore.SUBMITTED.equals(a.status())) {
                        out.append("<button class=\"btn small\" name=\"status\" value=\"under review\">Review</button>");
                    }
                    out.append("<button class=\"btn small ok\" name=\"status\" value=\"accepted\">Accept</button>")
                            .append("<button class=\"btn small danger\" name=\"status\" value=\"rejected\">Reject</button></div></form>");
                } else {
                    out.append("<small class=\"muted\">").append(escape(a.note().isBlank() ? "Final" : a.note())).append("</small>");
                }
                out.append("</td></tr>");
            }
            out.append("</tbody></table></div>");
        }
        out.append("</section>");

        out.append("<section class=\"card\" id=\"data\"><h2>Program data</h2><p class=\"muted small\">Program pages are ")
                .append("downloaded from each university's site and saved, so search works offline. Refresh a university ")
                .append("when its programs or deadlines change.</p><div class=\"tablewrap\"><table><thead><tr>")
                .append("<th>University</th><th>Source</th><th>Programs</th><th>Saved pages</th><th>Last refresh</th><th>Result</th></tr></thead><tbody>");
        for (Corpus.UniversityStats stat : m.corpus().stats()) {
            CrawlStatusStore.Entry entry = m.crawlStatus().get(stat.id());
            var source = m.corpus().university(stat.id());
            out.append("<tr><td><span class=\"uni-badge u-").append(escape(stat.id())).append("\">").append(escape(stat.name()))
                    .append("</span></td><td><small>").append(escape(source == null ? "" : source.crawlerDescription()))
                    .append("</small></td><td>")
                    .append(stat.programs()).append("</td><td>").append(stat.savedPages()).append("</td><td><small>")
                    .append(entry == null ? "never" : escape(entry.finishedAt().replace('T', ' ').replaceAll("\\.\\d+Z$", "Z")))
                    .append("</small></td><td><small>").append(entry == null ? "" : escape(entry.summary())).append("</small></td></tr>");
        }
        out.append("</tbody></table></div>");
        out.append("<form method=\"post\" action=\"/admin/crawl\" class=\"inline crawlform\">").append(csrf(page.csrf()))
                .append("<label for=\"f-crawl\">Refresh pages for</label><div class=\"inline-row\"><select id=\"f-crawl\" name=\"uni\">");
        for (Corpus.UniversityStats stat : m.corpus().stats()) {
            out.append("<option value=\"").append(escape(stat.id())).append("\"").append("windsor".equals(stat.id()) ? " selected" : "")
                    .append(">").append(escape(stat.name())).append(" (").append(stat.programs()).append(" pages)</option>");
        }
        out.append("<option value=\"all\">All universities</option></select><label class=\"check\"><input type=\"checkbox\" name=\"discover\"> ")
                .append("also look for new programs</label><button class=\"btn primary\" type=\"submit\"")
                .append(m.crawl().running() ? " disabled" : "").append(">Start crawl</button></div></form>");
        out.append("<div class=\"crawlstatus\" data-crawl-status=\"/api/crawl/status\" data-running=\"").append(m.crawl().running())
                .append("\"><p class=\"crawl-state\"><strong>").append(m.crawl().running() ? "Running: " + escape(m.crawl().current())
                        : "Idle").append("</strong> ").append(escape(m.crawl().lastResult())).append("</p><pre class=\"crawl-log\">");
        for (String line : m.crawl().log()) {
            out.append(escape(line)).append('\n');
        }
        out.append("</pre>");
        if (m.crawl().running()) {
            out.append("<form method=\"post\" action=\"/admin/crawl/cancel\">").append(csrf(page.csrf()))
                    .append("<button class=\"btn small ghost\" type=\"submit\">Cancel crawl</button></form>");
        }
        out.append("</div>");
        if (!m.corpus().warnings().isEmpty()) {
            out.append("<details><summary>").append(m.corpus().warnings().size()).append(" loading note(s)</summary><ul class=\"small\">");
            m.corpus().warnings().stream().limit(50).forEach(w -> out.append("<li>").append(escape(w)).append("</li>"));
            out.append("</ul></details>");
        }
        FieldValidator.Report q = m.quality();
        out.append("<div class=\"datacheck\" id=\"check\"><p class=\"small\"><strong>")
                .append(q.failures().isEmpty() ? "All saved values look well formed." : q.failures().size()
                        + (q.failures().size() == 1 ? " value needs" : " values need") + " a second look.")
                .append("</strong> <span class=\"muted\">").append(q.cellsChecked())
                .append(" program ids, fees and dates checked after loading.</span></p>");
        if (!q.failures().isEmpty()) {
            out.append("<div class=\"tablewrap\"><table><thead><tr><th>University</th><th>Program</th><th>Field</th><th>Saved value</th></tr></thead><tbody>");
            q.failures().stream().limit(40).forEach(f -> out.append("<tr><td>").append(escape(f.universityId())).append("</td><td>")
                    .append(escape(f.programName())).append("</td><td>").append(escape(f.column())).append("</td><td><code>")
                    .append(escape(f.value())).append("</code></td></tr>"));
            out.append("</tbody></table></div>");
        }
        out.append("</div></section>");
        return layout(page, out.toString());
    }

    private static String preview(String statement) {
        String flat = statement == null ? "" : statement.replaceAll("\\s+", " ").trim();
        return flat.length() > 70 ? flat.substring(0, 70) + "…" : flat;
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
}
