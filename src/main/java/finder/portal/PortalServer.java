package finder.portal;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import finder.AppConfig;
import finder.crawl.HttpPageFetcher;
import finder.crawl.PageFetcher;
import finder.crawl.Program;
import finder.index.SearchFrequency;
import finder.match.ProgramFit;
import finder.regex.FieldValidator;
import finder.sources.CrawlStatusStore;
import finder.sources.SourceRegistry;
import finder.sources.UniversitySource;
import finder.text.Tokens;
import finder.universities.Corpus;
import finder.universities.SearchDocument;

import java.io.IOException;
import java.io.InputStream;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The alumni portal: one JDK HTTP server, server-rendered pages, no framework.
 *
 * <p>Every request goes through {@link #handle}: it resolves the session, routes, and catches
 * everything. Expected problems (bad input, missing page, wrong role) become friendly pages with
 * the right status code; anything unexpected is logged with a short reference id and the user sees
 * only that id, never a stack trace or exception message.
 */
public final class PortalServer {
    private static final Logger LOG = Logger.getLogger(PortalServer.class.getName());
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final java.util.regex.Pattern APP_ID = java.util.regex.Pattern.compile("APP-\\d{5}");

    public record Config(Path dataDir, Path pagesDir, String host, int port, Duration sessionIdle,
                         Duration sessionAbsolute, String demoPassword, String adminPassword, int hashIterations,
                         Supplier<PageFetcher> fetchers, long crawlDelayMillis, int maxPages) {

        public static Config fromEnvironment() {
            return new Config(AppConfig.dataDir(), AppConfig.pagesDir(), AppConfig.host(), AppConfig.port(),
                    Duration.ofMinutes(AppConfig.sessionMinutes()), Duration.ofHours(12), AppConfig.demoPassword(),
                    AppConfig.adminPassword(), AuthStore.DEFAULT_ITERATIONS, HttpPageFetcher::new,
                    AppConfig.crawlDelayMillis(), AppConfig.maxPages());
        }
    }

    private final Config config;
    private final AuthStore auth;
    private final ApplicationStore applications;
    private final SearchService search;
    private final SessionManager sessions;
    private final LoginThrottle userThrottle;
    private final LoginThrottle addressThrottle;
    private final CrawlService crawler;
    private HttpServer server;
    private ExecutorService executor;

    public PortalServer(Config config) throws IOException {
        this.config = config;
        Corpus corpus = Corpus.load(config.dataDir(), config.pagesDir());
        corpus.warnings().stream().limit(10).forEach(w -> LOG.warning(w));
        SearchFrequency frequency = new SearchFrequency(config.dataDir().resolve("search-frequency.tsv"));
        frequency.load();
        this.search = new SearchService(corpus, frequency);
        search.pruneSearchFrequency();
        this.auth = new AuthStore(config.dataDir().resolve("users.tsv"), config.hashIterations());
        auth.load();
        auth.ensureSeed(config.demoPassword(), config.adminPassword());
        this.applications = new ApplicationStore(config.dataDir().resolve("applications.csv"));
        applications.load();
        this.sessions = new SessionManager(config.sessionIdle(), config.sessionAbsolute());
        this.userThrottle = new LoginThrottle(5, Duration.ofMinutes(5).toMillis(), System::currentTimeMillis);
        this.addressThrottle = new LoginThrottle(30, Duration.ofMinutes(5).toMillis(), System::currentTimeMillis);
        this.crawler = new CrawlService(config.dataDir(), config.pagesDir(), config.fetchers(),
                config.crawlDelayMillis(), config.maxPages(), search);
    }

    public synchronized PortalServer start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(config.host(), config.port()), 64);
        executor = Executors.newFixedThreadPool(16, runnable -> {
            Thread thread = new Thread(runnable, "portal-http");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.createContext("/", this::handle);
        server.start();
        return this;
    }

    public synchronized void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            try {
                executor.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public SearchService search() {
        return search;
    }

    public ApplicationStore applications() {
        return applications;
    }

    public CrawlService crawler() {
        return crawler;
    }

    public static void main(String[] args) {
        Config config = Config.fromEnvironment();
        PortalServer portal;
        try {
            portal = new PortalServer(config).start();
        } catch (BindException ex) {
            System.err.println("Port " + config.port() + " is already in use. Stop the other program or start with "
                    + "-Dportal.port=8748 (or PORTAL_PORT=8748).");
            System.exit(1);
            return;
        } catch (IOException ex) {
            System.err.println("The portal could not start: " + ex.getMessage());
            System.exit(1);
            return;
        }
        Runtime.getRuntime().addShutdownHook(new Thread(portal::stop));
        Corpus corpus = portal.search().corpus();
        String host = "0.0.0.0".equals(config.host()) ? "localhost" : config.host();
        System.out.println("Graduate Program Finder alumni portal");
        System.out.println("  " + corpus.programs().size() + " programs, " + corpus.savedPageCount() + " parsed pages, "
                + corpus.index().termCount() + " indexed words, from " + config.dataDir().toAbsolutePath());
        System.out.println("  Open http://" + host + ":" + portal.port() + "/");
        System.out.println("  Demo sign-ins: alumni / " + shown(config.demoPassword(), AppConfig.DEFAULT_DEMO_PASSWORD)
                + "   advisor / " + shown(config.adminPassword(), AppConfig.DEFAULT_ADMIN_PASSWORD));
        System.out.println("  Press Ctrl+C to stop.");
    }

    private static String shown(String value, String fallback) {
        return value.equals(fallback) ? value : "(from configuration)";
    }

    // =================================================================== request handling

    /** Per-request state. */
    private final class Ctx {
        final HttpExchange ex;
        final String method;
        final String path;
        final SessionManager.Session session;
        final boolean hadSessionCookie;
        String anonymousCsrf;
        Map<String, String> query;

        Ctx(HttpExchange ex) {
            this.ex = ex;
            this.method = ex.getRequestMethod().toUpperCase(Locale.ROOT);
            this.path = ex.getRequestURI().getPath();
            String sessionId = Web.cookie(ex, Web.SESSION_COOKIE);
            this.hadSessionCookie = !sessionId.isEmpty();
            this.session = sessions.get(sessionId);
        }

        AuthStore.User user() {
            return session == null ? null : session.user();
        }

        Map<String, String> query() {
            if (query == null) {
                query = Web.query(ex);
            }
            return query;
        }

        String param(String name) {
            return query().getOrDefault(name, "").trim();
        }

        String csrf() {
            if (session != null) {
                return session.csrf();
            }
            if (anonymousCsrf == null) {
                anonymousCsrf = Web.cookie(ex, Web.CSRF_COOKIE);
                if (!anonymousCsrf.matches("[A-Za-z0-9_-]{43}")) {
                    anonymousCsrf = sessions.token();
                    Web.addCookie(ex, Web.setCookie(Web.CSRF_COOKIE, anonymousCsrf, 2 * 60 * 60));
                }
            }
            return anonymousCsrf;
        }

        Views.Page page(String title, String nav) {
            return page(title, nav, null, null);
        }

        Views.Page page(String title, String nav, String flash, String flashKind) {
            return new Views.Page(title, user(), csrf(), nav, flash, flashKind, footer());
        }
    }

    private void handle(HttpExchange exchange) {
        Ctx ctx = null;
        try {
            ctx = new Ctx(exchange);
            route(ctx);
        } catch (Web.BadRequest ex) {
            fail(exchange, ctx, ex.status(), titleFor(ex.status()), ex.getMessage(), null);
        } catch (Throwable ex) {
            byte[] id = new byte[4];
            RANDOM.nextBytes(id);
            String reference = HexFormat.of().formatHex(id);
            LOG.log(Level.SEVERE, "Request " + exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath()
                    + " failed (reference " + reference + ")", ex);
            fail(exchange, ctx, 500, "Something went wrong",
                    "The portal hit an unexpected problem and nothing was changed. Please try again.", reference);
        }
    }

    private void fail(HttpExchange exchange, Ctx ctx, int status, String title, String message, String reference) {
        try {
            String path = exchange.getRequestURI().getPath();
            if (path.startsWith("/api/")) {
                Web.json(exchange, status, "{\"error\":" + Web.jsonString(message)
                        + (reference == null ? "" : ",\"reference\":" + Web.jsonString(reference)) + "}");
            } else {
                AuthStore.User user = ctx == null ? null : ctx.user();
                String csrf = ctx == null || ctx.session == null ? "" : ctx.session.csrf();
                Web.html(exchange, status, Views.error(new Views.Page(title, user, csrf, "", null, null, footer()),
                        status, title, message, reference));
            }
        } catch (IOException | RuntimeException ignored) {
            exchange.close();
        }
    }

    private static String titleFor(int status) {
        return switch (status) {
            case 403 -> "Not allowed";
            case 404 -> "Page not found";
            case 405 -> "Not supported";
            case 413 -> "Too large";
            default -> "Check your request";
        };
    }

    private void route(Ctx c) throws IOException {
        String p = c.path;
        if (p.startsWith("/static/")) {
            requireMethod(c, "GET");
            serveStatic(c);
            return;
        }
        switch (p) {
            case "/" -> { requireMethod(c, "GET"); landing(c); }
            case "/login" -> { requireMethod(c, "POST"); login(c); }
            case "/signup" -> { requireMethod(c, "POST"); signup(c); }
            case "/logout" -> { requireMethod(c, "POST"); logout(c); }
            case "/app" -> { requireMethod(c, "GET"); searchPage(c); }
            case "/program" -> { requireMethod(c, "GET"); programPage(c, null, null); }
            case "/apply" -> { requireMethod(c, "POST"); apply(c); }
            case "/match" -> { requireMethod(c, "GET"); matchPage(c); }
            case "/applications" -> { requireMethod(c, "GET"); applicationsPage(c); }
            case "/applications/withdraw" -> { requireMethod(c, "POST"); withdraw(c); }
            case "/admin" -> { requireMethod(c, "GET"); adminPage(c); }
            case "/admin/decide" -> { requireMethod(c, "POST"); decide(c); }
            case "/admin/crawl" -> { requireMethod(c, "POST"); startCrawl(c); }
            case "/admin/crawl/cancel" -> { requireMethod(c, "POST"); cancelCrawl(c); }
            case "/api/complete" -> { requireMethod(c, "GET"); apiComplete(c); }
            case "/api/validate" -> { requireMethod(c, "POST"); apiValidate(c); }
            case "/api/applications" -> { requireMethod(c, "GET"); apiApplications(c); }
            case "/api/crawl/status" -> { requireMethod(c, "GET"); apiCrawlStatus(c); }
            case "/healthz" -> Web.text(c.ex, 200, "ok");
            default -> throw new Web.BadRequest(404, "There is no page at this address.");
        }
    }

    private static void requireMethod(Ctx c, String method) {
        boolean ok = c.method.equals(method) || ("GET".equals(method) && "HEAD".equals(c.method));
        if (!ok) {
            c.ex.getResponseHeaders().set("Allow", method);
            throw new Web.BadRequest(405, "This address does not accept " + c.method + " requests.");
        }
    }

    /** Signed-in user, or a redirect to the sign-in page (pages) / 401 (APIs). Returns null after redirecting. */
    private AuthStore.User requireUser(Ctx c) throws IOException {
        if (c.user() != null) {
            return c.user();
        }
        if (c.path.startsWith("/api/")) {
            Web.json(c.ex, 401, "{\"error\":\"Sign in first.\"}");
        } else {
            if (c.hadSessionCookie) {
                Web.addCookie(c.ex, Web.clearCookie(Web.SESSION_COOKIE));
            }
            Web.redirect(c.ex, c.hadSessionCookie ? "/?expired=1" : "/");
        }
        return null;
    }

    private AuthStore.User requireRole(Ctx c, boolean admin) throws IOException {
        AuthStore.User user = requireUser(c);
        if (user != null && user.isAdmin() != admin) {
            throw new Web.BadRequest(403, admin ? "Only graduate advisors can open the advisor desk."
                    : "Advisors review applications; they do not submit them.");
        }
        return user;
    }

    private Map<String, String> postForm(Ctx c) throws IOException {
        Map<String, String> form = Web.readForm(c.ex);
        String expected = c.session != null ? c.session.csrf() : Web.cookie(c.ex, Web.CSRF_COOKIE);
        if (!SessionManager.sameToken(expected, form.get("csrf"))) {
            throw new Web.BadRequest(403, "This form expired or did not come from the portal. Go back, reload the page and try again.");
        }
        return form;
    }

    // =================================================================== sign in / sign up

    private void landing(Ctx c) throws IOException {
        if (c.user() != null) {
            Web.redirect(c.ex, c.user().isAdmin() ? "/admin" : "/app");
            return;
        }
        String notice = c.query().containsKey("expired") ? "Your session ended after " + sessions.idleMinutes()
                + " minutes without activity. Please sign in again."
                : c.query().containsKey("bye") ? "You are signed out." : "";
        String tab = "signup".equals(c.param("tab")) ? "signup" : "signin";
        renderLanding(c, 200, tab, "", "", Map.of(), Map.of(), notice);
    }

    private void renderLanding(Ctx c, int status, String tab, String loginError, String username,
                               Map<String, String> signup, Map<String, String> errors, String notice) throws IOException {
        Corpus corpus = search.corpus();
        Views.Landing model = new Views.Landing(c.csrf(), tab, loginError, username, signup, errors, notice,
                corpus.stats(), corpus.programs().size(), corpus.savedPageCount(), corpus.index().termCount());
        Web.html(c.ex, status, Views.landing(c.page("Welcome", ""), model));
    }

    private void login(Ctx c) throws IOException {
        Map<String, String> form = postForm(c);
        String username = form.getOrDefault("username", "").trim();
        String password = form.getOrDefault("password", "");
        String userKey = "u:" + username.toLowerCase(Locale.ROOT);
        String ipKey = "ip:" + c.ex.getRemoteAddress().getAddress().getHostAddress();
        long wait = Math.max(userThrottle.retryAfterSeconds(userKey), addressThrottle.retryAfterSeconds(ipKey));
        if (wait > 0) {
            renderLanding(c, 429, "signin", "Too many failed attempts. Try again in " + wait + " seconds.", username,
                    Map.of(), Map.of(), "");
            return;
        }
        AuthStore.User user = auth.login(username, password);
        if (user == null) {
            userThrottle.failed(userKey);
            addressThrottle.failed(ipKey);
            renderLanding(c, 401, "signin", "That username and password do not match an account.", username,
                    Map.of(), Map.of(), "");
            return;
        }
        userThrottle.succeeded(userKey);
        signIn(c, user, user.isAdmin() ? "/admin" : "/app");
    }

    private void signup(Ctx c) throws IOException {
        Map<String, String> form = postForm(c);
        AuthStore.Registration registration = auth.register(form, LocalDate.now());
        if (!registration.ok()) {
            Map<String, String> keep = new HashMap<>(form);
            keep.remove("password");
            keep.remove("confirm");
            keep.remove("csrf");
            renderLanding(c, 422, "signup", "", "", keep, registration.errors(), "");
            return;
        }
        signIn(c, registration.user(), "/app?flash=welcome");
    }

    private void signIn(Ctx c, AuthStore.User user, String target) throws IOException {
        if (c.session != null) {
            sessions.invalidate(c.session.id());
        }
        SessionManager.Session session = sessions.create(user);
        Web.addCookie(c.ex, Web.setCookie(Web.SESSION_COOKIE, session.id(), -1));
        Web.addCookie(c.ex, Web.clearCookie(Web.CSRF_COOKIE));
        Web.redirect(c.ex, target);
    }

    private void logout(Ctx c) throws IOException {
        if (c.session == null) {
            Web.addCookie(c.ex, Web.clearCookie(Web.SESSION_COOKIE));
            Web.redirect(c.ex, "/");
            return;
        }
        postForm(c);
        sessions.invalidate(c.session.id());
        Web.addCookie(c.ex, Web.clearCookie(Web.SESSION_COOKIE));
        Web.redirect(c.ex, "/?bye=1");
    }

    // =================================================================== alumni pages

    private void searchPage(Ctx c) throws IOException {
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
        Views.SearchView model = new Views.SearchView(result, q, uni, sort, false, search.corpus().stats(),
                search.recent(user.username()), search.trending(8), search.searchFrequency().totalSearches());
        Web.html(c.ex, 200, Views.search(c.page(q.isEmpty() ? "Search" : q, "search", flash, "ok"), model));
    }

    private void programPage(Ctx c, Map<String, String> submitted, Map<String, String> errors) throws IOException {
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
        Views.ProgramView model = new Views.ProgramView(program, document, corpus.profile(id),
                corpus.universityName(program.getUniversityId()), corpus.facts(id), search.topWords(id, 12),
                existing, form, errors == null ? Map.of() : errors, termCounts, q,
                FieldValidator.upcomingTerms(today, 6), today);
        String flash = errors != null && errors.containsKey("form") ? errors.get("form") : null;
        Web.html(c.ex, errors == null || errors.isEmpty() ? 200 : 422,
                Views.program(c.page(program.getName(), "search", flash, "warn"), model));
    }

    private void apply(Ctx c) throws IOException {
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

    private void matchPage(Ctx c) throws IOException {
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
        Views.MatchView model = new Views.MatchView(form, errors, result, search.corpus().stats(), today);
        Web.html(c.ex, errors.isEmpty() ? 200 : 422, Views.match(c.page("Program fit", "match"), model));
    }

    private void applicationsPage(Ctx c) throws IOException {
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
        Web.html(c.ex, 200, Views.applications(c.page("My applications", "applications", flash, kind),
                applications.forUser(user.username()), search.corpus()));
    }

    private void withdraw(Ctx c) throws IOException {
        AuthStore.User user = requireRole(c, false);
        if (user == null) {
            return;
        }
        Map<String, String> form = postForm(c);
        String error = applications.withdraw(form.getOrDefault("id", ""), user.username());
        Web.redirect(c.ex, error.isEmpty() ? "/applications?flash=withdrawn" : "/applications?flash=notwithdrawn");
    }

    // =================================================================== advisor

    private void adminPage(Ctx c) throws IOException {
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
        Views.AdminView model = new Views.AdminView(applications.all(), applications.countsByStatus(), corpus,
                CrawlStatusStore.load(config.dataDir()), crawler.status(), FieldValidator.validate(corpus.programs()));
        Web.html(c.ex, 200, Views.admin(c.page("Advisor desk", "admin", flash, kind), model));
    }

    private void decide(Ctx c) throws IOException {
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

    private void startCrawl(Ctx c) throws IOException {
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

    private void cancelCrawl(Ctx c) throws IOException {
        if (requireRole(c, true) == null) {
            return;
        }
        postForm(c);
        crawler.cancel();
        Web.redirect(c.ex, "/admin?flash=cancel#data");
    }

    // =================================================================== JSON APIs

    private void apiComplete(Ctx c) throws IOException {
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

    private void apiValidate(Ctx c) throws IOException {
        Map<String, String> form = Web.readForm(c.ex);
        String field = form.getOrDefault("field", "");
        String message = FieldValidator.checkField(field, form.getOrDefault("value", ""), LocalDate.now());
        if ("Unknown field.".equals(message)) {
            throw new Web.BadRequest(400, "Unknown field.");
        }
        Web.json(c.ex, 200, "{\"field\":" + Web.jsonString(field) + ",\"ok\":" + message.isEmpty()
                + ",\"message\":" + Web.jsonString(message) + "}");
    }

    private void apiApplications(Ctx c) throws IOException {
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

    private void apiCrawlStatus(Ctx c) throws IOException {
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

    // =================================================================== static files and helpers

    private static final Map<String, String> STATIC = Map.of(
            "/static/app.css", "text/css; charset=utf-8",
            "/static/app.js", "text/javascript; charset=utf-8");

    private void serveStatic(Ctx c) throws IOException {
        String type = STATIC.get(c.path);
        if (type == null) {
            throw new Web.BadRequest(404, "There is no file at this address.");
        }
        String resource = "/web/" + c.path.substring("/static/".length());
        try (InputStream in = PortalServer.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("Missing resource " + resource);
            }
            c.ex.getResponseHeaders().set("Cache-Control", "public, max-age=300");
            Web.send(c.ex, 200, type, in.readAllBytes());
        }
    }

    private String footer() {
        Corpus corpus = search.corpus();
        return corpus.programs().size() + " programs · " + corpus.savedPageCount() + " parsed program pages · "
                + corpus.universities().size() + " universities · COMP 8547 Graduate Program Finder";
    }

    private static int parseInt(String value, int fallback) {
        try {
            int parsed = Integer.parseInt(value);
            return parsed > 0 && parsed < 10_000 ? parsed : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
