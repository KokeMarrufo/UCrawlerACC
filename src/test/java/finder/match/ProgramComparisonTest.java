package finder.match;

import finder.universities.Corpus;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Side-by-side comparison of picked programs, on the bundled data. */
class ProgramComparisonTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private static Corpus corpus;

    @BeforeAll
    static void load() {
        corpus = Corpus.load(Path.of("data"));
    }

    private static ProgramComparison.Row row(ProgramComparison.Result result, String label) {
        return result.rows().stream().filter(r -> r.label().startsWith(label)).findFirst().orElseThrow();
    }

    @Test
    void civilEngineeringAtThreeUniversities() {
        // UBC MEng Civil, McGill Civil M.Sc. (thesis), Windsor Civil Engineering.
        ProgramComparison.Result result = ProgramComparison.compare(corpus,
                List.of("VGMMEN-ED", "MG065B4ACD2D", "UWDC8D2C9246"), false, TODAY);
        assertTrue(result.ok(), result.error());
        assertEquals(3, result.columns().size());
        assertEquals(List.of("UBC", "McGill", "Windsor"),
                result.columns().stream().map(ProgramComparison.Column::universityShort).toList());

        ProgramComparison.Row format = row(result, "Format");
        assertFalse(format.same());
        assertEquals(List.of("Course-based", "Thesis / research", "Thesis / research"), format.values());
        assertFalse(row(result, "University").same());

        // Every civil engineering page focuses on "civil"; each also has topics of its own.
        assertTrue(result.keywords().shared().contains("civil"), result.keywords().toString());
        assertTrue(result.keywords().unique().get(0).contains("hydrotechnical"), result.keywords().toString());
        assertTrue(result.similarities().stream().anyMatch(s -> s.contains("focus on") && s.contains("civil")),
                result.similarities().toString());
        assertTrue(result.differences().stream().anyMatch(d -> d.startsWith("Format differs: Course-based for UBC")),
                result.differences().toString());
        // McGill's unit already names its faculty: not repeated.
        assertEquals("Department of Civil Engineering, Faculty of Engineering", row(result, "Department").values().get(1));

        // Three programs, three pairs, each scored like "Same program at other universities".
        assertEquals(3, result.pairs().size());
        ProgramComparison.Pair ubcMcGill = result.pairs().get(0);
        assertEquals(corpus.similarPrograms().similarTo("VGMMEN-ED").stream()
                .filter(m -> m.docId().equals("MG065B4ACD2D")).findFirst().orElseThrow().percent(), ubcMcGill.percent());
        for (String line : result.differences()) {
            assertFalse(line.contains("…."), line);
        }
    }

    @Test
    void sameValuesAreMarkedSameAndLowestCostIsBest() {
        // Two UBC programs with published tuition and time.
        List<String> ubc = corpus.programs().stream().filter(p -> p.getUniversityId().equals("ubc"))
                .filter(p -> corpus.profile(p.getId()).tuition(false) != null)
                .map(p -> p.getId()).limit(2).toList();
        ProgramComparison.Result result = ProgramComparison.compare(corpus, ubc, false, TODAY);
        assertTrue(result.ok(), result.error());
        ProgramComparison.Row university = row(result, "University");
        assertTrue(university.same());
        assertTrue(result.similarities().contains("Both have the same university: University of British Columbia."),
                result.similarities().toString());
        ProgramComparison.Row tuition = row(result, "Tuition");
        double a = corpus.profile(ubc.get(0)).tuition(false);
        double b = corpus.profile(ubc.get(1)).tuition(false);
        assertEquals(a == b ? -1 : a < b ? 0 : 1, tuition.best());
        assertEquals(a == b, tuition.same());
    }

    @Test
    void residencyChangesTheTuitionRow() {
        ProgramComparison.Result domestic = ProgramComparison.compare(corpus, List.of("VGMMEN-ED", "UTFC27E12259"), false, TODAY);
        ProgramComparison.Result international = ProgramComparison.compare(corpus, List.of("VGMMEN-ED", "UTFC27E12259"), true, TODAY);
        assertTrue(row(domestic, "Tuition").label().contains("domestic"));
        assertTrue(row(international, "Tuition").label().contains("international"));
        assertFalse(row(domestic, "Tuition").values().equals(row(international, "Tuition").values()));
    }

    @Test
    void badPicksGetAPlainMessage() {
        assertEquals("Pick at least two programs to compare.",
                ProgramComparison.compare(corpus, List.of("VGMMEN-ED"), false, TODAY).error());
        assertEquals("Pick at least two programs to compare.",
                ProgramComparison.compare(corpus, List.of("VGMMEN-ED", "VGMMEN-ED", " "), false, TODAY).error());
        assertEquals("Pick at least two programs to compare.", ProgramComparison.compare(corpus, null, false, TODAY).error());
        assertTrue(ProgramComparison.compare(corpus, List.of("VGMMEN-ED", "NOPE"), false, TODAY).error().contains("NOPE"));
        List<String> five = corpus.programs().stream().map(p -> p.getId()).limit(5).toList();
        assertEquals("Compare at most 4 programs at a time.", ProgramComparison.compare(corpus, five, false, TODAY).error());
    }

    @Test
    void keywordsSplitIntoSharedSomeAndUnique() {
        ProgramComparison.Column a = column("A", List.of("data", "science", "health"));
        ProgramComparison.Column b = column("B", List.of("data", "science", "finance"));
        ProgramComparison.Column c = column("C", List.of("data", "robots"));
        ProgramComparison.Keywords k = ProgramComparison.keywords(List.of(a, b, c));
        assertEquals(List.of("data"), k.shared());
        assertEquals(List.of("science"), k.some());
        assertEquals(List.of(List.of("health"), List.of("finance"), List.of("robots")), k.unique());
    }

    private static ProgramComparison.Column column(String id, List<String> keywords) {
        finder.crawl.Program program = new finder.crawl.Program("", "Program " + id, "", "https://example.ca/" + id);
        return new ProgramComparison.Column(program, "Uni", "U", null, "", keywords);
    }

    @Test
    void monthsReadNaturally() {
        assertEquals("1 year", ProgramComparison.months(12));
        assertEquals("2 years", ProgramComparison.months(24));
        assertEquals("16 months", ProgramComparison.months(16));
        assertEquals("8.4 months", ProgramComparison.months(8.4));
    }
}
