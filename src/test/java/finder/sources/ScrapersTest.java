package finder.sources;

import finder.crawl.CatalogLoader;
import finder.crawl.Columns;
import finder.crawl.CrawlReport;
import finder.crawl.CsvWriter;
import finder.crawl.PageFetcher;
import finder.crawl.Program;
import finder.crawl.RobotsTxt;
import finder.sources.alberta.AlbertaSeleniumCrawler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The per-university crawlers and detail scrapers, on small pages built like the real ones
 * (same tags, classes and wording, fewer rows). Nothing here touches the network or a browser.
 */
class ScrapersTest {

    /** In-memory site: URL to body; anything else fails like a 404. Records every request. */
    static final class FakeSite implements PageFetcher {
        final Map<String, String> pages = new HashMap<>();
        final List<String> requested = new ArrayList<>();
        RobotsTxt robots = RobotsTxt.allowAll();

        FakeSite page(String url, String body) {
            pages.put(url, body);
            return this;
        }

        @Override
        public FetchResult fetch(String url) {
            requested.add(url);
            String body = pages.get(url);
            return body == null ? FetchResult.failed(url, 404, "HTTP 404", 1) : FetchResult.ok(url, url, 200, body, 1);
        }

        @Override
        public RobotsTxt robots(String url) {
            return robots;
        }
    }


    private static CrawlContext context(Path dir, PageFetcher fetcher) {
        return new CrawlContext(dir, dir.resolve("pages"), fetcher, true, 5, 0, null, null);
    }

    // ---------------------------------------------------------------- Alberta

    private static final String ALBERTA_PAGE = """
            <html><body><h1 class="display-3 banner-subtitle-text">Master of Accounting (Business)</h1>
            <h3>Why study this program?</h3><p>The Faculty of Business offers programs leading to the degree of Master of Accounting.</p>
            <div class="col side-title">ADDITIONAL INFORMATION</div><div class="card-text">
            <p> <dt>Faculty:</dt> Alberta School of Business </p> <p> <dt>Delivery Mode:</dt> On Campus </p>
            <p> <dt>Program Type:</dt> Course Based </p> <p> <dt>Degree Level:</dt> Master's </p></div>
            <div class="accordion-item"><h2 class="accordion-header"><button>Admission</button></h2>
            <p>A minimum grade point average (GPA) of 3.0 on the last 60 units. TOEFL iBT 93 or IELTS 6.5.</p></div>
            <div class="accordion-item"><h2>Length of Program</h2><p>The maximum time to complete the course-based
            MAcc program as set by the Faculty of Graduate &amp; Postdoctoral Studies is six years.</p></div></body></html>""";

    @Test
    void albertaScraperReadsTheInformationBoxLengthGpaAndEnglish() {
        UniversitySource alberta = SourceRegistry.byId("alberta");
        Program p = alberta.extractProgram("https://www.ualberta.ca/en/graduate-programs/master-of-accounting-business.html", ALBERTA_PAGE);
        assertEquals("Master of Accounting (Business)", p.getName());
        assertEquals("Alberta School of Business", p.getFaculty());
        assertEquals("On Campus", p.getDetail(Columns.MODE_OF_DELIVERY));
        assertEquals("Course Based", p.getDetail(Columns.PROGRAM_TYPE));
        assertEquals("Master's", p.getDetail(Columns.DEGREE));
        assertEquals("6 years", p.getDetail(Columns.MAX_TIME), "number words become digits");
        assertEquals("3.0 GPA", p.getDetail(Columns.ADMISSION_AVERAGE));
        assertEquals("TOEFL 93; IELTS 6.5", p.getDetail(Columns.ENGLISH_REQUIREMENT));
        assertTrue(p.getDetail(Columns.DESCRIPTION).startsWith("The Faculty of Business offers"));
        assertNull(alberta.extractProgram("u", "<html><body></body></html>"));
    }

    @Test
    void albertaProgramListedUnderTwoTypesKeepsBothAndGetsBothRates() {
        // The listing found it under Thesis Based; its page only says Course Based
        Program p = new Program("Accounting", "Master of Accounting", "", "https://www.ualberta.ca/x.html");
        p.setDetail(Columns.PROGRAM_TYPE, "Thesis Based");
        finder.sources.alberta.AlbertaDetailScraper.scrape(p.getUrl(), ALBERTA_PAGE, p, SourceRegistry.byId("alberta"));
        assertEquals("Course Based or Thesis Based", p.getDetail(Columns.PROGRAM_TYPE), "merged, not replaced");

        finder.sources.alberta.AlbertaFeeSchedule.Rates rates =
                new finder.sources.alberta.AlbertaFeeSchedule.Rates("2026", "$5,022.12", "$432.85");
        assertEquals(4, finder.sources.alberta.AlbertaFeeSchedule.apply(p, rates, rates));
        assertEquals("$5,022.12", p.getDetail(Columns.TUITION_YEAR_DOMESTIC));
        assertEquals("$432.85", p.getDetail(Columns.TUITION_CREDIT_DOMESTIC));

        Program again = new Program("Accounting", "Master of Accounting", "", "https://www.ualberta.ca/x.html");
        again.setDetail(Columns.PROGRAM_TYPE, "Course Based or Thesis Based");
        finder.sources.alberta.AlbertaDetailScraper.scrape(again.getUrl(), ALBERTA_PAGE, again, SourceRegistry.byId("alberta"));
        assertEquals("Course Based or Thesis Based", again.getDetail(Columns.PROGRAM_TYPE), "each type kept once");
    }

    @Test
    void albertaCardTypeIsReadAfterAnyDash() {
        assertEquals("Course Based", AlbertaSeleniumCrawler.programType("Master of Accounting – Course Based"), "en dash");
        assertEquals("Thesis Based", AlbertaSeleniumCrawler.programType("Master of Science — Thesis Based"), "em dash");
        assertEquals("Practicum Based", AlbertaSeleniumCrawler.programType("Master of Nursing - Practicum Based"), "spaced hyphen");
        assertEquals("Course-Based", AlbertaSeleniumCrawler.programType("Master of Arts – Course-Based"), "hyphen inside the type");
        assertEquals("", AlbertaSeleniumCrawler.programType("Master of Arts"), "no dash: no type, not the credential");
        assertEquals("", AlbertaSeleniumCrawler.programType(null));
    }

    @Test
    void aPlainRefreshFillsTheAdmissionFactsFromThePageWithoutOverwriting(@TempDir Path dir) throws Exception {
        String url = "https://www.ualberta.ca/en/graduate-programs/master-of-accounting-business.html";
        Program cached = new Program("Accounting", "Master of Accounting", "Alberta School of Business", url);
        cached.setDetail(Columns.PROGRAM_ID, "UA5A7FD56818");
        cached.setDetail(Columns.PROGRAM_TYPE, "Course Based");
        cached.setDetail(Columns.MODE_OF_DELIVERY, "Online");
        CsvWriter.save(List.of(cached), dir.resolve("alberta_programs.csv"));

        // discover = false: a refresh, no browser
        CrawlPipeline.run(SourceRegistry.byId("alberta"),
                new CrawlContext(dir, dir.resolve("pages"), new FakeSite().page(url, ALBERTA_PAGE), false, 5, 0, null, null));

        Program saved = CatalogLoader.load(dir.resolve("alberta_programs.csv")).getFirst();
        assertEquals("6 years", saved.getDetail(Columns.MAX_TIME));
        assertEquals("3.0 GPA", saved.getDetail(Columns.ADMISSION_AVERAGE));
        assertEquals("TOEFL 93; IELTS 6.5", saved.getDetail(Columns.ENGLISH_REQUIREMENT));
        assertEquals("Online", saved.getDetail(Columns.MODE_OF_DELIVERY), "a cached value is never overwritten");
        assertEquals("Master of Accounting", saved.getName());
    }

    @Test
    void albertaWithoutABrowserRefreshesKnownPagesAndSaysWhy(@TempDir Path dir) {
        String previous = System.getProperty("finder.seleniumManager");
        System.setProperty("finder.seleniumManager", "false");
        try {
            org.junit.jupiter.api.Assumptions.assumeTrue(finder.crawl.DriverConfig.resolve() == null,
                    "a ChromeDriver path is configured on this machine");
            CrawlReport report = new CrawlReport("Alberta");
            assertTrue(SourceRegistry.byId("alberta").discover(context(dir, new FakeSite()), report).isEmpty());
            assertEquals(CrawlReport.METHOD_HTTP_FALLBACK, report.method());
            assertTrue(report.notes().getFirst().contains("ChromeDriver"));
        } finally {
            if (previous == null) {
                System.clearProperty("finder.seleniumManager");
            } else {
                System.setProperty("finder.seleniumManager", previous);
            }
        }
    }

    // ---------------------------------------------------------------- shared helpers and pipeline

    @Test
    void scrapeTextHelpers() {
        assertEquals("TOEFL 92; IELTS 6.5; Pearson 65",
                ScrapeText.englishTests("Minimum TOEFL: IBT-92 (23 per band). Minimum IELTS: 6.5. Minimum Pearson: 65"));
        assertEquals("", ScrapeText.englishTests("English-language proficiency is required."));
        // Alberta's wording: the score comes before the test name, and a sub-score or the next test follows it
        assertEquals("IELTS 7.0; CAEL 70; PTE 62", ScrapeText.englishTests("an overall band score of 7.0 on IELTS with "
                + "at least 6.0 on each band; a minimum overall score of 70 on the CAEL with at least 60 on each subtest; "
                + "a minimum score of 62 on the PTE Academic a minimum score of 176 on the CAMBRIDGE test, with at least 169"));
        assertEquals("6 years", ScrapeText.digits("six years"));
        assertEquals(List.of(List.of("Intake", "Open"), List.of("FALL", "Sept 15")),
                ScrapeText.rows("<table><tr><th>Intake</th><th>Open</th></tr><tr><td>FALL</td><td>Sept&nbsp;15</td></tr></table>"));
    }

    @Test
    void mergeFindsARedirectedProgramThroughItsSnapshotAndOnlyFillsBlankFields() {
        Program cached = new Program("Chemistry", "Chemistry (Ph.D.)", "Faculty of Science",
                "https://www.mcgill.ca/gradapplicants/programs/chemistry");
        cached.setDetail(Columns.PROGRAM_ID, "MG0000000001");
        cached.setDetail(Columns.DEGREE, "Ph.D.");
        Program scraped = new Program("Chemistry", "Chemistry (Ph.D.)", "Faculty of Science",
                "https://www.mcgill.ca/gradapplicants/program/chemistry-phd");
        scraped.setDetail(Columns.DEGREE, "PhD");
        scraped.setDetail(Columns.INTAKE, "Fall");

        CrawlPipeline.Merge merged = CrawlPipeline.merge(List.of(cached), List.of(scraped),
                Map.of("MG0000000001", "https://www.mcgill.ca/gradapplicants/program/chemistry-phd/"));
        assertEquals(1, merged.programs().size(), "the redirected link is the same program, not a new one");
        assertEquals(1, merged.filledFields());
        assertEquals("Fall", cached.getDetail(Columns.INTAKE));
        assertEquals("Ph.D.", cached.getDetail(Columns.DEGREE), "a value already in the catalog is never overwritten");

        assertEquals(2, CrawlPipeline.merge(List.of(cached), List.of(scraped)).size(),
                "without the snapshot alias the two URLs look like two programs");
    }

    @Test
    void catalogsWrittenBeforeTheNewColumnsStillLoad(@TempDir Path dir) throws Exception {
        Path old = dir.resolve("old.csv");
        Files.writeString(old, """
                "Specialization","Program Name","Faculty","URL","Program ID","Degree"
                "Math","Math (MSc)","Science","https://x.ca/math","UT0000000001","MSc"
                """);
        Program loaded = CatalogLoader.load(old).getFirst();
        assertEquals("MSc", loaded.getDetail(Columns.DEGREE));
        assertEquals("", loaded.getDetail(Columns.ENGLISH_REQUIREMENT));
        Path rewritten = dir.resolve("new.csv");
        CsvWriter.save(List.of(loaded), rewritten);
        assertTrue(Files.readString(rewritten).lines().findFirst().orElse("").contains("\"English Requirement\""));
    }
}
