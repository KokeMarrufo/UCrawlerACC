package finder.universities;

import finder.TestData;
import finder.crawl.CsvWriter;
import finder.crawl.PageStore;
import finder.crawl.Program;
import finder.regex.FieldValidator;
import finder.sources.SourceRegistry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The bundled five-university dataset and how a program becomes a searchable document. */
class CorpusTest {
    private static Corpus bundled;

    @BeforeAll
    static void loadBundledData() {
        bundled = Corpus.load(Path.of("data"));
    }

    @Test
    void ubcStatisticsTemplateDoesNotMakeEveryPageAboutData() {
        long ubc = bundled.documents().stream().filter(d -> d.universityId().equals("ubc")).count();
        long withData = bundled.documents().stream().filter(d -> d.universityId().equals("ubc"))
                .filter(d -> finder.text.Tokens.words(d.text()).contains("data")).count();
        assertTrue(withData < ubc / 2, "UBC pages mentioning data: " + withData + " of " + ubc);
        assertTrue(bundled.documents().stream().noneMatch(d -> d.text().contains("These statistics show data for")));
    }

    @Test
    void bundledDataHasEveryUniversity() {
        Map<String, Integer> perUniversity = bundled.stats().stream()
                .collect(Collectors.toMap(Corpus.UniversityStats::id, Corpus.UniversityStats::programs));
        assertEquals(Map.of("ubc", 61, "toronto", 157, "alberta", 120, "windsor", 45, "mcgill", 25), perUniversity);
        assertEquals(408, bundled.programs().size());
        assertTrue(bundled.savedPageCount() >= 400, "saved pages: " + bundled.savedPageCount());
        assertTrue(bundled.warnings().isEmpty(), bundled.warnings().toString());
    }

    @Test
    void bundledIdsAreUniqueAndWellFormed() {
        Set<String> ids = new HashSet<>();
        for (Program program : bundled.programs()) {
            assertTrue(ids.add(program.getId()), "duplicate " + program.getId());
            assertTrue(FieldValidator.validProgramId(program.getId()), program.getId());
            assertNotNull(bundled.document(program.getId()));
        }
        assertTrue(FieldValidator.validate(bundled.programs()).failures().isEmpty());
    }

    @Test
    void indexCountsMatchAFullScan() {
        for (String word : List.of("engineering", "thesis", "data", "health", "glaciology")) {
            assertEquals(Corpus.scanCount(bundled.documents(), word), bundled.index().totalFrequency(word), word);
        }
    }

    @Test
    void savedPagesAreParsedWithProvenance() {
        SearchDocument page = bundled.documents().stream().filter(SearchDocument::savedPage).findFirst().orElseThrow();
        assertEquals(SearchDocument.TextSource.PAGE_SNAPSHOT, page.source());
        assertTrue(page.url().startsWith("https://"));
        assertTrue(page.snapshot().endsWith(".html"));
        assertFalse(page.text().isBlank());
    }

    @Test
    void missingCatalogsAndBadRowsBecomeWarnings(@TempDir Path dir) throws Exception {
        Program good = TestData.program("windsor", "UW0000000009", "Master of Ice", "1,000.00", "", "", "", "", "");
        Program noId = TestData.program("windsor", "", "No id", "", "", "", "", "", "");
        Program duplicate = TestData.program("windsor", "UW0000000009", "Copy", "", "", "", "", "", "");
        CsvWriter.save(List.of(good, noId, duplicate), dir.resolve("windsor_programs.csv"));
        Files.writeString(dir.resolve("mcgill_programs.csv"), "Title\nbroken\n");
        Corpus corpus = Corpus.load(dir, dir.resolve("pages"),
                List.of(SourceRegistry.byId("windsor"), SourceRegistry.byId("mcgill"), SourceRegistry.byId("ubc")));
        assertEquals(1, corpus.programs().size());
        List<String> warnings = corpus.warnings();
        assertEquals(4, warnings.size(), warnings.toString());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("no program id")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("duplicate program id")));
        assertTrue(warnings.stream().anyMatch(w -> w.startsWith("McGill: could not read")));
        assertTrue(warnings.stream().anyMatch(w -> w.startsWith("UBC: no catalog")));
        assertEquals(SearchDocument.TextSource.CATALOG_FIELDS, corpus.document("UW0000000009").source());
        assertTrue(corpus.document("UW0000000009").text().contains("Master of Ice"));
    }

    @Test
    void snapshotTextIsPreferredOverCatalogFields(@TempDir Path dir) throws Exception {
        Program program = TestData.program("windsor", "UW0000000009", "Master of Ice", "", "", "", "", "", "");
        PageStore.save(dir, "windsor", "UW0000000009", "https://windsor.example/ice",
                "<title>Master of Ice</title><p>Glaciers everywhere. Deadline: 1 March 2027.</p>");
        SearchDocument document = Corpus.documentFor(dir, "windsor", program, null);
        assertEquals(SearchDocument.TextSource.PAGE_SNAPSHOT, document.source());
        assertEquals("windsor/UW0000000009.html", document.snapshot());
        assertTrue(document.text().contains("Glaciers everywhere"));
    }

    @Test
    void profilesReadCatalogFieldsAndFallBackToPageDeadlines() {
        Corpus corpus = TestData.corpus();
        LocalDate today = LocalDate.of(2026, 11, 29);
        ProgramProfile cs = corpus.profile("UW0000000001");
        assertEquals(ProgramProfile.Level.MASTER, cs.level());
        assertEquals(ProgramProfile.Format.THESIS, cs.format());
        assertEquals(ProgramProfile.Delivery.IN_PERSON, cs.delivery());
        assertEquals(9000.0, cs.tuition(false), 1e-9);
        assertEquals(27000.0, cs.tuition(true), 1e-9);
        assertEquals(new ProgramProfile.Deadline(LocalDate.of(2027, 1, 15), "catalog", true), cs.deadline(false, today));
        assertEquals(0.2, cs.offerRate(), 1e-9);

        ProgramProfile data = corpus.profile("MG0000000001");
        assertEquals(ProgramProfile.Format.COURSE, data.format());
        assertEquals(ProgramProfile.Delivery.ONLINE, data.delivery());
        assertEquals(new ProgramProfile.Deadline(LocalDate.of(2027, 3, 1), "found on the page", true), data.deadline(false, today));
        assertNull(data.offerRate());

        ProgramProfile phd = corpus.profile("MG0000000002");
        assertEquals(ProgramProfile.Level.DOCTORAL, phd.level());
        assertFalse(phd.deadline(false, today).open());
        assertEquals(ProgramProfile.Level.CERTIFICATE, corpus.profile("MG0000000003").level());
        assertEquals(ProgramProfile.Delivery.HYBRID, corpus.profile("MG0000000003").delivery());
        assertNull(corpus.profile("nope"));
    }

    @Test
    void factsAreCachedPerDocument() {
        Corpus corpus = TestData.corpus();
        assertEquals(List.of("data@mcgill.example"), corpus.facts("MG0000000001").emails());
        assertTrue(corpus.facts("MG0000000001") == corpus.facts("MG0000000001"));
        assertEquals("Data Science (M.Sc.)", corpus.namesById().get("MG0000000001"));
        assertEquals(3, corpus.programsForUniversity("mcgill").size());
        assertEquals("McGill University", corpus.universityName("mcgill"));
    }
}
