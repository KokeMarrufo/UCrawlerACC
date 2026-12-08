package finder.portal;

import finder.AppConfig;
import finder.crawl.Program;
import finder.match.ProgramComparison;
import finder.match.ProgramFit;
import finder.regex.FieldValidator;
import finder.sources.SourceRegistry;
import finder.text.Tokens;
import finder.universities.Corpus;
import finder.universities.ProgramProfile;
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
        // An unknown id (an old bookmark, a typo) is reported by the search, not silently widened.
        boolean unknownUni = !uni.isEmpty() && SourceRegistry.byId(uni) == null;
        SearchService.Sort sort = switch (c.param("sort")) {
            case "value" -> SearchService.Sort.VALUE;
            case "fit" -> SearchService.Sort.FIT;
            default -> SearchService.Sort.RELEVANCE;
        };
        Map<String, String> filters = SearchPage.filterValues(c.query());
        ProgramFit.Parsed parsed = ProgramFit.parse(filters, AppConfig.today());
        ProgramFit.Request fit = parsed.ok() ? parsed.request() : null;
        SearchService.Request request = new SearchService.Request(q, uni, user.username(), sort,
                fit != null && fit.international(), parseInt(c.param("page"), 1), "1".equals(c.param("exact")), fit);
        SearchService.Result result = null;
        if (!q.isEmpty() || request.fitting() || unknownUni) {
            result = search.search(request);
        }
        String flash = "welcome".equals(c.param("flash")) ? "Welcome, " + user.firstName()
                + ". Your alumni account is ready: search below, and open \u201cFits my budget\u201d to filter by tuition and deadline."
                : null;
        // "Compare selected" reloads these results with the picks; the comparison opens under the tray.
        java.util.List<String> picks = result != null && result.ok() ? compareIds(c) : java.util.List.of();
        boolean compareInternational = c.param(ComparePanel.RESIDENCY).isEmpty()
                ? fit != null && fit.international() : "international".equals(c.param(ComparePanel.RESIDENCY));
        SearchPage.Model model = new SearchPage.Model(result, q, unknownUni ? "" : uni, sort, filters, parsed.errors(), search.corpus().stats(),
                search.recent(user.username()), search.trending(8), search.searchFrequency().totalSearches(),
                picks, compareInternational, comparison(picks, compareInternational));
        String title = !q.isEmpty() ? q : result != null ? "Programs that fit" : "Search";
        Web.html(c.ex, 200, SearchPage.render(c.page(title, "search", flash, "ok"), model));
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
        LocalDate today = AppConfig.today();
        ApplicationStore.Application existing = user.isAdmin() ? null : applications.active(user.username(), id);
        java.util.List<ProgramPage.Similar> similar = new java.util.ArrayList<>();
        for (finder.match.SimilarPrograms.Match match : search.similarPrograms(id)) {
            var profile = corpus.profile(match.docId());
            similar.add(new ProgramPage.Similar(match, corpus.universityName(match.universityId()),
                    profile != null && profile.closed(today)));
        }
        // "Compare side by side" on a similar program opens the comparison inside that section.
        java.util.List<String> others = submitted == null ? compareIds(c) : java.util.List.of();
        others = others.stream().filter(other -> !other.equals(id)).toList();
        java.util.List<String> picks = new java.util.ArrayList<>();
        if (!others.isEmpty()) {
            picks.add(id);
            picks.addAll(others);
        }
        boolean compareInternational = "international".equals(c.param(ComparePanel.RESIDENCY));
        ProgramPage.Model model = new ProgramPage.Model(program, document, corpus.profile(id),
                corpus.universityName(program.getUniversityId()), corpus.facts(id), search.topWords(id, 12),
                existing, form, errors == null ? Map.of() : errors, termCounts, q,
                FieldValidator.upcomingTerms(today, 6), today, similar, search.programTopics(id),
                picks, compareInternational, comparison(picks, compareInternational));
        Web.html(c.ex, errors == null || errors.isEmpty() ? 200 : 422,
                ProgramPage.render(c.page(program.getName(), "search"), model));
    }

    /** The programs ticked for a side-by-side comparison, from the {@code cmp} parameters. */
    private static java.util.List<String> compareIds(Ctx c) {
        return ComparePanel.ids(Web.queryAll(c.ex, ComparePanel.IDS));
    }

    /** The comparison of {@code ids}, or null when nothing was picked. */
    private ProgramComparison.Result comparison(java.util.List<String> ids, boolean international) {
        return ids.isEmpty() ? null : ProgramComparison.compare(search.corpus(), ids, international, AppConfig.today());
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
        ProgramProfile profile = search.corpus().profile(program.getId());
        LocalDate today = AppConfig.today();
        if (profile != null && profile.closed(today)) {
            form.remove("csrf");
            programPage(c, form, Map.of(ApplicationStore.FORM_ERROR, "Applications for this program closed on "
                    + Views.DAY.format(profile.deadline(false, today).date()) + ". Nothing was submitted."));
            return;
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

    /**
     * The old "Program fit" address. Its budget, level, format, delivery and deadline filters now
     * live in the search results, so old links and bookmarks land there with the same filters.
     */
    void matchPage(Ctx c) throws IOException {
        if (requireUser(c) == null) {
            return;
        }
        Map<String, String> filters = SearchPage.filterValues(c.query());
        StringBuilder target = new StringBuilder("/app?q=").append(Web.encode(c.param("interests")));
        if (!c.param("uni").isEmpty()) {
            target.append("&uni=").append(Web.encode(c.param("uni")));
        }
        target.append("&sort=fit").append(SearchPage.filterQuery(filters));
        Web.redirect(c.ex, target.toString());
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
