package finder.portal;

import finder.crawl.Program;
import finder.match.ProgramFit;
import finder.portal.Views.Page;
import finder.universities.Corpus;
import finder.universities.ProgramProfile;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static finder.portal.Views.*;
import static finder.portal.Web.encode;
import static finder.portal.Web.escape;

/** Program fit form and shortlist. */
final class FitPage {
    private FitPage() {}

    record Model(Map<String, String> form, Map<String, String> errors, ProgramFit.Result result,
                 List<Corpus.UniversityStats> universities, LocalDate today){}

    static String render(Page page, Model m) {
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

    private static String shortName(Model m, String id) {
        for (Corpus.UniversityStats stats : m.universities()) {
            if (stats.id().equals(id)) {
                return stats.name();
            }
        }
        return id;
    }
}
