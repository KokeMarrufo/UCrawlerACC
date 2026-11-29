package finder.text;

import finder.crawl.PageStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** HTML parsing and page snapshots. */
class HtmlParserTest {

    @Test
    void parserReadsVisibleTextAndSourceUrl() throws Exception {
        HtmlParser.ParsedPage page = HtmlParser.read(Path.of("src/test/resources/fixtures/alpha.html"));
        assertEquals("https://example.test/alpha", page.url());
        assertEquals("Alpha", page.title());
        assertTrue(page.text().contains("Alpha studies glaciers and glaciers."));
        assertFalse(page.text().contains("secret"), "script content must not be indexed");
        assertFalse(page.text().contains("color"), "style content must not be indexed");
    }

    @Test
    void missingFileIsAClearError() {
        MissingPageException error = assertThrows(MissingPageException.class,
                () -> HtmlParser.read(Path.of("src/test/resources/fixtures/does-not-exist.html")));
        assertTrue(error.getMessage().toLowerCase().contains("missing page file"));
    }

    @Test
    void titlePrefersTheDocumentTitleBeforeTheSiteName() {
        String html = "<html><head><title>Master of Data Science | UBC Graduate School</title></head>"
                + "<body><h1>The city and the sea</h1></body></html>";
        assertEquals("Master of Data Science", HtmlParser.title(html));
        assertEquals("Heading", HtmlParser.title("<body><h1>Heading</h1></body>"));
    }

    @Test
    void navigationScriptsAndAttributesWithAngleBracketsAreDropped() {
        String html = """
                <html><head><meta name="description" content="Short &amp; sweet"></head><body>
                <nav>Menu Home About</nav>
                <div x-on:keydown.window="if (e.key > 1) { $refs.search.focus(); }">Program text &eacute;t&eacute; &#8211; 2027</div>
                <!-- hidden comment -->
                <footer>Copyright</footer><script>var x = "<p>nope</p>";</script></body></html>""";
        HtmlParser.ParsedPage page = HtmlParser.parseHtml(html);
        assertEquals("Program text été – 2027", page.text().trim());
        assertEquals("Short & sweet", page.description());
    }

    @Test
    void textStartsWhereThePageSaysItsContentStarts() {
        String skipLink = """
                <body><a href="#main-content">Skip to main content</a><header>U of T Home | A-Z Index</header>
                <section><a name="main-content"></a><h1>Public Health Sciences</h1></section></body>""";
        assertEquals("Public Health Sciences", HtmlParser.parseHtml(skipLink).text());

        String mainElement = "<body><div>Site banner</div><main class=\"page\"><p>Program overview</p></main></body>";
        assertEquals("Program overview", HtmlParser.parseHtml(mainElement).text());

        String neither = "<body><div>Site banner</div><p>Program overview</p></body>";
        assertEquals("Site banner Program overview", HtmlParser.parseHtml(neither).text());
    }

    @Test
    void backLinksBreadcrumbsAndRepeatedTitlesAreNotContent() {
        String html = "<html><head><title>Civil and Mineral Engineering | Graduate Calendar</title></head><body><main>"
                + "<p><a href=\"/programs\">Go to programs search</a></p>"
                + "<ol><li><a href=\"/\">Home</a></li><li><a href=\"/p\">Programs</a></li><li>Civil</li></ol>"
                + "<h1>Civil and Mineral Engineering</h1>"
                + "<h3>Civil and Mineral Engineering: Introduction</h3><p>Cities need engineers.</p>"
                + "<h3>Civil and Mineral Engineering: Civil Engineering MASc</h3><p>A research thesis.</p>"
                + "<h2>Overview</h2><h2>Overview</h2><p>Same heading twice in the markup.</p>"
                + "<a href=\"/back\">← Back to all programs</a></main></body></html>";
        String text = HtmlParser.visibleText(html);
        assertEquals("Civil and Mineral Engineering Introduction Cities need engineers. Civil Engineering MASc "
                + "A research thesis. Overview Same heading twice in the markup.", text);
    }

    @Test
    void statisticsSectionsAreDroppedUpToTheNextSectionOfTheSameLevel() {
        String html = "<main><h2>Career Options</h2><p>Graduates become analysts.</p>"
                + "<h2>Enrolment, Duration &amp; Other Stats</h2><p>These statistics show data for the program.</p>"
                + "<h4>ENROLMENT DATA</h4><table><tr><td>Applications</td><td>730</td></tr></table>"
                + "<h4>Disclaimer</h4><p>Admissions data refer to all applications.</p>"
                + "<h2>Related Programs</h2><p>Master of Statistics</p></main>";
        assertEquals("Career Options Graduates become analysts. Related Programs Master of Statistics",
                HtmlParser.visibleText(html));
        assertEquals("<h2>Admission requirements</h2><p>Data science background.</p>",
                HtmlParser.withoutStatisticsSections("<h2>Admission requirements</h2><p>Data science background.</p>"),
                "only statistics sections go");
    }

    @Test
    void nestedDocumentsAndEmptyWrappersAreRemovedFromSnapshots(@TempDir Path dir) throws Exception {
        String inner = "<html><body>".repeat(5) + "<p>Go deeper</p>" + "</body></html>".repeat(5);
        String html = "<html><head><title>Nested</title></head><body><main><div><div></div><span> </span></div>"
                + inner + "<p>" + "Program text. ".repeat(200) + "</p></main></body></html>";
        String compact = PageStore.compact(html, "https://example.test/nested", "2026-11-29T20:00:00Z");
        assertEquals(1, compact.split("<html", -1).length - 1, "one document, not six");
        assertEquals(1, compact.split("<body", -1).length - 1);
        assertFalse(compact.contains("<div></div>"));
        assertTrue(compact.contains("<p>Go deeper</p>"));
        Path file = dir.resolve("nested.html");
        Files.writeString(file, compact.replace("<main>", "<main><div></div>"));
        assertTrue(PageStore.recompact(file));
        assertFalse(PageStore.recompact(file), "recompacting is idempotent");
        assertEquals("https://example.test/nested", HtmlParser.read(file).url());
        assertEquals("2026-11-29T20:00:00Z", HtmlParser.read(file).fetchedAt());
    }

    @Test
    void snippetsDoNotStutter() {
        assertEquals("Civil Engineering offers a thesis.", Snippet.withoutRepeats(
                "Civil Engineering Civil Engineering Civil Engineering offers a thesis."));
        assertEquals("glaciers and glaciers", Snippet.withoutRepeats("glaciers and glaciers"),
                "only back-to-back repeats are collapsed");
        List<Snippet.Part> parts = Snippet.around("Data Science: Data Science: Data Science is a program.",
                java.util.Set.of("data"), 80);
        assertEquals("Data Science is a program.", String.join("", parts.stream().map(Snippet.Part::text).toList()));
    }

    @Test
    void linksAreAbsoluteDeduplicatedAndHttpOnly() {
        String html = """
                <a href="/programs/data-science/">Data</a>
                <a href='programs/health#overview'>Health</a>
                <a href="https://other.example/x">Other</a>
                <a href="/programs/data-science/">Again</a>
                <a href="mailto:grad@example.ca">Mail</a><a href="javascript:void(0)">JS</a><a href="tel:5195551234">Tel</a>""";
        List<String> links = HtmlParser.links(html, "https://www.example.ca/graduate/");
        assertEquals(List.of(
                "https://www.example.ca/programs/data-science/",
                "https://www.example.ca/graduate/programs/health",
                "https://other.example/x"), links);
    }

    @Test
    void snapshotsAreCompactedAndKeepProvenance(@TempDir Path dir) throws Exception {
        String html = """
                <html><head><title>Master of Glaciology | Example U</title><script>tracking()</script>
                <meta name="description" content="Ice and snow."></head>
                <body><header>Site header</header><main><h1>Master of Glaciology</h1>
                <p>Applications are due 15 January 2027. Tuition is $7,500 per year.</p>
                <img src="x.png"><form><input name="q"></form></main></body></html>""";
        PageStore.Saved saved = PageStore.save(dir, "testu", "TU0000000001", "https://example.test/glaciology", html);
        assertEquals(dir.resolve("testu").resolve("TU0000000001.html"), saved.html());
        String stored = Files.readString(saved.html());
        assertFalse(stored.contains("tracking()"));
        assertFalse(stored.contains("<img"));
        assertFalse(stored.contains("<form"));

        HtmlParser.ParsedPage page = HtmlParser.read(saved.html());
        assertEquals("https://example.test/glaciology", page.url());
        assertEquals("Master of Glaciology", page.title());
        assertEquals("Ice and snow.", page.description());
        assertFalse(page.fetchedAt().isBlank());
        assertTrue(page.text().contains("Applications are due 15 January 2027."));
    }

    @Test
    void snapshotIdsCannotEscapeTheFolder() {
        assertFalse(PageStore.sanitize("../../evil").contains("/"));
        Path pages = Path.of("pages", "ubc");
        assertTrue(PageStore.pagePath(Path.of("pages"), "ubc", "../../x").normalize().startsWith(pages));
        assertTrue(PageStore.pagePath(Path.of("pages"), "ubc", "a\\b").normalize().startsWith(pages));
    }
}
