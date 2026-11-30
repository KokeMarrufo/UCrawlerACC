package finder.crawl;

import com.sun.net.httpserver.HttpServer;
import finder.sources.CrawlContext;
import finder.sources.CrawlPipeline;
import finder.sources.CrawlStatusStore;
import finder.sources.SourceRegistry;
import finder.sources.UniversitySource;
import finder.text.HtmlParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Breadth-first crawler, HTTP fetcher, safe CSV writing and the per-university crawl pipeline. */
class CrawlerTest {

    /** In-memory site: URL to HTML, anything else fails like a 404. */
    static class FakeFetcher implements PageFetcher {
        final Map<String, String> pages = new HashMap<>();
        final List<String> requested = new ArrayList<>();

        FakeFetcher page(String url, String html) {
            pages.put(url, html);
            return this;
        }

        @Override
        public FetchResult fetch(String url) {
            requested.add(url);
            String html = pages.get(url);
            return html == null ? FetchResult.failed(url, 404, "HTTP 404", 1) : FetchResult.ok(url, url, 200, html, 1);
        }
    }

    private static String links(String... hrefs) {
        StringBuilder out = new StringBuilder("<html><body><h1>Page</h1>");
        for (String href : hrefs) {
            out.append("<a href=\"").append(href).append("\">x</a>");
        }
        return out.append("</body></html>").toString();
    }

    private static WebCrawler.Config config(String seed, Pattern follow, int depth, int maxPages, AtomicBoolean cancelled) {
        return new WebCrawler.Config("test", List.of(seed), follow, null, depth, maxPages, 0, cancelled);
    }

    @Test
    void crawlIsBreadthFirstStaysOnHostAndVisitsEachPageOnce() {
        FakeFetcher site = new FakeFetcher()
                .page("https://u.example/programs", links("/programs/a", "/programs/b", "https://other.example/programs/x",
                        "/programs/a#top", "/news/1"))
                .page("https://u.example/programs/a", links("/programs/c", "/programs/b"))
                .page("https://u.example/programs/b", links("/programs/a"))
                .page("https://u.example/programs/c", links());
        List<String> order = new ArrayList<>();
        CrawlReport report = new WebCrawler(site).crawl(config("https://u.example/programs", Pattern.compile("/programs/"), 3, 50,
                null), page -> order.add(page.finalUrl()));
        assertEquals(List.of("https://u.example/programs", "https://u.example/programs/a", "https://u.example/programs/b",
                "https://u.example/programs/c"), order);
        assertEquals(4, report.fetched());
        assertTrue(report.failures().isEmpty());
        assertFalse(site.requested.contains("https://other.example/programs/x"));
        assertFalse(site.requested.contains("https://u.example/news/1"));
    }

    @Test
    void crawlRespectsDepthAndPageLimits() {
        FakeFetcher site = new FakeFetcher()
                .page("https://u.example/p", links("/p/1", "/p/2", "/p/3"))
                .page("https://u.example/p/1", links("/p/1/deep"))
                .page("https://u.example/p/2", links())
                .page("https://u.example/p/3", links())
                .page("https://u.example/p/1/deep", links());
        CrawlReport shallow = new WebCrawler(site).crawl(config("https://u.example/p", null, 1, 50, null), page -> { });
        assertEquals(4, shallow.fetched());
        CrawlReport limited = new WebCrawler(site).crawl(config("https://u.example/p", null, 5, 2, null), page -> { });
        assertEquals(2, limited.fetched());
        assertTrue(limited.notes().get(0).contains("page limit"));
    }

    @Test
    void failuresAndVisitorErrorsAreRecordedAndTheCrawlContinues() {
        FakeFetcher site = new FakeFetcher()
                .page("https://u.example/p", links("/p/missing", "/p/bad", "/p/ok"))
                .page("https://u.example/p/bad", links())
                .page("https://u.example/p/ok", links());
        List<String> processed = new ArrayList<>();
        CrawlReport report = new WebCrawler(site).crawl(config("https://u.example/p", null, 1, 50, null), page -> {
            if (page.finalUrl().endsWith("/bad")) {
                throw new IllegalStateException("broken markup");
            }
            processed.add(page.finalUrl());
        });
        assertEquals(List.of("https://u.example/p", "https://u.example/p/ok"), processed);
        assertEquals(2, report.failures().size());
        assertTrue(report.failures().get(0).reason().contains("404"));
        assertTrue(report.failures().get(1).reason().contains("broken markup"));
    }

    @Test
    void cancelledCrawlStopsAndMalformedSeedsAreReported() {
        AtomicBoolean cancelled = new AtomicBoolean(true);
        FakeFetcher site = new FakeFetcher().page("https://u.example/p", links());
        CrawlReport report = new WebCrawler(site).crawl(config("https://u.example/p", null, 1, 50, cancelled), page -> { });
        assertEquals(0, report.fetched());
        assertTrue(report.notes().contains("Cancelled."));

        CrawlReport bad = new WebCrawler(site).crawl(config("not a url", null, 1, 5, null), page -> { });
        assertEquals("malformed seed URL", bad.failures().get(0).reason());
        assertThrows(IllegalArgumentException.class, () -> new WebCrawler(null));
    }

    @Test
    void urlsAreNormalisedToOneKeyPerPage() {
        assertEquals("https://u.example/a", WebCrawler.normalize("HTTPS://U.Example/a/#frag"));
        assertEquals("https://u.example/", WebCrawler.normalize("https://u.example"));
        assertEquals("http://u.example:8080/a?x=1", WebCrawler.normalize("http://u.example:8080/a?x=1"));
        assertNull(WebCrawler.normalize("mailto:a@b.ca"));
        assertNull(WebCrawler.normalize("ftp://u.example/file"));
        assertNull(WebCrawler.normalize(" "));
        assertNull(WebCrawler.normalize("http://bad host/"));
    }

    // ---------------------------------------------------------------- HTTP fetcher against a local server

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private String serve(Map<String, Handler> routes) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        routes.forEach((path, handler) -> server.createContext(path, exchange -> {
            Response response = handler.handle();
            byte[] body = response.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", response.type());
            if (response.location() != null) {
                exchange.getResponseHeaders().set("Location", response.location());
            }
            exchange.sendResponseHeaders(response.status(), body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        }));
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    interface Handler {
        Response handle();
    }

    record Response(int status, String type, String body, String location) {
        Response(int status, String type, String body) {
            this(status, type, body, null);
        }

        static Response redirect(String location) {
            return new Response(301, "text/html", "<h1>Moved Permanently</h1>", location);
        }
    }

    private static HttpPageFetcher fastFetcher() {
        return new HttpPageFetcher(Duration.ofSeconds(2), Duration.ofSeconds(4), 3, 5);
    }

    @Test
    void fetcherRetriesServerErrorsButNotMissingPages() throws Exception {
        AtomicInteger flakyCalls = new AtomicInteger();
        AtomicInteger missingCalls = new AtomicInteger();
        String base = serve(Map.of(
                "/flaky", () -> flakyCalls.incrementAndGet() == 1
                        ? new Response(503, "text/html", "busy") : new Response(200, "text/html; charset=utf-8", "<h1>OK</h1>"),
                "/missing", () -> {
                    missingCalls.incrementAndGet();
                    return new Response(404, "text/html", "nope");
                },
                "/data.json", () -> new Response(200, "application/json", "{}"),
                "/down", () -> new Response(500, "text/html", "down")));
        HttpPageFetcher fetcher = fastFetcher();

        PageFetcher.FetchResult flaky = fetcher.fetch(base + "/flaky");
        assertTrue(flaky.ok());
        assertEquals(2, flaky.attempts());
        assertEquals("<h1>OK</h1>", flaky.body());

        PageFetcher.FetchResult missing = fetcher.fetch(base + "/missing");
        assertFalse(missing.ok());
        assertEquals(404, missing.status());
        assertEquals(1, missingCalls.get());

        assertTrue(fetcher.fetch(base + "/data.json").error().startsWith("not an HTML page"));
        PageFetcher.FetchResult down = fetcher.fetch(base + "/down");
        assertEquals("HTTP 500 after 3 attempt(s)", down.error());
        assertEquals("URL has no host", fetcher.fetch("file:///etc/passwd").error());
        assertEquals("malformed URL", fetcher.fetch("http://bad host/").error());
    }

    @Test
    void fetcherFollowsRedirectsAndNeverSavesTheRedirectPage() throws Exception {
        String base = serve(Map.of(
                "/old", () -> Response.redirect("/new"),
                "/new", () -> new Response(200, "text/html", "<h1>Program</h1>"),
                "/loop", () -> Response.redirect("/loop"),
                "/nowhere", () -> new Response(302, "text/html", "moved", null),
                "/ftp", () -> Response.redirect("ftp://files.example/program")));
        HttpPageFetcher fetcher = fastFetcher();

        PageFetcher.FetchResult moved = fetcher.fetch(base + "/old");
        assertTrue(moved.ok(), moved.error());
        assertEquals("<h1>Program</h1>", moved.body());
        assertEquals(base + "/new", moved.finalUrl());
        assertEquals(1, moved.attempts());

        assertEquals("more than 5 redirects", fetcher.fetch(base + "/loop").error());
        assertFalse(fetcher.fetch(base + "/nowhere").ok());
        assertTrue(fetcher.fetch(base + "/ftp").error().contains("without a usable Location"));
    }

    @Test
    void redirectsStayOnHttpsForTheSameHost() {
        URI page = URI.create("https://www.ualberta.ca/en/graduate-programs/a.html");
        assertEquals("https://www.ualberta.ca/en/graduate-programs/b.html",
                HttpPageFetcher.redirectTarget(page, "http://www.ualberta.ca/en/graduate-programs/b.html").toString());
        assertEquals("https://www.ualberta.ca/en/c.html", HttpPageFetcher.redirectTarget(page, "../c.html").toString());
        assertEquals("http://other.example/x", HttpPageFetcher.redirectTarget(page, "http://other.example/x").toString());
        assertNull(HttpPageFetcher.redirectTarget(page, ""));
        assertNull(HttpPageFetcher.redirectTarget(page, "mailto:grad@ualberta.ca"));
    }

    // ---------------------------------------------------------------- CSV safety

    private static Program program(String name, String url, String id) {
        Program program = new Program("", name, "Faculty", url);
        program.setDetail(Columns.PROGRAM_ID, id);
        return program;
    }

    @Test
    void csvRoundTripsAndNeverReplacesAFileWithNothing(@TempDir Path dir) throws Exception {
        Path csv = dir.resolve("test_programs.csv");
        Program tricky = program("Data, \"Science\"\nand more", "https://u.example/a", "UT0000000001");
        CsvWriter.save(List.of(tricky, program("Plain", "https://u.example/b", "UT0000000002")), csv);
        List<Program> loaded = CatalogLoader.load(csv);
        assertEquals(2, loaded.size());
        assertEquals("Data, \"Science\"\nand more", loaded.get(0).getName());
        assertEquals("UT0000000002", loaded.get(1).getId());

        IOException refused = assertThrows(IOException.class, () -> CsvWriter.save(List.of(), csv));
        assertTrue(refused.getMessage().contains("previous file is kept"));
        assertEquals(2, CsvWriter.rowCount(csv));
        try (var files = Files.list(dir)) {
            assertEquals(1, files.count(), "no temporary file is left behind");
        }
    }

    @Test
    void catalogLoaderExplainsBadFiles(@TempDir Path dir) throws Exception {
        assertTrue(assertThrows(IOException.class, () -> CatalogLoader.load(dir.resolve("none.csv")))
                .getMessage().contains("not found"));
        Path noName = dir.resolve("bad.csv");
        Files.writeString(noName, "Title,URL\nX,https://u.example\n");
        assertTrue(assertThrows(IOException.class, () -> CatalogLoader.load(noName)).getMessage().contains("Program Name"));
    }

    @Test
    void driverPathComesOnlyFromConfiguration() {
        assertEquals("/opt/a", DriverConfig.resolveValue(" /opt/a ", "/opt/b", "/opt/c"));
        assertEquals("/opt/b", DriverConfig.resolveValue("", "/opt/b", "/opt/c"));
        assertEquals("/opt/c", DriverConfig.resolveValue(null, null, "/opt/c"));
        assertNull(DriverConfig.resolveValue(null, " ", null));
    }

    @Test
    void withoutADriverPathChromeMeansSeleniumManagerAndNoChromeMeansTheHttpFallback() {
        assertEquals("/opt/a", DriverConfig.resolveValue("/opt/a", null, null, true), "an explicit path still wins");
        assertEquals(DriverConfig.SELENIUM_MANAGER, DriverConfig.resolveValue(null, "", null, true));
        assertTrue(DriverConfig.usesSeleniumManager(DriverConfig.resolveValue(null, null, null, true)));
        assertNull(DriverConfig.resolveValue(null, null, null, false), "no Chrome: UBC keeps the HTTP listing crawl");
        assertFalse(DriverConfig.usesSeleniumManager("/opt/a"));
    }

    // ---------------------------------------------------------------- per-university pipeline

    @Test
    void pipelineDiscoversMergesSavesAndSnapshotsWithoutLosingCachedRows(@TempDir Path dir) throws Exception {
        UniversitySource windsor = SourceRegistry.byId("windsor");
        Path data = dir.resolve("data");
        Path pages = data.resolve("pages");
        Files.createDirectories(data);
        Program cached = program("Master of Glaciology", "https://www.uwindsor.ca/graduate-studies/101/glaciology", "UW0000000001");
        CsvWriter.save(List.of(cached), data.resolve(windsor.csvFileName()));

        String detail = "<html><head><title>Master of Ice Science | University of Windsor</title>"
                + "<meta name=\"description\" content=\"Study frozen things.\"></head><body><h1>Master of Ice Science</h1>"
                + "<p>Applications are due 1 February 2027.</p></body></html>";
        FakeFetcher site = new FakeFetcher()
                .page(windsor.listingUrl(), links("/graduate-studies/101/glaciology", "/graduate-studies/102/ice-science",
                        "/graduate-studies/103/apply", "/news/1"))
                .page("https://www.uwindsor.ca/graduate-studies/101/glaciology", "<h1>Master of Glaciology</h1><p>Glaciers.</p>")
                .page("https://www.uwindsor.ca/graduate-studies/102/ice-science", detail);
        List<String> log = new ArrayList<>();
        CrawlReport report = CrawlPipeline.run(windsor,
                new CrawlContext(data, pages, site, true, 20, 0, new AtomicBoolean(false), log::add));

        List<Program> saved = CatalogLoader.load(data.resolve(windsor.csvFileName()));
        assertEquals(List.of("Master of Glaciology", "Master of Ice Science"), saved.stream().map(Program::getName).toList());
        assertEquals("UW0000000001", saved.get(0).getId());
        assertTrue(saved.get(1).getId().matches("UW[0-9A-F]{10}"));
        assertEquals(2, report.pagesSaved());
        assertFalse(site.requested.contains("https://www.uwindsor.ca/graduate-studies/103/apply"));

        HtmlParser.ParsedPage snapshot = HtmlParser.read(PageStore.pagePath(pages, "windsor", saved.get(1).getId()));
        assertEquals("https://www.uwindsor.ca/graduate-studies/102/ice-science", snapshot.url());
        assertTrue(snapshot.text().contains("1 February 2027"));
        assertFalse(log.isEmpty());

        CrawlStatusStore.record(data, "windsor", report);
        CrawlStatusStore.Entry entry = CrawlStatusStore.load(data).get("windsor");
        assertEquals(2, entry.pagesSaved());
        assertEquals(2, entry.programs());
        assertEquals(CrawlReport.METHOD_HTTP, entry.method(), "the method of the last run is kept with it");

        CrawlReport selenium = new CrawlReport("UBC");
        selenium.method(CrawlReport.METHOD_SELENIUM);
        selenium.fetched(1);
        selenium.pageSaved();
        CrawlStatusStore.record(data, "ubc", selenium);
        assertEquals("selenium", CrawlStatusStore.load(data).get("ubc").method());
        assertTrue(selenium.summary().startsWith("UBC: 1 page fetched, 1 saved"), selenium.summary());
        assertEquals("Selenium (Chrome, faculty and degree filters)", CrawlReport.describeMethod("selenium"));
        assertEquals("not recorded", CrawlReport.describeMethod(""));
    }

    @Test
    void failedPageKeepsItsPreviousSnapshot(@TempDir Path dir) throws Exception {
        UniversitySource windsor = SourceRegistry.byId("windsor");
        Path data = dir.resolve("data");
        Path pages = data.resolve("pages");
        Program cached = program("Master of Glaciology", "https://www.uwindsor.ca/graduate-studies/101/glaciology", "UW0000000001");
        CsvWriter.save(List.of(cached), data.resolve(windsor.csvFileName()));
        PageStore.save(pages, "windsor", "UW0000000001", cached.getUrl(), "<h1>Old copy</h1><p>Still useful.</p>");

        CrawlReport report = CrawlPipeline.run(windsor,
                new CrawlContext(data, pages, new FakeFetcher(), false, 20, 0, null, null));
        assertEquals(0, report.pagesSaved());
        assertEquals(1, report.failures().size());
        assertTrue(HtmlParser.read(PageStore.pagePath(pages, "windsor", "UW0000000001")).text().contains("Still useful."));
        assertEquals(1, CsvWriter.rowCount(data.resolve(windsor.csvFileName())));
    }

    @Test
    void crawlStatusSkipsDamagedLines(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve(CrawlStatusStore.FILE),
                "# header\nubc\t2026-11-01T00:00:00Z\t5\t61\t0\tok\nbroken\nmcgill\tx\tnot\t1\t0\tbad\n");
        Map<String, CrawlStatusStore.Entry> entries = CrawlStatusStore.load(dir);
        assertEquals(1, entries.size());
        assertEquals(61, entries.get("ubc").programs());
        assertEquals("", entries.get("ubc").method(), "lines from before the method column still load");
    }

    @Test
    void mergeKeepsCachedRowsAndAddsOnlyNewUrls() {
        Program cached = program("Cached", "https://u.example/a/", "A");
        Program same = program("Discovered again", "https://U.example/a", "B");
        Program fresh = program("New", "https://u.example/b", "C");
        List<Program> merged = CrawlPipeline.merge(List.of(cached), java.util.Arrays.asList(same, fresh, null));
        assertEquals(List.of("Cached", "New"), merged.stream().map(Program::getName).toList());
    }
}
