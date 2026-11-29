package finder.portal;

import finder.crawl.Program;
import finder.index.SearchFrequency;
import finder.match.ProgramFit;
import finder.portal.Views.Page;
import finder.text.Snippet;
import finder.text.SpellChecker;
import finder.universities.Corpus;
import finder.universities.ProgramProfile;

import java.time.LocalDate;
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
                 boolean international, List<Corpus.UniversityStats> stats, List<String> recent,
                 List<SearchFrequency.Entry> trending, int totalSearches){}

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
}
