package finder.match;

import finder.TestData;
import finder.text.SpellChecker;
import finder.universities.Corpus;
import finder.universities.ProgramProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Program fit: filters, the weighted score, spelling help and the per-university comparison. */
class ProgramFitTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 29);
    private Corpus corpus;
    private SpellChecker spell;

    @BeforeEach
    void setUp() {
        corpus = TestData.corpus();
        spell = new SpellChecker(corpus.vocabulary());
    }

    private ProgramFit.Result run(Map<String, String> form) {
        ProgramFit.Parsed parsed = ProgramFit.parse(form, TODAY);
        assertTrue(parsed.ok(), parsed.errors().toString());
        return ProgramFit.recommend(corpus, spell, parsed.request(), TODAY);
    }

    private static List<String> ids(ProgramFit.Result result) {
        return result.picks().stream().map(p -> p.program().getId()).toList();
    }

    @Test
    void everyInterestWordMustAppearAndTheScoreFollowsTheFormula() {
        ProgramFit.Result result = run(Map.of("interests", "computer science"));
        assertEquals(List.of("UW0000000002", "UW0000000001"), ids(result));
        assertEquals(1, result.excluded().get("only some interest words"));
        assertEquals(2, result.excluded().get("no interest match"));

        ProgramFit.Pick ece = result.picks().get(0);
        ProgramFit.Pick cs = result.picks().get(1);
        assertTrue(cs.interest() > ece.interest(), "the program named after the interest is the better subject match");
        // CS: interest 0.4*4/5 + 0.3 phrase + 0.3 name = 0.92; dearer and lower offer rate than ECE.
        assertEquals(0.45 * 0.92 + 0.15, cs.score(), 1e-9);
        // ECE: interest 0.4 + 0.3*0.25 = 0.475; cheapest, open, best offer rate.
        assertEquals(0.45 * 0.475 + 0.30 + 0.15 + 0.10, ece.score(), 1e-9);
        assertTrue(cs.reasons().get(0).contains("and in its name"));
    }

    @Test
    void budgetAndDeadlineFiltersExplainWhatWasLeftOut() {
        ProgramFit.Result result = run(Map.of("maxTuition", "$5,000", "openOnly", "on"));
        assertEquals(List.of("MG0000000003", "MG0000000001"), ids(result));
        assertEquals(2, result.excluded().get("over budget"));
        assertEquals(1, result.excluded().get("deadline passed"));
        assertEquals(5, result.considered());
    }

    @Test
    void unknownTuitionIsKeptButFlagged() {
        ProgramFit.Result result = run(Map.of("level", "doctoral"));
        ProgramFit.Pick phd = result.picks().get(0);
        assertEquals("MG0000000002", phd.program().getId());
        assertTrue(phd.flags().contains("Tuition not published"));
        assertTrue(phd.flags().stream().anyMatch(f -> f.contains("has passed")));
        assertEquals(4, result.excluded().get("different level"));
    }

    @Test
    void deliveryFilterAcceptsHybridAndUnknown() {
        ProgramFit.Result result = run(Map.of("delivery", "online"));
        assertEquals(List.of("MG0000000003", "MG0000000001").stream().sorted().toList(), ids(result).stream().sorted().toList());
        assertEquals(3, result.excluded().get("different delivery mode"));
        assertTrue(ProgramFit.deliveryFits(ProgramProfile.Delivery.UNKNOWN, ProgramProfile.Delivery.ONLINE));
        assertFalse(ProgramFit.deliveryFits(ProgramProfile.Delivery.IN_PERSON, ProgramProfile.Delivery.ONLINE));
    }

    @Test
    void formatFilterUsesTheCatalogComponents() {
        assertEquals(List.of("MG0000000003", "MG0000000001").stream().sorted().toList(),
                ids(run(Map.of("format", "course"))).stream().sorted().toList());
    }

    @Test
    void misspelledInterestsAreCorrected() {
        ProgramFit.Result result = run(Map.of("interests", "glaciolgy"));
        assertEquals("glaciology", result.correction().query());
        assertEquals(List.of("MG0000000003"), ids(result));
    }

    @Test
    void withoutInterestsTheOtherWeightsAreRenormalised() {
        ProgramFit.Result result = run(Map.of("uni", "mcgill"));
        assertEquals(3, result.considered());
        ProgramFit.Pick glaciology = result.picks().stream().filter(p -> p.program().getId().equals("MG0000000003"))
                .findFirst().orElseThrow();
        // Cheapest of the known tuitions (cost 1), open deadline (1), best offer rate (1).
        assertEquals(1.0, glaciology.score(), 1e-9);
        assertNull(result.correction());
        assertTrue(result.interestTerms().isEmpty());
    }

    @Test
    void internationalApplicantsAreComparedOnInternationalTuition() {
        ProgramFit.Result result = run(Map.of("residency", "international", "maxTuition", "10000"));
        assertEquals(List.of("MG0000000002", "MG0000000003").stream().sorted().toList(), ids(result).stream().sorted().toList());
        ProgramFit.Pick glaciology = result.picks().stream().filter(p -> p.tuition() != null).findFirst().orElseThrow();
        assertEquals(7500.0, glaciology.tuition(), 1e-9);
    }

    @Test
    void comparisonSummarisesEachUniversity() {
        ProgramFit.Result result = run(Map.of());
        assertEquals(List.of("mcgill", "windsor"), result.comparison().stream().map(ProgramFit.UniversitySummary::universityId).toList());
        ProgramFit.UniversitySummary mcgill = result.comparison().get(0);
        assertEquals(3, mcgill.matches());
        assertEquals(2500.0, mcgill.lowestTuition(), 1e-9);
        assertEquals(LocalDate.of(2027, 3, 1), mcgill.earliestOpenDeadline());
        assertEquals(LocalDate.of(2027, 1, 15), result.comparison().get(1).earliestOpenDeadline());
    }

    @Test
    void formErrorsAreReportedPerField() {
        ProgramFit.Parsed parsed = ProgramFit.parse(Map.of("maxTuition", "lots", "interests", "x".repeat(121)), TODAY);
        assertFalse(parsed.ok());
        assertTrue(parsed.errors().containsKey("maxTuition"));
        assertTrue(parsed.errors().containsKey("interests"));
        assertEquals("$12,500", ProgramFit.money(12500));
    }
}
