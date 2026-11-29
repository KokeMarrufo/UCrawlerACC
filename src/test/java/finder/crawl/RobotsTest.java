package finder.crawl;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** robots.txt: parsing, the per-host cache, and the crawler never queueing a disallowed URL. */
class RobotsTest {

    @Test
    void longestMatchingRuleWinsAndAllowWinsATie() {
        RobotsTxt robots = RobotsTxt.parse("""
                User-agent: *
                Disallow: /facilities/
                Allow: /facilities/index.html
                Disallow: /p
                Allow: /p
                Disallow: /*.pdf$
                Disallow: /gradapplicants/programs?*   # listing filters
                """);
        assertFalse(robots.allows("https://u.example/facilities/rooms.html"));
        assertTrue(robots.allows("https://u.example/facilities/index.html"));
        assertTrue(robots.allows("https://u.example/programs"), "Allow /p and Disallow /p tie: allow");
        assertFalse(robots.allows("https://u.example/files/handbook.pdf"));
        assertTrue(robots.allows("https://u.example/files/handbook.pdf?v=2"), "$ anchors the end");
        assertFalse(robots.allows("https://u.example/gradapplicants/programs?field=12"));
        assertTrue(robots.allows("https://u.example/gradapplicants/programs/computer-science"));
        assertTrue(robots.allows("https://u.example/robots.txt"));
    }

    @Test
    void aGroupNamingUsBeatsTheWildcardGroup() {
        String body = """
                User-agent: *
                Disallow: /

                User-agent: comp8547-gradfinder
                Disallow: /private/
                """;
        RobotsTxt us = RobotsTxt.parse(body);
        assertTrue(us.allows("https://u.example/programs"));
        assertFalse(us.allows("https://u.example/private/x"));
        assertFalse(RobotsTxt.parse(body, "OtherBot").allows("https://u.example/programs"));
    }

    @Test
    void agentLinesSeparatedByCrawlDelayShareTheirRules() {
        RobotsTxt robots = RobotsTxt.parse("""
                User-agent: Elastic-Crawler
                Crawl-delay: 0

                User-agent: *
                Crawl-delay: 5

                User-agent: archive.org_bot
                Disallow: /study/*
                """);
        assertFalse(robots.allows("https://www.mcgill.ca/study/2025-2026/"));
        assertEquals(5000, robots.crawlDelayMillis());
        assertEquals(RobotsTxt.MAX_CRAWL_DELAY_SECONDS * 1000L,
                RobotsTxt.parse("User-agent: *\nCrawl-delay: 120\n").crawlDelayMillis(), "capped");
    }

    @Test
    void junkLinesAreIgnored() {
        RobotsTxt robots = RobotsTxt.parse("<html>not robots</html>\nDisallow: /before-any-agent\n\u0000\nUser-agent *\n");
        assertTrue(robots.allows("https://u.example/before-any-agent"));
        assertEquals(0, robots.ruleCount());
        assertTrue(RobotsTxt.parse(null).allows("https://u.example/"));
    }

    @Test
    void cacheFetchesEachHostOnceAndReadsStatusLikeRfc9309() throws Exception {
        Map<String, PageFetcher.FetchResult> answers = new HashMap<>();
        answers.put("https://a.example/robots.txt", PageFetcher.FetchResult.ok("", null, 200, "User-agent: *\nDisallow: /x\n", 1));
        answers.put("https://none.example/robots.txt", PageFetcher.FetchResult.failed("", 404, "HTTP 404", 1));
        answers.put("https://down.example/robots.txt", PageFetcher.FetchResult.failed("", 503, "HTTP 503 after 3 attempt(s)", 3));
        answers.put("https://gone.example/robots.txt", PageFetcher.FetchResult.failed("", 0, "network error", 3));
        List<String> loads = new ArrayList<>();
        RobotsCache cache = new RobotsCache(url -> {
            loads.add(url);
            return answers.get(url);
        });
        assertFalse(cache.forUrl("https://a.example/x/1").allows("https://a.example/x/1"));
        assertTrue(cache.forUrl("https://A.example/y").allows("https://a.example/y"));
        assertTrue(cache.forUrl("https://none.example/anything").allows("https://none.example/anything"));
        assertFalse(cache.forUrl("https://down.example/p").allows("https://down.example/p"));
        assertNotNull(cache.forUrl("https://gone.example/p").blockedReason());
        assertEquals(List.of("https://a.example/robots.txt", "https://none.example/robots.txt",
                "https://down.example/robots.txt", "https://gone.example/robots.txt"), loads);
        assertEquals(4, cache.hostsFetched());
    }

    @Test
    void crawlerNeverQueuesADisallowedUrl() {
        RobotsTxt rules = RobotsTxt.parse("User-agent: *\nDisallow: /programs/secret\n");
        CrawlerTest.FakeFetcher site = new CrawlerTest.FakeFetcher() {
            @Override
            public RobotsTxt robots(String url) {
                return rules;
            }
        }
                .page("https://u.example/programs", "<a href=\"/programs/a\">a</a><a href=\"/programs/secret\">s</a>")
                .page("https://u.example/programs/a", "<h1>A</h1>")
                .page("https://u.example/programs/secret", "<h1>S</h1>");
        CrawlReport report = new WebCrawler(site).crawl(new WebCrawler.Config("t", List.of("https://u.example/programs"),
                null, null, 2, 10, 0, null), page -> { });
        assertEquals(List.of("https://u.example/programs", "https://u.example/programs/a"), site.requested);
        assertEquals(1, report.robotsBlocked());
        assertTrue(report.failures().isEmpty(), "a polite skip is not a failure");
        assertTrue(report.summary().contains("1 skipped by robots.txt"));
    }

    // ---------------------------------------------------------------- over HTTP

    private HttpServer server;

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void httpFetcherReadsRobotsOnceWithAnHonestUserAgent() throws Exception {
        AtomicInteger robotsCalls = new AtomicInteger();
        List<String> agents = new CopyOnWriteArrayList<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            agents.add(exchange.getRequestHeaders().getFirst("User-Agent"));
            String path = exchange.getRequestURI().getPath();
            String body;
            String type = "text/html";
            if (path.equals("/robots.txt")) {
                robotsCalls.incrementAndGet();
                body = "User-agent: *\nDisallow: /private\n";
                type = "text/plain";
            } else {
                body = "<a href=\"/open\">o</a><a href=\"/private\">p</a>";
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", type);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        HttpPageFetcher fetcher = new HttpPageFetcher(Duration.ofSeconds(2), Duration.ofSeconds(4), 1, 0);
        CrawlReport report = new WebCrawler(fetcher).crawl(new WebCrawler.Config("t", List.of(base + "/start"),
                null, null, 2, 10, 0, null), page -> { });

        assertEquals(1, robotsCalls.get(), "fetched once per host");
        assertEquals(1, report.robotsBlocked());
        assertEquals(2, report.fetched(), "/start and /open, never /private");
        assertTrue(agents.stream().allMatch(agent -> agent.contains("COMP8547-GradFinder/1.0")), agents.toString());
        assertFalse(fetcher.fetch(base + "/robots.txt").ok(), "page fetches still accept only HTML");
    }
}
