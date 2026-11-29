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
