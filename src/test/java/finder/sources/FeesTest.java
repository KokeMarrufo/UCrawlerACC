package finder.sources;

import finder.crawl.CatalogLoader;
import finder.crawl.Columns;
import finder.crawl.CsvWriter;
import finder.crawl.Program;
import finder.regex.FieldValidator;
import finder.sources.alberta.AlbertaFeeSchedule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Alberta fee schedule and the money helper it uses, on pages built like the real ones.
 * No network, no browser.
 */
class FeesTest {

    private static Program program(String name, String url, String type, String degree) {
        Program p = new Program(name, name, "", url);
        p.setDetail(Columns.PROGRAM_TYPE, type);
        p.setDetail(Columns.DEGREE, degree);
        return p;
    }

    // ---------------------------------------------------------------- helpers

    @Test
    void moneyIsWrittenInTheFormatTheDataCheckAccepts() {
        assertEquals("$4,317.48", ScrapeText.money("$4317.48"));
        assertEquals("$10,600.00", ScrapeText.money("$ 10600.00"));
        assertEquals("$2,158.74", ScrapeText.money("$2 158.74"));
        assertEquals("$779.40", ScrapeText.money("779.4"));
        assertEquals("", ScrapeText.money("N/A"));
        for (String value : List.of("$4,317.48", "$10,600.00", "$779.40")) {
            assertTrue(FieldValidator.validTuition(value), value);
        }
    }

    // ---------------------------------------------------------------- Alberta

    private static final String ALBERTA_INTERNATIONAL = """
            <h2>Instructional Fees for International Students</h2>
            <h3>For international students admitted in Fall 2026 until Summer 2027:</h3>
            <h2>(1) Thesis-Based Programs with Standard Fees</h2><table>
            <tr><td>Full-Time Yearly Program Fee (*9 per term in Fall/Winter)</td><td>$10,518.72</td></tr>
            <tr><td>• Fall Term (1/3 of total program fee)</td><td>$3506.24</td></tr></table>
            <h2>(2) Course-Based Programs with Standard Fees</h2><table>
            <tr><td>Cost Per Credit</td><td>$826.36</td></tr></table>
            <h3>For international students admitted in Fall 2025 until Summer 2026:</h3>
            <h2>(1) Thesis-Based Programs with Standard Fees</h2><table>
            <tr><td>Full-Time Yearly Program Fee</td><td>$10,518.72</td></tr></table>
            <h2>(2) Course-Based Programs with Standard Fees</h2><table><tr><td>Cost Per Credit</td><td>$751.24</td></tr></table>
            <h3>For international students admitted prior to Fall 2020:</h3>
            <h2>(2) Course-Based Programs with Standard Fees</h2><table><tr><td>Cost Per Credit</td><td>$500.00</td></tr></table>
            <h3>For visiting international students admitted into Research 900:</h3><table><tr><td>Fall</td></tr></table>""";

    private static final String ALBERTA_DOMESTIC = """
            <h3>For Domestic students admitted prior to Fall 2020 into:</h3>
            <h2>(1) Thesis-Based Programs with Standard Fees</h2><table>
            <tr><td>Full-Time Yearly Program Fee</td><td>$4317.48</td></tr></table>
            <h3>For Domestic students admitted in Fall 2020 and beyond into:</h3>
            <h2>(1) Thesis-Based Programs with Standard Fees</h2><table>
            <tr><td>Full-Time Yearly Program Fee</td><td>$5022.12</td></tr></table>
            <h2>(2) Course-Based Programs with Standard Fees</h2><table><tr><td>Cost Per Credit</td><td>$285.20</td></tr></table>""";

    @Test
    void albertaUsesTheNewestCohortsStandardRates() {
        AlbertaFeeSchedule.Rates international = AlbertaFeeSchedule.parse(ALBERTA_INTERNATIONAL);
        assertEquals("$10,518.72", international.thesisPerYear());
        assertEquals("$826.36", international.coursePerCredit(), "Fall 2026 admits, not the Fall 2025 rate");
        AlbertaFeeSchedule.Rates domestic = AlbertaFeeSchedule.parse(ALBERTA_DOMESTIC);
        assertEquals("$5,022.12", domestic.thesisPerYear(), "the 2020-and-beyond section, not 'prior to Fall 2020'");
        assertEquals("$285.20", domestic.coursePerCredit());
        assertTrue(AlbertaFeeSchedule.parse(null).isEmpty());
    }

    @Test
    void albertaGivesEachProgramTypeItsRateAndNeverOverwrites() {
        AlbertaFeeSchedule.Rates domestic = AlbertaFeeSchedule.parse(ALBERTA_DOMESTIC);
        AlbertaFeeSchedule.Rates international = AlbertaFeeSchedule.parse(ALBERTA_INTERNATIONAL);
        Program thesis = program("MSc Physics", "u1", "Thesis Based", "Master of Science");
        Program both = program("MSc Agriculture", "u2", "Course Based, Thesis Based", "Master of Science");
        Program course = program("Master of Accounting", "u3", "Course Based", "Master of Accounting");
        course.setDetail(Columns.TUITION_CREDIT_DOMESTIC, "$999.00");

        assertEquals(2, AlbertaFeeSchedule.apply(thesis, domestic, international));
        assertEquals("$5,022.12", thesis.getDetail(Columns.TUITION_YEAR_DOMESTIC));
        assertEquals("", thesis.getDetail(Columns.TUITION_CREDIT_DOMESTIC));
        assertEquals(4, AlbertaFeeSchedule.apply(both, domestic, international));
        assertEquals(1, AlbertaFeeSchedule.apply(course, domestic, international));
        assertEquals("$999.00", course.getDetail(Columns.TUITION_CREDIT_DOMESTIC), "a value already in the catalog stays");
        assertEquals("$826.36", course.getDetail(Columns.TUITION_CREDIT_INTERNATIONAL));
    }

    @Test
    void aRefreshWithoutDiscoveryAlsoFillsAlbertaTuitionAndSavesIt(@TempDir Path dir) throws Exception {
        Program thesis = program("Master of Education in Elementary Education",
                "https://www.ualberta.ca/en/graduate-programs/master-of-education-elementary-education.html",
                "Course Based or Thesis Based", "Master of Education");
        thesis.setDetail(Columns.PROGRAM_ID, "UAAAC6C3CB91");
        CsvWriter.save(List.of(thesis), dir.resolve("alberta_programs.csv"));
        ScrapersTest.FakeSite site = new ScrapersTest.FakeSite()
                .page(AlbertaFeeSchedule.DOMESTIC_URL, ALBERTA_DOMESTIC)
                .page(AlbertaFeeSchedule.INTERNATIONAL_URL, ALBERTA_INTERNATIONAL);

        CrawlPipeline.run(SourceRegistry.byId("alberta"),
                new CrawlContext(dir, dir.resolve("pages"), site, false, 5, 0, null, null));

        Program saved = CatalogLoader.load(dir.resolve("alberta_programs.csv")).get(0);
        assertEquals("$5,022.12", saved.getDetail(Columns.TUITION_YEAR_DOMESTIC));
        assertEquals("$10,518.72", saved.getDetail(Columns.TUITION_YEAR_INTERNATIONAL));
        assertEquals("$285.20", saved.getDetail(Columns.TUITION_CREDIT_DOMESTIC));
    }

    @Test
    void tuitionUsesAProgramTypeTheRefreshedPageJustFilledIn(@TempDir Path dir) throws Exception {
        String url = "https://www.ualberta.ca/en/graduate-programs/master-of-science-physics.html";
        Program untyped = program("Master of Science in Physics", url, "", "Master of Science");
        untyped.setDetail(Columns.PROGRAM_ID, "UA0000000001");
        CsvWriter.save(List.of(untyped), dir.resolve("alberta_programs.csv"));
        ScrapersTest.FakeSite site = new ScrapersTest.FakeSite()
                .page(url, "<html><body><h1>Master of Science in Physics</h1><div class=\"card-text\">"
                        + "<p> <dt>Program Type:</dt> Thesis Based </p></div></body></html>")
                .page(AlbertaFeeSchedule.DOMESTIC_URL, ALBERTA_DOMESTIC)
                .page(AlbertaFeeSchedule.INTERNATIONAL_URL, ALBERTA_INTERNATIONAL);

        CrawlPipeline.run(SourceRegistry.byId("alberta"),
                new CrawlContext(dir, dir.resolve("pages"), site, false, 5, 0, null, null));

        Program saved = CatalogLoader.load(dir.resolve("alberta_programs.csv")).get(0);
        assertEquals("Thesis Based", saved.getDetail(Columns.PROGRAM_TYPE), "filled by the page refresh");
        assertEquals("$5,022.12", saved.getDetail(Columns.TUITION_YEAR_DOMESTIC), "fees applied after the refresh, same run");
        assertEquals("$10,518.72", saved.getDetail(Columns.TUITION_YEAR_INTERNATIONAL));
    }
}
