package finder.portal;

import finder.match.ProgramComparison;
import finder.portal.Views.Page;

import java.util.ArrayList;
import java.util.List;

import static finder.portal.Views.layout;
import static finder.portal.Web.encode;
import static finder.portal.Web.escape;

/** Side-by-side comparison of the programs an alumnus picked: one column per program. */
final class ComparePage {
    private ComparePage() {}

    record Model(ProgramComparison.Result result, List<String> ids, boolean international, String backQuery) {}

    static String render(Page page, Model m) {
        ProgramComparison.Result r = m.result();
        StringBuilder out = new StringBuilder("<section class=\"pagehead\"><h1>Compare programs</h1><p class=\"lead\">")
                .append("Side by side: degree type, department, cost, deadline, description and the topics each page focuses on. ")
                .append("<span class=\"sbs-key same\">Same</span> and <span class=\"sbs-key diff\">differs</span> are marked on every row.</p>");
        if (!m.backQuery().isBlank()) {
            out.append("<p><a href=\"/app?q=").append(escape(encode(m.backQuery()))).append("\">← Back to results for “")
                    .append(escape(m.backQuery())).append("”</a></p>");
        }
        out.append("</section>");
        if (!r.ok()) {
            out.append("<div class=\"card empty\"><h2>").append(escape(r.error())).append("</h2><p>Tick <b>Compare</b> on two to ")
                    .append(ProgramComparison.MAX_PROGRAMS).append(" search results, then press <b>Compare selected</b>. ")
                    .append("<a href=\"/app\">Search programs</a></p></div>");
            return layout(page, out.toString());
        }
        int n = r.columns().size();

        // Residency switch: tuition and deadlines depend on it.
        out.append("<p class=\"small\">Fees and deadlines for: ")
                .append(residencyLink(m, false)).append(" · ").append(residencyLink(m, true)).append("</p>");

        out.append("<div class=\"card\"><div class=\"tablewrap\"><table class=\"sbs\" data-columns=\"").append(n)
                .append("\"><thead><tr><th scope=\"col\"><span class=\"sr-only\">Detail</span></th>");
        for (int i = 0; i < n; i++) {
            ProgramComparison.Column c = r.columns().get(i);
            String id = c.program().getId();
            out.append("<th scope=\"col\"><span class=\"uni-badge u-").append(escape(c.program().getUniversityId())).append("\">")
                    .append(escape(c.universityShort())).append("</span><a class=\"sbs-name\" href=\"/program?id=")
                    .append(escape(encode(id))).append(m.backQuery().isBlank() ? "" : "&amp;q=" + escape(encode(m.backQuery())))
                    .append("\">").append(escape(c.program().getName())).append("</a>");
            if (n > ProgramComparison.MIN_PROGRAMS) {
                out.append("<a class=\"sbs-remove\" href=\"").append(escape(compareUrl(m, id, m.international())))
                        .append("\" title=\"Remove from the comparison\">Remove</a>");
            }
            out.append("</th>");
        }
        out.append("</tr></thead><tbody>");
        for (ProgramComparison.Row row : r.rows()) {
            out.append("<tr class=\"").append(row.same() ? "same" : "diff").append("\"><th scope=\"row\">")
                    .append(escape(row.label())).append(" <span class=\"sbs-flag\">").append(row.same() ? "same" : "differs")
                    .append("</span></th>");
            for (int i = 0; i < n; i++) {
                out.append("<td").append(row.known(i) ? "" : " class=\"unknown\"").append(">")
                        .append(escape(row.values().get(i)));
                if (row.best() == i) {
                    out.append(" <span class=\"pill best\">")
                            .append(row.label().startsWith("Tuition") ? "lowest" : "shortest").append("</span>");
                }
                out.append("</td>");
            }
            out.append("</tr>");
        }
        out.append("<tr class=\"diff\"><th scope=\"row\">Description</th>");
        for (ProgramComparison.Column c : r.columns()) {
            out.append("<td class=\"sbs-desc\">").append(c.description().isBlank() ? "<span class=\"muted\">Not published</span>"
                    : escape(c.description())).append("</td>");
        }
        out.append("</tr><tr><th scope=\"row\">Keywords <span class=\"sbs-flag\">page topics</span></th>");
        ProgramComparison.Keywords k = r.keywords();
        for (int i = 0; i < n; i++) {
            ProgramComparison.Column c = r.columns().get(i);
            out.append("<td><div class=\"chips\">");
            for (String word : c.keywords()) {
                String kind = k.shared().contains(word) ? "shared" : k.some().contains(word) ? "some" : "only";
                out.append("<a class=\"chip small kw ").append(kind).append("\" href=\"/app?q=").append(escape(encode(word)))
                        .append("\" title=\"").append(kind.equals("shared") ? "On every program's page"
                                : kind.equals("some") ? "On some of these pages" : "Only this program focuses on it")
                        .append("\">").append(escape(word)).append("</a>");
            }
            if (c.keywords().isEmpty()) {
                out.append("<span class=\"muted\">No clear topics</span>");
            }
            out.append("</div></td>");
        }
        out.append("</tr></tbody></table></div><p class=\"small muted\">Keyword colours: ")
                .append("<span class=\"chip small kw shared\">every program</span> ")
                .append("<span class=\"chip small kw some\">some programs</span> ")
                .append("<span class=\"chip small kw only\">this program only</span></p></div>");

        out.append("<div class=\"grid2\"><section class=\"card\"><h2>What they have in common</h2>");
        list(out, r.similarities(), "Nothing in common among the details compared.");
        out.append("</section><section class=\"card\"><h2>Where they differ</h2>");
        list(out, r.differences(), "No differences among the details compared.");
        out.append("</section></div>");

        out.append("<section class=\"card\"><h2>How alike are the pages? <span class=\"how\" tabindex=\"0\" title=\"")
                .append("The same measure as “Same program at other universities”: how closely the two pages' word counts ")
                .append("(rare words weigh more) line up, blended with how alike the program names are.\">how?</span></h2>")
                .append("<ul class=\"similarlist\">");
        for (ProgramComparison.Pair pair : r.pairs()) {
            out.append("<li><div class=\"similarhead\">").append(escape(label(r, pair.first()))).append(" ↔ ")
                    .append(escape(label(r, pair.second()))).append(" <span class=\"pill simpill")
                    .append(pair.percent() >= 40 ? " close" : "").append("\">").append(pair.percent()).append("% alike</span></div>");
            if (!pair.sharedTopics().isEmpty()) {
                out.append("<small>Both focus on ").append(escape(String.join(", ", pair.sharedTopics()))).append("</small>");
            }
            out.append("</li>");
        }
        out.append("</ul></section>");
        return layout(page, out.toString());
    }

    private static String label(ProgramComparison.Result r, int column) {
        ProgramComparison.Column c = r.columns().get(column);
        return c.universityShort() + " " + c.program().getName();
    }

    private static void list(StringBuilder out, List<String> items, String empty) {
        if (items.isEmpty()) {
            out.append("<p class=\"muted\">").append(escape(empty)).append("</p>");
            return;
        }
        out.append("<ul class=\"sbs-list\">");
        for (String item : items) {
            out.append("<li>").append(escape(item)).append("</li>");
        }
        out.append("</ul>");
    }

    private static String residencyLink(Model m, boolean international) {
        String text = international ? "International students" : "Domestic students";
        if (m.international() == international) {
            return "<strong>" + text + "</strong>";
        }
        return "<a href=\"" + escape(compareUrl(m, null, international)) + "\">" + text + "</a>";
    }

    /** This comparison's URL, without {@code drop} and with the given residency. */
    static String compareUrl(Model m, String drop, boolean international) {
        List<String> parts = new ArrayList<>();
        for (String id : m.ids()) {
            if (!id.equals(drop)) {
                parts.add("id=" + encode(id));
            }
        }
        if (international) {
            parts.add("residency=international");
        }
        if (!m.backQuery().isBlank()) {
            parts.add("q=" + encode(m.backQuery()));
        }
        return "/compare?" + String.join("&", parts);
    }
}
