package finder.portal;

import finder.AppConfig;
import finder.regex.FieldValidator;
import finder.text.SpellChecker;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static finder.portal.Routes.postForm;
import static finder.portal.Routes.requireUser;

/** Small JSON endpoints behind the pages: suggestions while typing, field checks, crawl progress. */
final class ApiRoutes {
    static final int MAX_SPELL_TEXT = 2000;
    static final int MAX_SPELL_ISSUES = 20;

    private final SearchService search;
    private final ApplicationStore applications;
    private final CrawlService crawler;

    ApiRoutes(SearchService search, ApplicationStore applications, CrawlService crawler) {
        this.search = search;
        this.applications = applications;
        this.crawler = crawler;
    }

    void apiComplete(Ctx c) throws IOException {
        if (requireUser(c) == null) {
            return;
        }
        StringBuilder json = new StringBuilder("[");
        for (SearchService.Completion completion : search.complete(c.query().getOrDefault("q", ""), 8)) {
            if (json.length() > 1) {
                json.append(',');
            }
            json.append("{\"word\":").append(Web.jsonString(completion.word())).append(",\"count\":")
                    .append(completion.count()).append(",\"together\":").append(completion.together()).append(",\"query\":").append(Web.jsonString(completion.query()))
                    .append(",\"fix\":").append(completion.fix()).append('}');
        }
        Web.json(c.ex, 200, json.append(']').toString());
    }

    /** One field checked as it is typed. Needs the page's CSRF token, like every other POST. */
    void apiValidate(Ctx c) throws IOException {
        Map<String, String> form = postForm(c);
        String field = form.getOrDefault("field", "");
        String message = FieldValidator.checkField(field, form.getOrDefault("value", ""), AppConfig.today());
        if ("Unknown field.".equals(message)) {
            throw new Web.BadRequest(400, "Unknown field.");
        }
        Web.json(c.ex, 200, "{\"field\":" + Web.jsonString(field) + ",\"ok\":" + message.isEmpty()
                + ",\"message\":" + Web.jsonString(message) + "}");
    }

    /**
     * Spelling help for the application statement while it is typed: the doubtful words, where they
     * are in the text, and replacements. Signed-in users only; the form's CSRF token is required.
     */
    void apiSpell(Ctx c) throws IOException {
        if (requireUser(c) == null) {
            return;
        }
        Map<String, String> form = postForm(c);
        String text = form.getOrDefault("text", "");
        if (text.length() > MAX_SPELL_TEXT) {
            throw new Web.BadRequest(413, "That text is too long to check.");
        }
        StringBuilder json = new StringBuilder("{\"issues\":[");
        for (SpellChecker.Issue issue : search.spellChecker().checkText(text, MAX_SPELL_ISSUES)) {
            if (json.charAt(json.length() - 1) == '}') {
                json.append(',');
            }
            json.append("{\"word\":").append(Web.jsonString(issue.word())).append(",\"start\":").append(issue.start())
                    .append(",\"end\":").append(issue.end()).append(",\"suggestions\":[");
            for (int i = 0; i < issue.suggestions().size(); i++) {
                json.append(i > 0 ? "," : "").append(Web.jsonString(issue.suggestions().get(i)));
            }
            json.append("]}");
        }
        json.append("]");
        List<String> topics = search.programTopics(form.get("program"));
        if (!topics.isEmpty()) {
            finder.match.TopicHints.Hint hint = finder.match.TopicHints.hint(topics, text);
            json.append(",\"topics\":{\"mentioned\":").append(jsonList(hint.mentioned()))
                    .append(",\"missing\":").append(jsonList(hint.missing())).append("}");
        }
        Web.json(c.ex, 200, json.append("}").toString());
    }

    private static String jsonList(List<String> words) {
        StringBuilder out = new StringBuilder("[");
        for (String word : words) {
            out.append(out.length() > 1 ? "," : "").append(Web.jsonString(word));
        }
        return out.append("]").toString();
    }

    void apiApplications(Ctx c) throws IOException {
        AuthStore.User user = requireUser(c);
        if (user == null) {
            return;
        }
        List<ApplicationStore.Application> list = user.isAdmin() ? applications.all() : applications.forUser(user.username());
        StringBuilder json = new StringBuilder("[");
        for (ApplicationStore.Application a : list) {
            if (json.length() > 1) {
                json.append(',');
            }
            json.append("{\"id\":").append(Web.jsonString(a.id())).append(",\"programId\":").append(Web.jsonString(a.programId()))
                    .append(",\"program\":").append(Web.jsonString(a.programName())).append(",\"status\":")
                    .append(Web.jsonString(a.status())).append(",\"created\":").append(Web.jsonString(a.createdAt())).append('}');
        }
        Web.json(c.ex, 200, json.append(']').toString());
    }

    void apiCrawlStatus(Ctx c) throws IOException {
        if (c.user() == null) {
            Web.json(c.ex, 401, "{\"error\":\"Sign in first.\"}");
            return;
        }
        if (!c.user().isAdmin()) {
            throw new Web.BadRequest(403, "Advisors only.");
        }
        CrawlService.Status status = crawler.status();
        StringBuilder json = new StringBuilder("{\"running\":").append(status.running()).append(",\"current\":")
                .append(Web.jsonString(status.current())).append(",\"result\":").append(Web.jsonString(status.lastResult()))
                .append(",\"log\":[");
        for (int i = 0; i < status.log().size(); i++) {
            json.append(i > 0 ? "," : "").append(Web.jsonString(status.log().get(i)));
        }
        Web.json(c.ex, 200, json.append("]}").toString());
    }
}
