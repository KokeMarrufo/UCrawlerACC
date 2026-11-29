package finder.portal;

import finder.crawl.Program;
import finder.portal.Views.Page;
import finder.universities.Corpus;

import java.util.List;

import static finder.portal.Views.*;
import static finder.portal.Web.encode;
import static finder.portal.Web.escape;

/** An alumnus's applications and their status timeline. */
final class ApplicationsPage {
    private ApplicationsPage() {}

    static String render(Page page, List<ApplicationStore.Application> applications, Corpus corpus) {
        StringBuilder out = new StringBuilder("<section class=\"pagehead\"><h1>My applications</h1><p class=\"lead\">")
                .append("Track every program you applied to. One application per program.</p></section>");
        if (applications.isEmpty()) {
            out.append("<div class=\"card empty\"><h2>You have not applied yet.</h2><p><a href=\"/app\">Search programs</a> or ")
                    .append("<a href=\"/app?sort=fit&amp;openOnly=on\">see programs still taking applications</a>, then apply from the program page.</p></div>");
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
}
