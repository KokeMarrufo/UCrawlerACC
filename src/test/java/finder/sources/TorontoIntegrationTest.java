package finder.sources;

import finder.crawl.*;
import finder.sources.toronto.*;
import finder.text.HtmlParser;
import finder.universities.Corpus;
import finder.universities.SearchDocument;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class TorontoIntegrationTest {
    @TempDir
    Path dir;
    private final TorontoSource source = new TorontoSource();
    private static final String URL = "https://www.sgs.utoronto.ca/programs/test-program/";

    private Program program(String id, String url) {
        Program p = new Program("Science", "Degree " + id, "Science", url);
        p.setDetail(Columns.PROGRAM_ID, id);
        p.setDetail(Columns.TUITION_DOMESTIC, "$7,600");
        return p;
    }

    private String html() {
        return "<html><head><title>Science</title></head><body><nav>outside menu</nav><main><h1>Science</h1>"
                + "<h2>Program Overview</h2><p>" + "Research in science and engineering. ".repeat(12)
                + "</p><nav>inside menu</nav><script>badscript</script><h2>Admissions</h2><p>Apply here.</p></main></body></html>";
    }

    @Test
    void parserKeepsOverviewAndRemovesNavigation() {
        var page = new TorontoParser().parse(html(), URL);
        assertTrue(page.overview().startsWith("Research"));
        assertFalse(page.overview().contains("Apply here"));
        assertFalse(page.html().contains("menu"));
        assertFalse(page.html().contains("badscript"));
        assertTrue(HtmlParser.parseHtml(page.html()).text().contains("Apply here"));
        String rolePage = html().replace("<main>", "<div role='main'><div>").replace("</main>", "</div></div><p>outside text</p>");
        var role = new TorontoParser().parse(rolePage, URL);
        assertEquals(page.overview(), role.overview());
        assertFalse(role.html().contains("outside text"));
        assertEquals("Science", new TorontoParser().parse(
                html().replace("main>", "article>"), URL).title());
        assertThrows(IllegalArgumentException.class,
                () -> new TorontoParser().parse("<main><h1>Access denied</h1>" + "x".repeat(250) + "</main>", URL));
        assertThrows(IllegalArgumentException.class, () -> new TorontoParser().parse("<html>blank</html>", URL));
    }

    @Test
    void refreshFetchesOneSourceForTwoDegreesAndKeepsCsv() throws Exception {
        List<Program> programs = List.of(program("UTA1", URL), program("UTA2", URL + "#meng"),
                program("UTA3", URL + "other"));
        Path csv = dir.resolve(source.csvFileName());
        source.saveCatalog(programs, csv);
        byte[] before = Files.readAllBytes(csv);
        AtomicInteger calls = new AtomicInteger();
        PageFetcher fetcher = url -> {
            calls.incrementAndGet();
            return PageFetcher.FetchResult.ok(url, url, 200, html(), 1);
        };
        CrawlReport report = CrawlPipeline.run(source,
                new CrawlContext(dir, dir.resolve("pages"), fetcher, false, 1, 0, null, null));
        assertEquals(1, calls.get());
        assertEquals(1, report.pagesSaved());
        assertEquals(3, report.programs());
        assertTrue(Files.exists(dir.resolve("pages/toronto/UTA1.html")));
        assertTrue(Files.exists(dir.resolve("pages/toronto/UTA2.html")));
        assertFalse(Files.exists(dir.resolve("pages/toronto/UTA3.html")));
        assertArrayEquals(before, Files.readAllBytes(csv));
        assertEquals(38, CsvRows.read(csv).get(0).size());
    }

    @Test
    void discoveryMergeKeepsDifferentDegreesOnTheSameSource() throws Exception {
        Program first = program("UTA1", URL), second = program("UTA2", URL + "#meng");
        Program fresh = program("UTA3", URL + "new");
        Program ambiguous = program("TEMP", URL);
        ambiguous.setDetail(Columns.INTAKE, "January");
        Program identified = program("UTA2", URL);
        identified.setDetail(Columns.INTAKE, "September");
        List<Program> merged = CrawlPipeline.merge(List.of(first, second), List.of(ambiguous, identified, fresh));
        assertTrue(first.getDetail(Columns.INTAKE).isBlank());
        assertEquals("September", second.getDetail(Columns.INTAKE));
        assertEquals(List.of(first, second, fresh), merged);
        Path csv = dir.resolve(source.csvFileName());
        source.saveCatalog(merged, csv);
        assertEquals(38, CsvRows.read(csv).get(0).size());
        assertEquals("$7,600", CatalogLoader.load(csv).get(1).getDetail(Columns.TUITION_DOMESTIC));
    }

    @Test
    void failedOrBlockedPagesKeepExistingSnapshot() throws Exception {
        Program p = program("UTA1", URL);
        source.saveCatalog(List.of(p), dir.resolve(source.csvFileName()));
        Path old = PageStore.pagePath(dir.resolve("pages"), "toronto", p.getId());
        PageStore.save(dir.resolve("pages"), "toronto", p.getId(), URL, html());
        byte[] before = Files.readAllBytes(old);
        for (PageFetcher fetcher : List.<PageFetcher>of(
                url -> PageFetcher.FetchResult.failed(url, 503, "Unavailable", 1), url -> PageFetcher.FetchResult
                        .ok(url, url, 200, "<main><h1>Access denied</h1>" + "x".repeat(250) + "</main>", 1))) {
            CrawlReport report = CrawlPipeline.run(source,
                    new CrawlContext(dir, dir.resolve("pages"), fetcher, false, 1, 0, null, null));
            assertEquals(1, report.failures().size());
            assertEquals(0, report.pagesSaved());
            assertArrayEquals(before, Files.readAllBytes(old));
        }
    }

    @Test
    void robotsAndCancellationPreventFetching() {
        AtomicInteger calls = new AtomicInteger();
        PageFetcher fetcher = new PageFetcher() {
            public FetchResult fetch(String url) {
                calls.incrementAndGet();
                return FetchResult.failed(url, 500, "Unexpected", 1);
            }

            public RobotsTxt robots(String url) {
                return RobotsTxt.disallowAll("Blocked");
            }
        };
        CrawlReport report = new CrawlReport("Toronto");
        new TorontoCrawler().refresh(List.of(program("UTA1", URL)),
                new CrawlContext(dir, dir, fetcher, false, 1, 0, null, null), report);
        assertEquals(0, calls.get());
        assertEquals(1, report.robotsBlocked());
        new TorontoCrawler().refresh(List.of(program("UTA1", URL)),
                new CrawlContext(dir, dir, fetcher, false, 1, 0, new AtomicBoolean(true), null),
                new CrawlReport("Toronto"));
        assertEquals(0, calls.get());
    }

    @Test
    void allTorontoRecordsHaveRealSavedTextAndOriginalDates() {
        Corpus corpus = Corpus.load(Path.of("data"));
        assertEquals(157, corpus.programsForUniversity("toronto").size());
        for (Program p : corpus.programsForUniversity("toronto")) {
            assertTrue(corpus.document(p.getId()).savedPage(), p.getId());
        }
        for (String id : List.of("UTEEAB2C2CD9", "UTB247E9D225")) {
            var document = corpus.document(id);
            assertEquals(SearchDocument.TextSource.TEXT_SNAPSHOT, document.source());
            assertTrue(document.fetchedAt().startsWith("2026-10-30T"));
            assertFalse(document.text().contains("Close Search"));
            assertTrue(document.text().length() > 1000);
        }
    }

    @Test
    void wrongSnapshotUrlIsRejected() throws Exception {
        Path file = dir.resolve("text.txt");
        Files.writeString(file, URL + "\nCaptured: 2026-10-30T03:34:07Z\n\n" + "Real text. ".repeat(50));
        assertThrows(IllegalArgumentException.class, () -> new TorontoParser().readSnapshot(file, URL + "wrong"));
    }
}
