package finder.portal;

import finder.regex.FieldValidator;
import finder.sources.CrawlStatusStore;
import finder.sources.SourceRegistry;
import finder.sources.UniversitySource;
import finder.universities.Corpus;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static finder.portal.Routes.postForm;
import static finder.portal.Routes.requireRole;

/** The advisor desk: decisions on applications and program data refresh. */
final class AdvisorRoutes {
    private final PortalServer.Config config;
    private final SearchService search;
    private final ApplicationStore applications;
    private final CrawlService crawler;
    private final OverlapChecker overlaps = new OverlapChecker();

    AdvisorRoutes(PortalServer.Config config, SearchService search, ApplicationStore applications, CrawlService crawler) {
        this.config = config;
        this.search = search;
        this.applications = applications;
        this.crawler = crawler;
    }

    void adminPage(Ctx c) throws IOException {
        AuthStore.User user = requireRole(c, true);
        if (user == null) {
            return;
        }
        Corpus corpus = search.corpus();
        String flash = switch (c.param("flash")) {
            case "decided" -> "Decision saved. The applicant sees it on their applications page.";
            case "crawl" -> "Crawl started. Progress appears below; search keeps working on the current data.";
            case "busy" -> "A crawl is already running.";
            case "cancel" -> "Cancelling after the current page.";
            default -> c.param("error").equals("decide") ? "That decision is not allowed for the application's current status." : null;
        };
        String kind = c.param("error").isEmpty() && !"busy".equals(c.param("flash")) ? "ok" : "warn";
        List<ApplicationStore.Application> all = applications.all();
        AdminPage.Model model = new AdminPage.Model(all, applications.countsByStatus(), corpus,
                CrawlStatusStore.load(config.dataDir()), crawler.status(), FieldValidator.validate(corpus.programs()),
                overlaps.check(all, corpus));
        Web.html(c.ex, 200, AdminPage.render(c.page("Advisor desk", "admin", flash, kind), model));
    }

    void decide(Ctx c) throws IOException {
        if (requireRole(c, true) == null) {
            return;
        }
        Map<String, String> form = postForm(c);
        String status = form.getOrDefault("status", "");
        if (!ApplicationStore.STATUSES.contains(status)) {
            throw new Web.BadRequest(400, "Choose review, accept or reject.");
        }
        String note = form.getOrDefault("note", "");
        if (note.length() > 300) {
            note = note.substring(0, 300);
        }
        String error = applications.decide(form.getOrDefault("id", ""), status, note);
        Web.redirect(c.ex, error.isEmpty() ? "/admin?flash=decided#review" : "/admin?error=decide#review");
    }

    void startCrawl(Ctx c) throws IOException {
        if (requireRole(c, true) == null) {
            return;
        }
        Map<String, String> form = postForm(c);
        String uni = form.getOrDefault("uni", "");
        List<UniversitySource> sources = new ArrayList<>();
        if ("all".equals(uni)) {
            sources.addAll(SourceRegistry.all());
        } else if (SourceRegistry.byId(uni) != null) {
            sources.add(SourceRegistry.byId(uni));
        } else {
            throw new Web.BadRequest(400, "Choose a university to crawl.");
        }
        boolean started = crawler.start(sources, "on".equals(form.get("discover")));
        Web.redirect(c.ex, started ? "/admin?flash=crawl#data" : "/admin?flash=busy#data");
    }

    void cancelCrawl(Ctx c) throws IOException {
        if (requireRole(c, true) == null) {
            return;
        }
        postForm(c);
        crawler.cancel();
        Web.redirect(c.ex, "/admin?flash=cancel#data");
    }
}
