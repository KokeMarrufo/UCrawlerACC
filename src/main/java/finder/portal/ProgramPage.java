package finder.portal;

import finder.crawl.Columns;
import finder.crawl.Program;
import finder.index.FrequencyCount;
import finder.match.ProgramFit;
import finder.portal.Views.Page;
import finder.regex.PatternFinder;
import finder.universities.ProgramProfile;
import finder.universities.SearchDocument;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static finder.portal.Views.*;
import static finder.portal.Web.encode;
import static finder.portal.Web.escape;

/** One program: key facts, what the official page says, and the application panel. */
final class ProgramPage {
    private ProgramPage() {}

    record Model(Program program, SearchDocument document, ProgramProfile profile, String universityName,
                 PatternFinder.Facts facts, List<FrequencyCount.WordCount> topWords,
                 ApplicationStore.Application existing, Map<String, String> form,
                 Map<String, String> errors, Map<String, Integer> termCounts, String backQuery, List<String> startTerms,
                 LocalDate today, List<Similar> similar, List<String> topics,
                 List<String> comparePicks, boolean compareInternational,
                 finder.match.ProgramComparison.Result comparison) {}

    /** A similar program at another university, with its university's name and whether it is closed. */
    record Similar(finder.match.SimilarPrograms.Match match, String universityName, boolean closed) {}

    static String render(Page page, Model m) {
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
        fact(out, "Tuition (domestic)", tuition(profile.tuitionDomestic(), p, false));
        fact(out, "Tuition (international)", tuition(profile.tuitionInternational(), p, true));
        ProgramProfile.Deadline deadline = profile.deadline(false, m.today());
        fact(out, "Application deadline", deadline == null ? "Not published" : DAY.format(deadline.date())
                + (deadline.open() ? " · " + ChronoUnit.DAYS.between(m.today(), deadline.date()) + " days left" : " · passed")
                + " (" + deadline.source() + ")");
        fact(out, "Minimum time", orDash(p.getDetail(Columns.MIN_TIME)));
        fact(out, "Maximum time", orDash(p.getDetail(Columns.MAX_TIME)));
        fact(out, "Minimum admission average", orDash(p.getDetail(Columns.ADMISSION_AVERAGE)));
        fact(out, "English requirement", orDash(p.getDetail(Columns.ENGLISH_REQUIREMENT)));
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
            contextList(out, "Deadlines", f.deadlines(), m.today(), false);
            foundChips(out, "Admission requirements", f.requirements(), null);
            feeList(out, PatternFinder.feeLines(m.document().text(), 8));
            contextList(out, "Other dates", f.dates(), m.today(), true);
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
                        .append("\" title=\"Mentioned ").append(wc.count()).append(wc.count() == 1 ? " time" : " times").append(" on this page\">")
                        .append(escape(wc.word())).append(" <b>").append(wc.count()).append("</b></a>");
            }
            out.append("</div>");
        }
        out.append("</section>");

        out.append(similarSection(m));

        SearchDocument doc = m.document();
        out.append("<section class=\"card provenance\"><h2>Where this comes from</h2><dl class=\"facts\">");
        fact(out, "Text source", doc.source().label());
        fact(out, "Page", doc.url());
        if (!doc.snapshot().isBlank()) {
            fact(out, "Saved snapshot", "data/pages/" + doc.snapshot());
        }
        if (!doc.fetchedAt().isBlank()) {
            fact(out, "Fetched", when(doc.fetchedAt()));
        }
        out.append("</dl></section></div>");

        out.append("<aside class=\"col-side\">");
        out.append(applyPanel(page, m));
        out.append("</aside></div>");
        return layout(page, out.toString());
    }

    private static String applyPanel(Page page, Model m) {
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
                    .append("<p class=\"muted small\">Submitted ").append(escape(when(existing.createdAt())))
                    .append(". You can only have one application per program.</p>")
                    .append("<a class=\"btn block\" href=\"/applications\">View my applications</a></section>");
            return out.toString();
        }
        ProgramProfile.Deadline deadline = m.profile().deadline(false, m.today());
        if (m.profile().closed(m.today())) {
            out.append("<h2>Apply to this program</h2><div class=\"closednote\" role=\"alert\"><strong>Applications closed on ")
                    .append(DAY.format(deadline.date())).append(".</strong> The university's catalog lists no later deadline. ")
                    .append("Check the official page for the next intake.</div>");
            if (m.errors().containsKey(ApplicationStore.FORM_ERROR)) {
                out.append("<p class=\"form-error\" role=\"alert\">").append(escape(m.errors().get(ApplicationStore.FORM_ERROR)))
                        .append("</p>");
            }
            out.append("<button class=\"btn primary block\" type=\"button\" disabled>Applications closed</button>");
            long open = m.similar().stream().filter(s -> !s.closed()).count();
            if (open > 0) {
                out.append("<p class=\"small\"><a href=\"#similar\">").append(open)
                        .append(open == 1 ? " similar program at another university is" : " similar programs at other universities are")
                        .append(" still open ↓</a></p>");
            }
            return out.append("</section>").toString();
        }
        Map<String, String> v = m.form();
        Map<String, String> e = m.errors();
        out.append("<h2>Apply to this program</h2><p class=\"muted small\">We check each field as you fill it in, ")
                .append("so you can fix mistakes before you submit.</p>");
        if (deadline != null && !deadline.open()) {
            out.append("<div class=\"closednote soft\">The latest deadline found on the program page, ")
                    .append(DAY.format(deadline.date())).append(", has passed. The page may be out of date: check the ")
                    .append("official page before you apply.</div>");
        } else if (deadline != null && ChronoUnit.DAYS.between(m.today(), deadline.date()) <= 14) {
            out.append("<div class=\"closednote soft\">Closes soon: apply by ").append(DAY.format(deadline.date()))
                    .append(".</div>");
        }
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
                .append("<textarea id=\"f-statement\" name=\"statement\" rows=\"6\" maxlength=\"2000\" data-validate=\"statement\" data-counter=\"50\" data-spell=\"/api/spell\" data-program=\"").append(escape(m.program().getId())).append("\" spellcheck=\"false\" aria-describedby=\"e-statement e-statement-spell e-statement-topics\">")
                .append(escape(v.get("statement"))).append("</textarea><small class=\"hint counter\"></small>")
                .append("<div class=\"spellnote\" id=\"e-statement-spell\" aria-live=\"polite\" hidden></div>")
                .append(topicHint(m.topics(), v.get("statement")))
                .append("<small class=\"field-error\" id=\"e-statement\" aria-live=\"polite\">")
                .append(badStatement ? escape(e.get("statement")) : "").append("</small></div>")
                .append("<button class=\"btn primary block\" type=\"submit\">Submit application</button></form></section>");
        return out.toString();
    }

    /**
     * Values with the words around them. Past dates are labelled, or left out with a count when
     * {@code hidePast} is set (old intake dates on a page are noise, an old deadline is a warning).
     */
    /**
     * "Same program at other universities": the closest pages at the other schools by cosine
     * similarity of their word-frequency vectors, with the shared topics that explain each match.
     */
    /**
     * The line under the statement: which of the program's main topics the statement mentions.
     * Rendered here for the first paint (and without JavaScript); app.js refreshes it as you type.
     */
    static String topicHint(List<String> topics, String statement) {
        if (topics.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder("<p class=\"topichint small\" id=\"e-statement-topics\" aria-live=\"polite\">");
        finder.match.TopicHints.Hint hint = finder.match.TopicHints.hint(topics, statement);
        out.append(topicHintText(hint, statement == null || statement.isBlank()));
        return out.append("</p>").toString();
    }

    static String topicHintText(finder.match.TopicHints.Hint hint, boolean empty) {
        int total = hint.mentioned().size() + hint.missing().size();
        if (empty) {
            return "This program's main topics: <b>" + escape(String.join(", ", hint.missing())) + "</b>.";
        }
        if (hint.mentioned().isEmpty()) {
            return "None of this program's main topics yet: " + escape(String.join(", ", hint.missing())) + ".";
        }
        String out = "You mention " + hint.mentioned().size() + " of this program's " + total + " main topics (<b>"
                + escape(String.join(", ", hint.mentioned())) + "</b>).";
        return hint.missing().isEmpty() ? out : out + " Not yet: " + escape(String.join(", ", hint.missing())) + ".";
    }

    static String similarSection(Model m) {
        StringBuilder out = new StringBuilder("<section class=\"card similar\" id=\"similar\"><h2>Same program at other ")
                .append("universities <span class=\"how\" tabindex=\"0\" title=\"Each page is a vector of word counts weighted ")
                .append("by how rare the word is across all pages (words on most pages, and each university's page template, ")
                .append("count for nothing). The percentage says how closely the two pages' weighted counts line up, blended with ")
                .append("how alike the program names are; 100% would be the same page.\">how?</span></h2>");
        if (m.comparison() != null) {
            out.append(ComparePanel.render(new ComparePanel.Model(m.comparison(), m.comparePicks(), m.compareInternational(),
                    m.backQuery(), m.program().getId(), selfUrl(m) + "#similar",
                    (ids, international) -> compareLink(m, ids, international))));
        }
        if (m.similar().isEmpty()) {
            return out.append("<p class=\"muted\">No program at the other four universities is close to this one.</p></section>")
                    .toString();
        }
        out.append("<ul class=\"similarlist\">");
        for (Similar s : m.similar()) {
            var match = s.match();
            out.append("<li><div class=\"similarhead\"><span class=\"uni-badge u-").append(escape(match.universityId()))
                    .append("\">").append(escape(s.universityName())).append("</span> <a href=\"")
                    .append(escape("/program?id=" + encode(match.docId())
                            + (m.backQuery().isBlank() ? "" : "&q=" + encode(m.backQuery()))))
                    .append("\">").append(escape(match.name())).append("</a> <span class=\"pill simpill")
                    .append(match.percent() >= 40 ? " close" : "").append("\" title=\"Page text ")
                    .append(Math.round(match.pageScore() * 100)).append("% alike, program name ")
                    .append(Math.round(match.nameScore() * 100)).append("% alike\">").append(match.percent())
                    .append("% ").append(match.percent() >= 40 ? "close match" : "related").append("</span>")
                    .append(s.closed() ? " <span class=\"pill muted\">closed</span>" : "")
                    .append(" <a class=\"small\" href=\"").append(escape(compareLink(m, List.of(m.program().getId(),
                            match.docId()), m.compareInternational()))).append("\">Compare side by side</a></div>");
            if (!match.sharedTopics().isEmpty()) {
                out.append("<small>Both pages focus on ").append(escape(String.join(", ", match.sharedTopics())))
                        .append("</small>");
            }
            out.append("</li>");
        }
        return out.append("</ul></section>").toString();
    }

    /** This program page, keeping the search it was opened from. */
    private static String selfUrl(Model m) {
        return "/program?id=" + encode(m.program().getId()) + (m.backQuery().isBlank() ? "" : "&q=" + encode(m.backQuery()));
    }

    /** This program page with {@code ids} compared inside "Same program at other universities". */
    private static String compareLink(Model m, List<String> ids, boolean international) {
        List<String> others = ids.stream().filter(id -> !id.equals(m.program().getId())).toList();
        return selfUrl(m) + ComparePanel.params(others, international) + "#compare";
    }

    /** One line per fee label: "Application fee $120.75 · $168.25"; where it came from is in the tooltip. */
    private static void feeList(StringBuilder out, List<PatternFinder.FeeLine> lines) {
        if (lines.isEmpty()) {
            return;
        }
        out.append("<h3>Fees mentioned</h3><ul class=\"found fees\">");
        for (PatternFinder.FeeLine line : lines) {
            out.append("<li title=\"").append(escape(line.snippet())).append("\"><strong>").append(escape(line.label()))
                    .append("</strong> ").append(escape(String.join(" · ", line.amounts()))).append("</li>");
        }
        out.append("</ul>");
    }

    private static void contextList(StringBuilder out, String title, List<PatternFinder.Dated> values, LocalDate today,
                                    boolean hidePast) {
        int hidden = 0;
        StringBuilder items = new StringBuilder();
        for (PatternFinder.Dated d : values) {
            boolean past = d.pastOn(today);
            if (past && hidePast) {
                hidden++;
                continue;
            }
            items.append("<li").append(past ? " class=\"past\"" : "").append("><strong>").append(escape(d.text()))
                    .append("</strong>").append(past ? " <span class=\"pill muted\">past</span>" : "")
                    .append("<small>").append(escape(d.snippet())).append("</small></li>");
        }
        if (items.isEmpty() && hidden == 0) {
            return;
        }
        out.append("<h3>").append(title).append("</h3>");
        if (!items.isEmpty()) {
            out.append("<ul class=\"found\">").append(items).append("</ul>");
        }
        if (hidden > 0) {
            out.append("<p class=\"muted small\">").append(hidden).append(hidden == 1 ? " date" : " dates")
                    .append(" already past not shown.</p>");
        }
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

    /**
     * The yearly tuition is used if the catalog provides it; otherwise, the rate per credit is used for course-based programs
     * and is labeled as such. Only the yearly figure is used by the budget filter.
     */
    static String tuition(Double yearly, Program p, boolean international) {
        if (yearly != null) {
            return ProgramFit.money(yearly) + " per year";
        }
        String credit = p.getDetail(international ? Columns.TUITION_CREDIT_INTERNATIONAL : Columns.TUITION_CREDIT_DOMESTIC);
        return credit.isBlank() ? "Not published" : credit + " per credit";
    }
}
