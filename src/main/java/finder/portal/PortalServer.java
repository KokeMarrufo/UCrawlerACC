package finder.portal;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import finder.AppConfig;
import finder.crawl.HttpPageFetcher;
import finder.crawl.PageFetcher;
import finder.crawl.Program;
import finder.index.SearchFrequency;
import finder.universities.Corpus;

import java.io.IOException;
import java.io.InputStream;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;

import static finder.portal.Routes.requireMethod;

/**
 * The alumni portal: one JDK HTTP server, server-rendered pages, no framework.
 *
 * <p>Every request goes through {@link #handle}: it resolves the session, routes to one of the
 * handler classes ({@link AccountRoutes}, {@link AlumniRoutes}, {@link AdvisorRoutes},
 * {@link ApiRoutes}), and catches
 * everything. Expected problems (bad input, missing page, wrong role) become friendly pages with
 * the right status code; anything unexpected is logged with a short reference id and the user sees
 * only that id, never a stack trace or exception message.
 */
public final class PortalServer {
    private static final Logger LOG = Logger.getLogger(PortalServer.class.getName());
    private static final SecureRandom RANDOM = new SecureRandom();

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
    private final AccountRoutes account;
    private final AlumniRoutes alumni;
    private final AdvisorRoutes advisor;
    private final ApiRoutes api;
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
        this.account = new AccountRoutes(auth, sessions, userThrottle, addressThrottle, search);
        this.alumni = new AlumniRoutes(search, applications);
        this.advisor = new AdvisorRoutes(config, search, applications, crawler);
        this.api = new ApiRoutes(search, applications, crawler);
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
            portal = new PortalServer(config);
            if (AppConfig.seedDemoApplications()) {
                int added = DemoApplications.seed(portal.applications(), portal.search().corpus(), AppConfig.today());
                if (added > 0) {
                    System.out.println("  Added " + added + " demo applications for the advisor desk (-Dfinder.seedDemo=false to skip).");
                }
            }
            portal.start();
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

    private void handle(HttpExchange exchange) {
        Ctx ctx = null;
        try {
            ctx = new Ctx(exchange, sessions, this::footer);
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
            case "/" -> { requireMethod(c, "GET"); account.landing(c); }
            case "/login" -> { requireMethod(c, "POST"); account.login(c); }
            case "/signup" -> { requireMethod(c, "POST"); account.signup(c); }
            case "/logout" -> { requireMethod(c, "POST"); account.logout(c); }
            case "/app" -> { requireMethod(c, "GET"); alumni.searchPage(c); }
            case "/program" -> { requireMethod(c, "GET"); alumni.programPage(c, null, null); }
            case "/apply" -> { requireMethod(c, "POST"); alumni.apply(c); }
            case "/compare" -> { requireMethod(c, "GET"); alumni.comparePage(c); }
            case "/match" -> { requireMethod(c, "GET"); alumni.matchPage(c); }
            case "/applications" -> { requireMethod(c, "GET"); alumni.applicationsPage(c); }
            case "/applications/withdraw" -> { requireMethod(c, "POST"); alumni.withdraw(c); }
            case "/admin" -> { requireMethod(c, "GET"); advisor.adminPage(c); }
            case "/admin/decide" -> { requireMethod(c, "POST"); advisor.decide(c); }
            case "/admin/crawl" -> { requireMethod(c, "POST"); advisor.startCrawl(c); }
            case "/admin/crawl/cancel" -> { requireMethod(c, "POST"); advisor.cancelCrawl(c); }
            case "/api/complete" -> { requireMethod(c, "GET"); api.apiComplete(c); }
            case "/api/validate" -> { requireMethod(c, "POST"); api.apiValidate(c); }
            case "/api/spell" -> { requireMethod(c, "POST"); api.apiSpell(c); }
            case "/api/applications" -> { requireMethod(c, "GET"); api.apiApplications(c); }
            case "/api/crawl/status" -> { requireMethod(c, "GET"); api.apiCrawlStatus(c); }
            case "/healthz" -> Web.text(c.ex, 200, "ok");
            default -> throw new Web.BadRequest(404, "There is no page at this address.");
        }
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
}
