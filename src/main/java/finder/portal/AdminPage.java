package finder.portal;

import finder.crawl.Program;
import finder.portal.Views.Page;
import finder.regex.FieldValidator;
import finder.sources.CrawlStatusStore;
import finder.universities.Corpus;

import java.util.List;
import java.util.Map;

import static finder.portal.Views.*;
import static finder.portal.Web.encode;
import static finder.portal.Web.escape;

/** The advisor desk: application review and program data refresh. */
final class AdminPage {
    private AdminPage() {}

    record Model(List<ApplicationStore.Application> applications, Map<String, Integer> statusCounts,
                 Corpus corpus, Map<String, CrawlStatusStore.Entry> crawlStatus, CrawlService.Status crawl,
                 FieldValidator.Report quality) {}

    static String render(Page page, Model m) {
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
                        .append(escape(when(a.createdAt()))).append("</small></td><td><strong>")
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
                    .append("</span></td><td><small>").append(entry == null ? "never crawled from this copy"
                            : "Last run: " + escape(finder.crawl.CrawlReport.describeMethod(entry.method())))
                    .append("</small><br><small class=\"muted\">Next run: ")
                    .append(escape(source == null ? "" : source.crawlerDescription())).append("</small></td><td>")
                    .append(stat.programs()).append("</td><td>").append(stat.savedPages()).append("</td><td><small>")
                    .append(entry == null ? "never" : escape(when(entry.finishedAt())))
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
            out.append("<details><summary>").append(finder.crawl.CrawlReport.count(m.corpus().warnings().size(), "loading note", "loading notes")).append("</summary><ul class=\"small\">");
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
}
