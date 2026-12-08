package finder.sources;

import finder.crawl.CatalogLoader;
import finder.crawl.Columns;
import finder.crawl.CrawlReport;
import finder.crawl.Program;
import finder.regex.FieldValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The five university adapters and the importer for the group's combined export. */
class SourcesTest {

    @Test
    void registryHasTheFiveUniversitiesWithDistinctPrefixes() {
        assertEquals(List.of("ubc", "toronto", "alberta", "windsor", "mcgill"),
                SourceRegistry.all().stream().map(UniversitySource::id).toList());
        assertEquals(5, SourceRegistry.all().stream().map(UniversitySource::idPrefix).distinct().count());
        assertEquals("windsor_programs.csv", SourceRegistry.byId("windsor").csvFileName());
        assertNull(SourceRegistry.byId("waterloo"));
        assertNull(SourceRegistry.byId(null));
    }

    @Test
    void programLinkPatternsAcceptProgramPagesOnly() {
        assertTrue(matches("windsor", "https://www.uwindsor.ca/graduate-studies/362/computer-science"));
        assertFalse(matches("windsor", "https://www.uwindsor.ca/news/2026/glaciers"));
        assertTrue(skipped("windsor", "https://www.uwindsor.ca/graduate-studies/351/apply"));
        assertTrue(matches("toronto", "https://www.sgs.utoronto.ca/programs/computer-science"));
        assertFalse(matches("toronto", "https://www.sgs.utoronto.ca/programs/computer-science/apply/now"));
        assertTrue(matches("ubc", "https://www.grad.ubc.ca/prospective-students/graduate-degree-programs/master-of-data-science"));
        assertTrue(matches("alberta", "https://www.ualberta.ca/en/graduate-programs/computing-science.html"));
        assertFalse(matches("alberta", "https://www.ualberta.ca/en/graduate-programs/index.html"));
        assertTrue(matches("mcgill", "https://www.mcgill.ca/gradapplicants/programs/chemistry"));
    }

    private static boolean matches(String id, String url) {
        return SourceRegistry.byId(id).programLinkPattern().matcher(url).find();
    }

    private static boolean skipped(String id, String url) {
        var skip = SourceRegistry.byId(id).skipLinkPattern();
        return skip != null && skip.matcher(url).find();
    }

    @Test
    void javascriptListingsAreFlaggedSoThePlainHttpCrawlIsNotUsedOnThem() {
        assertFalse(SourceRegistry.byId("alberta").listingIsCrawlable());
        CrawlReport report = new CrawlReport("Test");
        UniversitySource plain = new UniversitySource() {
            @Override public String id() { return "test"; }
            @Override public String name() { return "Test"; }
            @Override public String shortName() { return "Test"; }
            @Override public String location() { return ""; }
            @Override public String listingUrl() { return "https://x.ca/"; }
            @Override public java.util.regex.Pattern programLinkPattern() { return java.util.regex.Pattern.compile("x"); }
            @Override public String idPrefix() { return "TS"; }
            @Override public boolean listingIsCrawlable() { return false; }
        };
        assertTrue(plain.discover(new CrawlContext(Path.of("."), Path.of("."), url -> null, true, 5, 0, null, null), report).isEmpty());
        assertTrue(report.notes().get(0).contains("JavaScript"));
    }

    @Test
    void extractProgramReadsTitleDescriptionAndGeneratesAStableId() {
        UniversitySource toronto = SourceRegistry.byId("toronto");
        String html = "<html><head><title>Master of Glaciology (MGlac) | School of Graduate Studies</title>"
                + "<meta name=\"description\" content=\"A course-based master's on ice.\"></head><body>Text</body></html>";
        Program program = toronto.extractProgram("https://www.sgs.utoronto.ca/programs/glaciology", html);
        assertEquals("Master of Glaciology (MGlac)", program.getName());
        assertEquals("toronto", program.getUniversityId());
        assertEquals("A course-based master's on ice.", program.getDetail(Columns.DESCRIPTION));
        assertEquals(program.getId(), toronto.generatedId("https://www.sgs.utoronto.ca/programs/glaciology"));
        assertTrue(FieldValidator.validProgramId(program.getId()));
        assertNull(toronto.extractProgram("https://x", "<html><body></body></html>"));
    }

    @Test
    void generatedIdsAreStablePerKeyAndDifferAcrossKeys() {
        UniversitySource mcgill = SourceRegistry.byId("mcgill");
        String a = mcgill.generatedId("https://www.mcgill.ca/gradapplicants/programs/chemistry");
        assertEquals(a, mcgill.generatedId(" HTTPS://www.mcgill.ca/gradapplicants/programs/chemistry "));
        assertNotEquals(a, mcgill.generatedId("https://www.mcgill.ca/gradapplicants/programs/physics"));
        assertTrue(a.matches("MG[0-9A-F]{10}"));
    }

    @Test
    void combinedExportIsSplitPerUniversityWithUnknownAndDuplicateRowsCounted(@TempDir Path dir) throws Exception {
        Path combined = dir.resolve("combined.csv");
        Files.writeString(combined, String.join("\n",
                "source,Program Name,Program Link,Faculty / Department,Delivery Mode,Excerpt,Program ID",
                "windsor,Applied Computing (MAC),https://www.uwindsor.ca/graduate-studies/1/mac,Computer Science,In person,Learn,",
                "windsor,Applied Computing (MAC),https://www.uwindsor.ca/graduate-studies/1/mac,Computer Science,In person,Learn,",
                "windsor,Computer Science (MSc),https://www.uwindsor.ca/graduate-studies/1/mac,Computer Science,In person,Same page,",
                "mcgill,Chemistry (M.Sc.),https://www.mcgill.ca/gradapplicants/programs/chemistry,Science,,Molecules,",
                "waterloo,Math,https://uwaterloo.ca/math,Math,,,",
                ""));
        CombinedCsvImporter.Result result = CombinedCsvImporter.read(combined);
        assertEquals(1, result.unknownSource());
        assertEquals(1, result.duplicates());
        assertEquals(3, result.total());
        List<Program> windsor = result.bySource().get("windsor");
        assertEquals("Applied Computing", windsor.get(0).getSpecialization());
        assertEquals("MAC", windsor.get(0).getDetail(Columns.DEGREE));
        assertEquals("In person", windsor.get(0).getDetail(Columns.MODE_OF_DELIVERY));
        assertNotEquals(windsor.get(0).getId(), windsor.get(1).getId(), "two programs on one page get different ids");

        Path data = dir.resolve("data");
        Files.createDirectories(data);
        Files.writeString(data.resolve("ubc_programs.csv"), "untouched");
        Map<String, Integer> written = CombinedCsvImporter.write(result, data, Set.of("windsor"));
        assertEquals(Map.of("windsor", 2), written);
        assertEquals(2, CatalogLoader.load(data.resolve("windsor_programs.csv")).size());
        assertFalse(Files.exists(data.resolve("mcgill_programs.csv")));
        assertEquals("untouched", Files.readString(data.resolve("ubc_programs.csv")));
    }

    @Test
    void bundledCombinedExportStillImports() throws Exception {
        CombinedCsvImporter.Result result = CombinedCsvImporter.read(Path.of("data", "import", "combined-programs.csv"));
        assertEquals(Set.of("ubc", "toronto", "alberta", "windsor", "mcgill"), result.bySource().keySet());
        Map<String, Integer> sizes = new HashMap<>();
        result.bySource().forEach((id, programs) -> sizes.put(id, programs.size()));
        for (UniversitySource source : SourceRegistry.all()) {
            int bundled = CatalogLoader.load(Path.of("data", source.csvFileName())).size();
            assertTrue(sizes.get(source.id()) > 0, source.id());
            assertTrue(bundled >= sizes.get(source.id()) || source.id().equals("toronto"),
                    source.id() + ": bundled " + bundled + " vs export " + sizes.get(source.id()));
        }
    }
}
