package finder.portal;

import finder.crawl.Program;
import finder.match.ProgramFit;
import finder.regex.FieldValidator;
import finder.sources.SourceRegistry;
import finder.text.Tokens;
import finder.universities.Corpus;
import finder.universities.SearchDocument;

import java.io.IOException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import static finder.portal.Routes.parseInt;
import static finder.portal.Routes.postForm;
import static finder.portal.Routes.requireRole;
import static finder.portal.Routes.requireUser;

/** The alumni flow: search, a program page, apply, and my applications. */
final class AlumniRoutes {
    private static final Pattern APP_ID = Pattern.compile("APP-\\d{5}");

    private final SearchService search;
    private final ApplicationStore applications;

    AlumniRoutes(SearchService search, ApplicationStore applications) {
        this.search = search;
        this.applications = applications;
    }

    void searchPage(Ctx c) throws IOException {
        AuthStore.User user = requireUser(c);
        if (user == null) {
            return;
        }
        String q = c.param("q");
        String uni = c.param("uni");
        if (!uni.isEmpty() && SourceRegistry.byId(uni) == null) {
            uni = "";
        }
        SearchService.Sort sort = "value".equals(c.param("sort")) ? SearchService.Sort.VALUE : SearchService.Sort.RELEVANCE;
        SearchService.Result result = null;
        if (!q.isEmpty()) {
            result = search.search(new SearchService.Request(q, uni, user.username(), sort, false,
                    parseInt(c.param("page"), 1), "1".equals(c.param("exact"))));
        }
        String flash = "welcome".equals(c.param("flash")) ? "Welcome, " + user.firstName()
                + ". Your alumni account is ready: search below or try Program fit." : null;
        SearchPage.Model model = new SearchPage.Model(result, q, uni, sort, false, search.corpus().stats(),
                search.recent(user.username()), search.trending(8), search.searchFrequency().totalSearches());
        Web.html(c.ex, 200, SearchPage.render(c.page(q.isEmpty() ? "Search" : q, "search", flash, "ok"), model));
    }

    void programPage(Ctx c, Map<String, String> submitted, Map<String, String> errors) throws IOException {
        AuthStore.User user = requireUser(c);
        if (user == null) {
            return;
        }
        String id = submitted != null ? submitted.getOrDefault("id", "") : c.param("id");
        Corpus corpus = search.corpus();
        Program program = corpus.programById(id);
        if (program == null) {
            throw new Web.BadRequest(404, "We could not find that program. It may have been removed in the last crawl.");
        }
        SearchDocument document = corpus.document(id);
        String q = submitted != null ? submitted.getOrDefault("q", "").trim() : c.param("q");
        Map<String, Integer> termCounts = new LinkedHashMap<>();
        if (!q.isEmpty() && q.length() <= SearchService.MAX_QUERY_LENGTH) {
            for (String term : Tokens.queryTerms(q)) {
                termCounts.put(term, search.frequency(term, id).count());
            }
        }
        Map<String, String> form = new HashMap<>();
        if (submitted != null) {
            form.putAll(submitted);
        } else {
            form.put("fullName", user.fullName());
            form.put("email", user.email());
            form.put("phone", user.phone());
        }
        LocalDate today = LocalDate.now();
        ApplicationStore.Application existing = user.isAdmin() ? null : applications.active(user.username(), id);
        ProgramPage.Model model = new ProgramPage.Model(program, document, corpus.profile(id),
                corpus.universityName(program.getUniversityId()), corpus.facts(id), search.topWords(id, 12),
                existing, form, errors == null ? Map.of() : errors, termCounts, q,
                FieldValidator.upcomingTerms(today, 6), today);
        Web.html(c.ex, errors == null || errors.isEmpty() ? 200 : 422,
                ProgramPage.render(c.page(program.getName(), "search"), model));
    }

    void apply(Ctx c) throws IOException {
        AuthStore.User user = requireRole(c, false);
        if (user == null) {
            return;
        }
        Map<String, String> form = postForm(c);
        Program program = search.corpus().programById(form.getOrDefault("id", ""));
        if (program == null) {
            throw new Web.BadRequest(404, "We could not find that program.");
        }
        ApplicationStore.Outcome outcome = applications.submit(user.username(), program.getId(),
                program.getUniversityId(), program.getName(), form);
        if (!outcome.ok()) {
            form.remove("csrf");
            programPage(c, form, outcome.errors());
            return;
        }
        Web.redirect(c.ex, "/applications?flash=submitted&id=" + outcome.application().id());
    }

    void matchPage(Ctx c) throws IOException {
        AuthStore.User user = requireUser(c);
        if (user == null) {
            return;
        }
        LocalDate today = LocalDate.now();
        Map<String, String> form = new HashMap<>(c.query());
        Map<String, String> errors = Map.of();
        ProgramFit.Result result = null;
        if (form.containsKey("run")) {
            ProgramFit.Parsed parsed = ProgramFit.parse(form, today);
            errors = parsed.errors();
            if (parsed.ok()) {
                result = search.recommend(parsed.request(), today);
            }
        } else {
            form.clear();
        }
        FitPage.Model model = new FitPage.Model(form, errors, result, search.corpus().stats(), today);
        Web.html(c.ex, errors.isEmpty() ? 200 : 422, FitPage.render(c.page("Program fit", "match"), model));
    }

    void applicationsPage(Ctx c) throws IOException {
        AuthStore.User user = requireUser(c);
        if (user == null) {
            return;
        }
        if (user.isAdmin()) {
            Web.redirect(c.ex, "/admin#review");
            return;
        }
        String flash = null;
        String kind = "ok";
        String id = c.param("id");
        switch (c.param("flash")) {
            case "submitted" -> flash = APP_ID.matcher(id).matches() ? "Application " + id
                    + " submitted. You will see the advisor's decision here." : null;
            case "withdrawn" -> flash = "Application withdrawn.";
            case "notwithdrawn" -> {
                flash = "That application can no longer be withdrawn.";
                kind = "warn";
            }
            default -> { }
        }
        Web.html(c.ex, 200, ApplicationsPage.render(c.page("My applications", "applications", flash, kind),
                applications.forUser(user.username()), search.corpus()));
    }

    void withdraw(Ctx c) throws IOException {
        AuthStore.User user = requireRole(c, false);
        if (user == null) {
            return;
        }
        Map<String, String> form = postForm(c);
        String error = applications.withdraw(form.getOrDefault("id", ""), user.username());
        Web.redirect(c.ex, error.isEmpty() ? "/applications?flash=withdrawn" : "/applications?flash=notwithdrawn");
    }
}
