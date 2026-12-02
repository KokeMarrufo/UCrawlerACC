package finder.portal;

import finder.AppConfig;
import finder.crawl.Program;
import finder.index.SearchFrequency;
import finder.match.ProgramFit;
import finder.regex.FieldValidator;
import finder.portal.Views.Page;
import finder.text.Snippet;
import finder.text.SpellChecker;
import finder.universities.Corpus;
import finder.universities.ProgramProfile;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static finder.portal.Views.*;
import static finder.portal.Web.encode;
import static finder.portal.Web.escape;

/** The alumni home: the one search bar, its suggestions, filters and ranked results. */
final class SearchPage {
    private SearchPage() {}

    record Model(SearchService.Result result, String q, String uni, SearchService.Sort sort,
                 Map<String, String> filters, Map<String, String> filterErrors, List<Corpus.UniversityStats> stats,
                 List<String> recent, List<SearchFrequency.Entry> trending, int totalSearches) {}

    /** The "Fits my budget" parameters, in URL order. */
    static final List<String> FILTERS = List.of("maxTuition", "residency", "level", "format", "delivery", "openOnly");

    /** The filter parameters that differ from their defaults; everything else is dropped. */
    static Map<String, String> filterValues(Map<String, String> query) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String name : FILTERS) {
            String value = query.getOrDefault(name, "").trim();
            boolean byDefault = value.isEmpty() || "any".equals(value) || ("residency".equals(name) && "domestic".equals(value));
            if (!byDefault && value.length() <= 40) {
                out.put(name, value);
            }
        }
        return out;
    }

    /** "&maxTuition=20000&openOnly=on" for links that must keep the filters. */
    static String filterQuery(Map<String, String> filters) {
        StringBuilder out = new StringBuilder();
        filters.forEach((name, value) -> out.append('&').append(name).append('=').append(encode(value)));
        return out.toString();
    }

    private static String sortParam(SearchService.Sort sort) {
        return switch (sort) {
            case VALUE -> "&sort=value";
            case FIT -> "&sort=fit";
            default -> "";
        };
    }

    static String render(Page page, Model m) {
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
        m.filters().forEach((name, value) -> out.append("<input type=\"hidden\" name=\"").append(escape(name))
                .append("\" value=\"").append(escape(value)).append("\">"));
        out.append("<select name=\"sort\" aria-label=\"Sort\"><option value=\"relevance\"")
                .append(m.sort() == SearchService.Sort.RELEVANCE ? " selected" : "").append(">Most mentions</option>")
                .append("<option value=\"value\"").append(m.sort() == SearchService.Sort.VALUE ? " selected" : "")
                .append(">Best value</option><option value=\"fit\"").append(m.sort() == SearchService.Sort.FIT ? " selected" : "")
                .append(">Fits my budget</option></select>")
                .append("<button class=\"btn primary\" type=\"submit\">Search</button></form>");
        out.append(fitPanel(m));

        out.append("<div class=\"chips unis\" aria-label=\"Filter by university\">");
        Map<String, Integer> counts = new java.util.HashMap<>();
        if (hasQuery) {
            m.result().facets().forEach(facet -> counts.put(facet.universityId(), facet.matches()));
        }
        String base = "/app?q=" + encode(m.q()) + sortParam(m.sort()) + filterQuery(m.filters());
        out.append("<a class=\"chip").append(m.uni().isEmpty() ? " on" : "").append("\" href=\"")
                .append(escape(hasQuery ? base : "/app")).append("\">All universities");
        if (hasQuery) {
            int sum = counts.values().stream().mapToInt(Integer::intValue).sum();
            out.append(" <b>").append(sum).append("</b>");
        }
        out.append("</a>");
        for (Corpus.UniversityStats stat : m.stats()) {
            boolean on = stat.id().equals(m.uni());
            String href = hasQuery ? base + "&uni=" + encode(stat.id()) : "/app?uni=" + encode(stat.id()) + sortParam(m.sort());
            out.append("<a class=\"chip").append(on ? " on" : "").append("\" href=\"").append(escape(href)).append("\">")
                    .append(escape(stat.name()));
            if (hasQuery) {
                out.append(" <b>").append(counts.getOrDefault(stat.id(), 0)).append("</b>");
            }
            out.append("</a>");
        }
        out.append("</div>");
        List<String> others = m.recent().stream().filter(r -> !r.equalsIgnoreCase(m.q().trim())).limit(5).toList();
        if (hasQuery && !others.isEmpty()) {
            out.append("<div class=\"recentrow\"><span class=\"muted small\">Recent:</span>");
            others.forEach(r ->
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
            out.append("</div><p class=\"muted\">Know your budget? Open <strong>Fits my budget</strong> above, or ")
                    .append("<a href=\"/app?sort=fit&amp;openOnly=on\">see every program still taking applications</a>, best fit first.</p></section>");
            return layout(page, out.toString());
        }

        SearchService.Result r = m.result();
        if (!r.ok()) {
            out.append("<div class=\"empty\"><h2>").append(escape(r.error())).append("</h2>");
            if (r.error().startsWith("Unknown university filter")) {
                out.append("<p><a href=\"").append(escape(m.q().isEmpty() ? "/app" : "/app?q=" + encode(m.q())))
                        .append("\">Search all universities</a></p>");
            }
            out.append("</div>");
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
        if (!m.filterErrors().isEmpty()) {
            out.append("<p class=\"fielderror-summary small\" role=\"alert\"><strong>Filters not applied:</strong> ");
            m.filterErrors().values().forEach(error -> out.append(escape(error)).append(' '));
            out.append("</p>");
        }
        if (r.fit() != null) {
            out.append(fitSummary(m, r));
        }
        if (r.total() == 0 && r.browsing()) {
            out.append("<div class=\"empty\"><h2>No program fits all of that.</h2><p>Try a higher budget, ")
                    .append("“Course or thesis”, or any level.</p></div>");
            return layout(page, out.toString());
        }
        if (r.total() == 0) {
            out.append("<div class=\"empty\"><h2>No programs mention “").append(escape(m.q())).append("”")
                    .append(m.uni().isEmpty() ? "" : " at this university").append(r.fit() != null ? " and fit your filters" : "")
                    .append(".</h2>");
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
                .append(r.total() == 1 ? "" : "s");
        if (r.browsing()) {
            out.append(r.total() == 1 ? " fits" : " fit").append(" your filters");
        } else {
            out.append(r.total() == 1 ? " mentions " : " mention ").append(termList(r.terms()));
        }
        if (!r.missingTerms().isEmpty()) {
            out.append(" <span class=\"muted\">(not found anywhere: ").append(escape(String.join(", ", r.missingTerms())))
                    .append(")</span>");
        }
        out.append(" · ").append(r.browsing() || m.sort() == SearchService.Sort.FIT
                ? (r.browsing() ? "best fit first" : "closest matches first, then best fit for your budget and deadline")
                : m.sort() == SearchService.Sort.VALUE
                ? "closest matches first, then best value: tuition, minimum time and offer rate"
                : "most relevant first")
                .append(" · ").append(String.format(Locale.US, "%.1f ms", r.micros() / 1000.0)).append("</p>");
        out.append(rankingDashboard(r));
        out.append("<ol class=\"results\">");
        int rank = (r.page() - 1) * SearchService.PAGE_SIZE;
        for (SearchService.Hit hit : r.hits()) {
            rank++;
            out.append(resultCard(hit, rank, m.q()));
        }
        out.append("</ol>");
        // Side-by-side comparison: each card's "Compare" box belongs to this form (no nested forms). It
        // comes after the list so it stays pinned to the bottom of the window while scrolling;
        // app.js keeps picks across pages and searches and shows them in the tray.
        out.append("<form id=\"compareform\" class=\"comparetray\" method=\"get\" action=\"/compare\" data-max=\"")
                .append(finder.match.ProgramComparison.MAX_PROGRAMS).append("\"><input type=\"hidden\" name=\"q\" value=\"")
                .append(escape(m.q())).append("\"><span class=\"traytext\">Tick <b>Compare</b> on 2 to ")
                .append(finder.match.ProgramComparison.MAX_PROGRAMS)
                .append(" programs to see them side by side.</span><span class=\"traypicks\"></span>")
                .append("<button type=\"submit\" class=\"btn primary\">Compare selected</button></form>");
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

    /** Displays keyword frequencies for the first three results on this page. */
    private static String rankingDashboard(SearchService.Result r) {
        if (r.hits().isEmpty() || r.terms().isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        out.append("<section class=\"card ranking-dashboard\">")
                .append("<h2>Search Ranking Overview</h2>")
                .append("<p class=\"muted small\">Compare keyword mentions, exact phrase matches ")
                .append("and search result relevance.</p>")
                .append("<div class=\"ranking-stats\">")
                .append("<div class=\"ranking-stat\"><span>Matched programs</span><strong>")
                .append(r.total()).append("</strong></div>")
                .append("<div class=\"ranking-stat\"><span>Search time</span><strong>")
                .append(String.format(Locale.US, "%.1f ms", r.micros() / 1000.0))
                .append("</strong></div>")
                .append("<div class=\"ranking-stat\"><span>Current page</span><strong>")
                .append(r.page()).append(" / ").append(r.pages()).append("</strong></div></div>");

        int displayCount = Math.min(3, r.hits().size());
        List<SearchService.Hit> displayed = r.hits().subList(0, displayCount);
        int maxFrequency = 1;
        for (SearchService.Hit hit : displayed) {
            for (int frequency : hit.termCounts().values()) {
                maxFrequency = Math.max(maxFrequency, frequency);
            }
            maxFrequency = Math.max(maxFrequency, hit.phraseHits());
        }
        out.append("<h3>Keyword Frequency Comparison</h3>")
                .append("<p class=\"muted small\">First ").append(displayCount)
                .append(" ranked programs on this page. All bars use the same frequency scale.</p>");
        int rank = (r.page() - 1) * SearchService.PAGE_SIZE;
        for (SearchService.Hit hit : displayed) {
            out.append("<div class=\"ranking-chart-item\"><strong>")
                    .append(++rank).append(". ").append(escape(hit.program().getName()))
                    .append("</strong>");
            for (Map.Entry<String, Integer> count : hit.termCounts().entrySet()) {
                out.append(rankingFrequencyBar(count.getKey(), count.getValue(), maxFrequency, false));
            }
            if (r.terms().size() > 1 || hit.phraseHits() > 0) {
                out.append(rankingFrequencyBar("Exact phrase", hit.phraseHits(), maxFrequency, true));
            }
            out.append("</div>");
        }
        out.append("<div class=\"ranking-actions\">")
                .append("<button type=\"button\" class=\"btn small\" data-ranking-action=\"expand\">")
                .append("Expand all ranking details</button>")
                .append("<button type=\"button\" class=\"btn small ghost\" data-ranking-action=\"collapse\">")
                .append("Collapse all</button></div>");
        return out.append("</section>").toString();
    }

    /** Creates one frequency bar using a shared maximum value. */
    private static String rankingFrequencyBar(String label, int frequency,
                                              int maxFrequency, boolean phrase) {
        double percentage = frequency * 100.0 / maxFrequency;
        return new StringBuilder()
                .append("<div class=\"ranking-bar-row\"><span class=\"ranking-bar-label\">")
                .append(escape(label)).append("</span>")
                .append("<div class=\"ranking-bar-track\" aria-hidden=\"true\">")
                .append("<div class=\"ranking-bar-fill").append(phrase ? " phrase" : "")
                .append("\" style=\"width:").append(String.format(Locale.US, "%.2f", percentage))
                .append("%\"></div></div><strong>").append(frequency)
                .append("</strong></div>").toString();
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

    private static String universityShort(String id) {
        var source = finder.sources.SourceRegistry.byId(id);
        return source == null ? id : source.shortName();
    }

    private static String resultCard(SearchService.Hit hit, int rank, String q) {
        Program program = hit.program();
        ProgramProfile profile = hit.profile();
        StringBuilder out = new StringBuilder("<li class=\"result card\"><div class=\"result-rank\">").append(rank)
                .append("</div><div class=\"result-body\"><div class=\"result-top\"><span class=\"uni-badge u-")
                .append(escape(program.getUniversityId())).append("\">").append(escape(hit.universityName()))
                .append("</span>");
        out.append("<label class=\"pick\"><input type=\"checkbox\" name=\"id\" form=\"compareform\" value=\"")
                .append(escape(program.getId())).append("\" data-name=\"").append(escape(universityShort(program.getUniversityId()) + " · " + program.getName()))
                .append("\"> Compare</label>");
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
            ProgramProfile.Deadline deadline = profile.deadline(false, AppConfig.today());
            if (deadline != null) {
                out.append("<span class=\"meta ").append(deadline.open() ? "open" : "closed").append("\">")
                        .append(deadline.open() ? "Apply by " : "Closed ").append(DAY.format(deadline.date())).append("</span>");
            }
        }
        for (String requirement : hit.requirements().subList(0, Math.min(2, hit.requirements().size()))) {
            out.append("<span class=\"meta\" title=\"Found in the program page text\">").append(escape(requirement)).append("</span>");
        }
        if (hit.fit() != null) {
            out.append("<span class=\"meta fitpill\" title=\"How well it fits your budget, deadline and interests\">")
                    .append(Math.round(hit.fit().score() * 100)).append("% fit</span>");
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
        if (words == 0 && hit.fit() != null) {
            return out.append(fitBreakdown(hit.fit(), false)).append("</ul><p class=\"muted small\">With no search words, ")
                    .append("programs are ordered by fit alone.</p></details>").toString();
        }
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
        out.append("<li>").append(hit.score()).append(hit.score() == 1 ? " mention" : " mentions").append(" in total</li>");
        if (hit.fit() != null) {
            out.append(fitBreakdown(hit.fit(), true)).append("</ul><p class=\"muted small\">Programs that mention more of ")
                    .append("your words come first; within each group the best fit for your filters comes first.</p></details>");
            return out.toString();
        }
        if (hit.value() != null && Double.isFinite(hit.value().score())) {
            out.append("<li>Value score ").append(String.format(java.util.Locale.ROOT, "%.2f", hit.value().score()))
                    .append(": cost, minimum time and offer rate compared with the other matches</li></ul>")
                    .append("<p class=\"muted small\">Programs that mention more of your words come first, then those that use ")
                    .append("your words as a phrase; within each group the best value comes first.</p></details>");
            return out.toString();
        }
        return out.append("</ul><p class=\"muted small\">Order: programs that mention more of your words come first; ")
                .append("then those that use your words as a phrase; then those with more of your words in the program ")
                .append("name; then more phrase uses; then the most mentions.</p></details>").toString();
    }

    /** The fit score as its four weighted parts, then the reasons and the missing-data flags. */
    private static String fitBreakdown(ProgramFit.Pick pick, boolean withInterest) {
        double weights = (withInterest ? ProgramFit.W_INTEREST : 0) + ProgramFit.W_COST + ProgramFit.W_DEADLINE
                + ProgramFit.W_ADMISSION;
        StringBuilder out = new StringBuilder("<li><strong>").append(Math.round(pick.score() * 100))
                .append("% fit</strong> = (");
        if (withInterest) {
            out.append(part(ProgramFit.W_INTEREST, "interest", pick.interest())).append(" + ");
        }
        out.append(part(ProgramFit.W_COST, "cost", pick.cost())).append(" + ")
                .append(part(ProgramFit.W_DEADLINE, "deadline", pick.deadlineScore())).append(" + ")
                .append(part(ProgramFit.W_ADMISSION, "admission", pick.admission())).append(")");
        if (Math.abs(weights - 1.0) > 1e-9) {
            out.append(String.format(Locale.US, " ÷ %.2f", weights));
        }
        out.append("</li>");
        for (String reason : pick.reasons()) {
            out.append("<li class=\"yes\">").append(escape(reason)).append("</li>");
        }
        for (String flag : pick.flags()) {
            out.append("<li class=\"flag\">").append(escape(flag)).append("</li>");
        }
        return out.toString();
    }

    private static String part(double weight, String name, double value) {
        return String.format(Locale.US, "%.2f×%s %.2f", weight, name, value);
    }

    /** "Fits my budget": the filter fields, inside the search page, open when any filter is set. */
    private static String fitPanel(Model m) {
        Map<String, String> v = m.filters();
        Map<String, String> e = m.filterErrors();
        boolean open = !v.isEmpty() || !e.isEmpty() || m.sort() == SearchService.Sort.FIT;
        StringBuilder out = new StringBuilder("<details class=\"fitpanel card\"").append(open ? " open" : "")
                .append("><summary><span>Fits my budget</span><small class=\"muted\">").append(escape(describe(v)))
                .append("</small></summary><form method=\"get\" action=\"/app\" class=\"fitform\" novalidate>")
                .append("<input type=\"hidden\" name=\"q\" value=\"").append(escape(m.q())).append("\">")
                .append("<input type=\"hidden\" name=\"sort\" value=\"fit\">");
        if (!m.uni().isEmpty()) {
            out.append("<input type=\"hidden\" name=\"uni\" value=\"").append(escape(m.uni())).append("\">");
        }
        out.append("<div class=\"fitgrid\">")
                .append(field("maxTuition", "Yearly tuition budget", "text", v.get("maxTuition"), e.get("maxTuition"),
                        "placeholder=\"$20,000\" inputmode=\"decimal\" data-validate=\"maxTuition\"", null))
                .append("<fieldset class=\"seg\"><legend>I would pay</legend>")
                .append(radio("residency", "domestic", "Domestic fees", !"international".equals(v.get("residency"))))
                .append(radio("residency", "international", "International fees", "international".equals(v.get("residency"))))
                .append("</fieldset>")
                .append(select("level", "Level", v.get("level"), new String[][] {{"any", "Any level"}, {"master", "Master's"},
                        {"doctoral", "Doctoral"}, {"certificate", "Certificate / diploma"}}))
                .append(select("format", "Format", v.get("format"), new String[][] {{"any", "Course or thesis"},
                        {"course", "Course-based"}, {"thesis", "Thesis / research"}}))
                .append(select("delivery", "Delivery", v.get("delivery"), new String[][] {{"any", "Any"},
                        {"in_person", "In person"}, {"online", "Online"}, {"hybrid", "Hybrid"}}))
                .append("</div><div class=\"fitactions\"><label class=\"check\"><input type=\"checkbox\" name=\"openOnly\"")
                .append("on".equals(v.get("openOnly")) ? " checked" : "").append("> Deadline not passed yet</label>")
                .append("<button class=\"btn primary\" type=\"submit\">Show programs that fit</button>");
        if (!v.isEmpty()) {
            out.append("<a class=\"btn ghost\" href=\"").append(escape("/app?q=" + encode(m.q())
                    + (m.uni().isEmpty() ? "" : "&uni=" + encode(m.uni())))).append("\">Clear filters</a>");
        }
        return out.append("</div><p class=\"muted small\">Fit = 45% interest (your search words) + 30% cost + 15% ")
                .append("deadline + 10% offer rate. Programs that do not publish a value are kept and flagged, ")
                .append("never hidden.</p></form></details>").toString();
    }

    /** "≤ $20,000 domestic · Master's · deadline not passed", or a hint when nothing is set. */
    static String describe(Map<String, String> v) {
        List<String> parts = new ArrayList<>();
        if (v.containsKey("maxTuition")) {
            Double budget = FieldValidator.parseMoneyInput(v.get("maxTuition"));
            // Never echo what was typed as if it were an amount ("≤ abc"): a bad budget is named as ignored.
            parts.add(budget == null || budget <= 0 ? "budget ignored (not an amount)"
                    : "≤ " + ProgramFit.money(budget)
                    + ("international".equals(v.get("residency")) ? " international" : " domestic"));
        }
        if (v.containsKey("level")) {
            parts.add(switch (v.get("level")) {
                case "master" -> "Master's";
                case "doctoral" -> "Doctoral";
                case "certificate" -> "Certificate / diploma";
                default -> v.get("level");
            });
        }
        if (v.containsKey("format")) {
            parts.add("course".equals(v.get("format")) ? "Course-based" : "Thesis / research");
        }
        if (v.containsKey("delivery")) {
            parts.add(switch (v.get("delivery")) {
                case "in_person" -> "In person";
                case "online" -> "Online";
                default -> "Hybrid";
            });
        }
        if ("on".equals(v.get("openOnly"))) {
            parts.add("deadline not passed");
        }
        return parts.isEmpty() ? "Tuition, level, format, delivery and deadline" : String.join(" · ", parts);
    }

    /** What the filters left out, and the comparison across universities. */
    private static String fitSummary(Model m, SearchService.Result r) {
        StringBuilder out = new StringBuilder("<section class=\"fitsummary\">");
        if (!m.filters().isEmpty() || !r.fit().excluded().isEmpty()) {
            out.append("<p class=\"small\"><strong>Fits: ").append(escape(describe(m.filters()))).append("</strong>");
            int left = r.fit().excluded().values().stream().mapToInt(Integer::intValue).sum();
            if (left > 0) {
                StringBuilder parts = new StringBuilder();
                r.fit().excluded().forEach((reason, count) -> parts.append(parts.isEmpty() ? "" : ", ").append(count)
                        .append(' ').append(reason));
                out.append(" <span class=\"muted\">· left out ").append(escape(parts.toString())).append("</span>");
            }
            out.append("</p>");
        }
        List<ProgramFit.UniversitySummary> rows = r.fit().comparison();
        if (!rows.isEmpty()) {
            out.append("<details class=\"comparewrap\"").append(r.browsing() ? " open" : "")
                    .append("><summary>Compare universities</summary><div class=\"tablewrap\"><table class=\"compare\">")
                    .append("<thead><tr><th>University</th><th>Programs that fit</th><th>Best fit</th><th>Lowest tuition</th>")
                    .append("<th>Earliest open deadline</th></tr></thead><tbody>");
            for (ProgramFit.UniversitySummary row : rows) {
                out.append("<tr><td><span class=\"uni-badge u-").append(escape(row.universityId())).append("\">")
                        .append(escape(row.name())).append("</span></td><td>").append(row.matches()).append("</td><td>");
                if (row.best() != null) {
                    if (row.partial()) {
                        out.append("<span class=\"muted small\">No program here mentions all your words.</span> Closest: ");
                    }
                    out.append("<a href=\"").append(escape("/program?id=" + encode(row.best().program().getId())
                            + "&q=" + encode(m.q()))).append("\">").append(escape(row.best().program().getName())).append("</a>");
                    if (row.partial()) {
                        out.append(" <span class=\"pill muted\">partial</span>");
                    }
                } else {
                    out.append("<span class=\"muted\">none</span>");
                }
                out.append("</td><td>").append(row.lowestTuition() == null ? "<span class=\"muted\">not published</span>"
                                : ProgramFit.money(row.lowestTuition()))
                        .append("</td><td>").append(row.earliestOpenDeadline() == null ? "<span class=\"muted\">—</span>"
                                : DAY.format(row.earliestOpenDeadline())).append("</td></tr>");
            }
            out.append("</tbody></table></div></details>");
        }
        return out.append("</section>").toString();
    }
}
