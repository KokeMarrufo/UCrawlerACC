package finder.portal;

import finder.match.ProgramComparison;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

import static finder.portal.Web.encode;
import static finder.portal.Web.escape;

/**
 * Side-by-side comparison of the programs an alumnus picked, one column per program. It is not a
 * page of its own: it opens as an expandable panel inside the results page (under the compare tray)
 * and inside "Same program at other universities" on a program page.
 */
final class ComparePanel {
    private ComparePanel() {}

    /** Query parameter holding each picked program id ({@code &cmp=A&cmp=B}). */
    static final String IDS = "cmp";
    /** Query parameter for the residency the fees and deadlines are shown for. */
    static final String RESIDENCY = "cmpres";

    /**
     * What to show. {@code link} builds the URL of the hosting page for another set of picks or
     * residency; {@code fixedId} is a program that cannot be removed (the program page's own one),
     * {@code closeUrl} the hosting page without the comparison.
     */
    record Model(ProgramComparison.Result result, List<String> ids, boolean international, String backQuery,
                 String fixedId, String closeUrl, BiFunction<List<String>, Boolean, String> link) {}

    /** The picked ids from {@code cmp} parameters (repeated or comma separated), each once, in order. */
    static List<String> ids(List<String> raw) {
        List<String> ids = new ArrayList<>();
        for (String value : raw) {
            for (String piece : value.split(",")) {
                String id = piece.trim();
                if (!id.isEmpty() && !ids.contains(id)) {
                    ids.add(id);
                }
            }
        }
        return ids;
    }

    /** "&cmp=A&cmp=B[&cmpres=international]" to append to the hosting page's URL. */
    static String params(List<String> ids, boolean international) {
        StringBuilder out = new StringBuilder();
        for (String id : ids) {
            out.append('&').append(IDS).append('=').append(encode(id));
        }
        if (international) {
            out.append('&').append(RESIDENCY).append("=international");
        }
        return out.toString();
    }

    static String render(Model m) {
        ProgramComparison.Result r = m.result();
        StringBuilder out = new StringBuilder("<details class=\"fitpanel card sbspanel\" id=\"compare\" open data-picks=\"")
                .append(escape(picksJson(m))).append("\"><summary><span>Compare programs</span><small class=\"muted\">")
                .append(r.ok() ? r.columns().size() + " side by side" : "nothing to compare yet")
                .append("</small></summary><div class=\"sbsbody\">");
        out.append("<p class=\"small\">Degree type, department, cost, deadline, description and the topics each page ")
                .append("focuses on. <span class=\"sbs-key same\">Same</span> and <span class=\"sbs-key diff\">differs</span> ")
                .append("are marked on every row. <a href=\"").append(escape(m.closeUrl())).append("\">Close comparison</a></p>");
        if (!r.ok()) {
            out.append("<p class=\"fielderror-summary\" role=\"alert\"><strong>").append(escape(r.error()))
                    .append("</strong> Tick <b>Compare</b> on two to ").append(ProgramComparison.MAX_PROGRAMS)
                    .append(" programs, then press <b>Compare selected</b>.</p></div></details>");
            return out.toString();
        }
        int n = r.columns().size();

        // Residency switch: tuition and deadlines depend on it.
        out.append("<p class=\"small\">Fees and deadlines for: ")
                .append(residencyLink(m, false)).append(" · ").append(residencyLink(m, true)).append("</p>");

        out.append("<div class=\"tablewrap\"><table class=\"sbs\" data-columns=\"").append(n)
                .append("\"><thead><tr><th scope=\"col\"><span class=\"sr-only\">Detail</span></th>");
        for (int i = 0; i < n; i++) {
            ProgramComparison.Column c = r.columns().get(i);
            String id = c.program().getId();
            out.append("<th scope=\"col\"><span class=\"uni-badge u-").append(escape(c.program().getUniversityId())).append("\">")
                    .append(escape(c.universityShort())).append("</span><a class=\"sbs-name\" href=\"/program?id=")
                    .append(escape(encode(id))).append(m.backQuery().isBlank() ? "" : "&amp;q=" + escape(encode(m.backQuery())))
                    .append("\">").append(escape(c.program().getName())).append("</a>");
            if (n > ProgramComparison.MIN_PROGRAMS && !id.equals(m.fixedId())) {
                List<String> rest = new ArrayList<>(m.ids());
                rest.remove(id);
                out.append("<a class=\"sbs-remove\" href=\"").append(escape(m.link().apply(rest, m.international())))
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
                .append("<span class=\"chip small kw only\">this program only</span></p>");

        out.append("<div class=\"grid2\"><section><h3>What they have in common</h3>");
        list(out, r.similarities(), "Nothing in common among the details compared.");
        out.append("</section><section><h3>Where they differ</h3>");
        list(out, r.differences(), "No differences among the details compared.");
        out.append("</section></div>");

        out.append("<section><h3>How alike are the pages? <span class=\"how\" tabindex=\"0\" title=\"")
                .append("The same measure as “Same program at other universities”: how closely the two pages' word counts ")
                .append("(rare words weigh more) line up, blended with how alike the program names are.\">how?</span></h3>")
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
        return out.append("</ul></section></div></details>").toString();
    }

    /** The compared programs as [{"id":…,"name":…}], so app.js can show them in the tray. */
    private static String picksJson(Model m) {
        StringBuilder out = new StringBuilder("[");
        if (m.result().ok()) {
            for (ProgramComparison.Column c : m.result().columns()) {
                if (out.length() > 1) {
                    out.append(',');
                }
                out.append("{\"id\":").append(Web.jsonString(c.program().getId())).append(",\"name\":")
                        .append(Web.jsonString(c.universityShort() + " · " + c.program().getName())).append('}');
            }
        }
        return out.append(']').toString();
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
        return "<a href=\"" + escape(m.link().apply(m.ids(), international)) + "\">" + text + "</a>";
    }
}
