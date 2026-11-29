package finder.portal;

import finder.TestData;
import finder.crawl.Columns;
import finder.crawl.Program;
import finder.index.SearchFrequency;
import finder.sources.SourceRegistry;
import finder.universities.Corpus;
import finder.universities.SearchDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The search bar: ranking, filters, spelling help, suggestions while typing and search history. */
class SearchServiceTest {
    @TempDir
    Path dir;
    private SearchService search;

    @BeforeEach
    void setUp() {
        search = new SearchService(TestData.corpus(), new SearchFrequency(dir.resolve("search-frequency.tsv")));
    }

    private SearchService.Result run(String query) {
        return search.search(SearchService.Request.of(query));
    }

    private static List<String> ids(SearchService.Result result) {
        return result.hits().stream().map(h -> h.program().getId()).toList();
    }

    @Test
    void resultsWithEveryWordAndTheWordsInTheNameComeFirst() {
        SearchService.Result result = run("computer science");
        assertTrue(result.ok());
        assertEquals(List.of("UW0000000001", "UW0000000002", "MG0000000001"), ids(result));
        SearchService.Hit cs = result.hits().get(0);
        assertEquals(Map.of("computer", 2, "science", 2), cs.termCounts());
        assertEquals(2, cs.nameTerms(), "\"Computer Science\" counts both words; the degree's own \"Science\" (after "
                + "\"Master of\") does not add a third");
        assertEquals(2, cs.phraseHits());
        assertEquals("computer science", cs.phrase());
        assertTrue(cs.snippet().stream().anyMatch(part -> part.hit()));
        assertEquals(0, result.hits().get(2).termCounts().get("computer"));
    }

    private SearchService.Result fit(String query, SearchService.Sort sort, Map<String, String> filters) {
        finder.match.ProgramFit.Parsed parsed = finder.match.ProgramFit.parse(filters, java.time.LocalDate.now());
        assertTrue(parsed.ok(), parsed.errors().toString());
        return search.search(new SearchService.Request(query, "", "ana", sort, false, 1, false, parsed.request()));
    }

    @Test
    void budgetFiltersRemoveProgramsKnownToBeOverBudgetAndExplainWhy() {
        SearchService.Result result = fit("computer science", SearchService.Sort.RELEVANCE, Map.of("maxTuition", "8000"));
        assertEquals(List.of("UW0000000002", "MG0000000001"), ids(result));
        assertEquals(Map.of("over budget", 1), result.fit().excluded());
        assertNotNull(result.hits().get(0).fit(), "each hit carries its fit breakdown for 'Why this rank?'");
        Map<String, Integer> facets = new java.util.HashMap<>();
        result.facets().forEach(f -> facets.put(f.universityId(), f.matches()));
        assertEquals(1, facets.get("windsor"), "facets count only programs that fit");
        assertNull(run("computer science").fit(), "no filters, no fit section");
    }

    @Test
    void onlyAProgramWithEveryWordCanBeAUniversitysBestFit() {
        SearchService.Result result = fit("computer science", SearchService.Sort.FIT, Map.of());
        Map<String, finder.match.ProgramFit.UniversitySummary> rows = new java.util.HashMap<>();
        result.fit().comparison().forEach(row -> rows.put(row.universityId(), row));
        assertFalse(rows.get("windsor").partial());
        assertTrue(List.of("UW0000000001", "UW0000000002").contains(rows.get("windsor").best().program().getId()),
                "both Windsor programs mention both words");
        assertTrue(rows.get("mcgill").partial(), "MG0000000001 mentions only one of the two words");
        assertEquals("MG0000000001", rows.get("mcgill").best().program().getId(), "still shown, labelled partial");
    }

    @Test
    void fitOrderKeepsTheBestMatchesFirstThenTheBestFit() {
        SearchService.Result result = fit("computer science", SearchService.Sort.FIT, Map.of());
        assertEquals(3, result.total(), "the fit order alone removes nothing");
        assertEquals(2, result.hits().get(0).termCounts().values().stream().filter(n -> n > 0).count());
        assertEquals("MG0000000001", result.hits().get(2).program().getId(), "mentions one word only, so last");
        assertTrue(result.hits().get(0).fit().score() >= result.hits().get(1).fit().score(),
                "among programs that mention both words, the better fit comes first");
    }

    @Test
    void filtersWithoutSearchWordsBrowseEveryProgramThatFits() {
        SearchService.Result result = fit("", SearchService.Sort.RELEVANCE, Map.of("maxTuition", "5000"));
        assertTrue(result.ok());
        assertTrue(result.browsing());
        assertEquals(java.util.Set.of("MG0000000001", "MG0000000002", "MG0000000003"), java.util.Set.copyOf(ids(result)),
                "public health publishes no tuition, so it is kept and flagged");
        assertEquals(Map.of("over budget", 2), result.fit().excluded());
        assertTrue(result.hits().stream().filter(h -> h.program().getId().equals("MG0000000002")).findFirst().orElseThrow()
                .fit().flags().contains("Tuition not published"));
        assertFalse(run("").ok(), "an empty search without filters still asks for words");
        assertEquals("Unknown university filter.", search.search(new SearchService.Request("", "mars", null,
                SearchService.Sort.FIT, false, 1, false)).error());
    }

    @Test
    void aProgramIsClosedOnlyWhenItsCatalogDeadlineHasPassed() {
        java.time.LocalDate today = java.time.LocalDate.of(2026, 11, 29);
        assertTrue(search.corpus().profile("MG0000000002").closed(today), "catalog deadline 1 December 2025");
        assertFalse(search.corpus().profile("UW0000000001").closed(today), "15 January 2027 is still ahead");
        assertFalse(search.corpus().profile("MG0000000001").closed(today), "no deadline published");
    }

    @Test
    void universityFilterNarrowsResultsButFacetsCountEverySchool() {
        SearchService.Result result = search.search(new SearchService.Request("science", "mcgill", "ana",
                SearchService.Sort.RELEVANCE, false, 1, false));
        assertEquals(List.of("MG0000000001"), ids(result));
        Map<String, Integer> facets = new java.util.HashMap<>();
        result.facets().forEach(f -> facets.put(f.universityId(), f.matches()));
        assertEquals(Map.of("windsor", 2, "mcgill", 1), facets);
        assertEquals("Unknown university filter.", search.search(new SearchService.Request("science", "mars", null,
                SearchService.Sort.RELEVANCE, false, 1, false)).error());
    }

    @Test
    void aMisspelledSearchIsCorrectedWhenNothingMatches() {
        SearchService.Result result = run("glaciolgy");
        assertTrue(result.autoCorrected());
        assertEquals("glaciology", result.correction().query());
        assertEquals(List.of("MG0000000003"), ids(result));

        SearchService.Result exact = search.search(new SearchService.Request("glaciolgy", "", null,
                SearchService.Sort.RELEVANCE, false, 1, true));
        assertEquals(0, exact.total());
        assertEquals("glaciology", exact.alternatives().get("glaciolgy").get(0).word());
    }

    @Test
    void aMisspelledWordIsCorrectedEvenWhenTheOtherWordsMatch() {
        SearchService.Result result = run("computr science");
        assertTrue(result.autoCorrected(), "same behaviour as a query that is entirely misspelled");
        assertEquals("computer science", result.correction().query());
        assertEquals(List.of("computer", "science"), result.terms());
        assertTrue(result.missingTerms().isEmpty());
        assertEquals("UW0000000001", ids(result).get(0));

        SearchService.Result original = search.search(new SearchService.Request("computr science", "", null,
                SearchService.Sort.RELEVANCE, false, 1, true));
        assertFalse(original.autoCorrected());
        assertEquals(List.of("computr"), original.missingTerms());
        assertEquals(3, original.total());
    }

    @Test
    void badSearchesGetAPlainMessage() {
        assertEquals("Type a program, subject or skill to search.", run("  ").error());
        assertEquals("That search is too long. Use a few keywords.", run("data ".repeat(60)).error());
        assertEquals("Use letters: each search word needs at least two.", run("a 1 !").error());
        assertEquals(0, run("zzzzqqq").total());
        assertTrue(run("zzzzqqq").ok());
    }

    @Test
    void suggestionsCompleteTheLastWordAndFixSpellingWhileTyping() {
        List<SearchService.Completion> plain = search.complete("comp", 5);
        assertEquals("computer", plain.get(0).word());
        assertEquals("computer", plain.get(0).query());
        assertFalse(plain.get(0).fix());

        SearchService.Completion withFix = search.complete("computr sci", 5).get(0);
        assertEquals("computer science", withFix.query());
        assertTrue(withFix.fix());

        SearchService.Completion noPrefix = search.complete("glaciolgy", 5).get(0);
        assertEquals("glaciology", noPrefix.query());
        assertTrue(noPrefix.fix());

        List<SearchService.Completion> phrase = search.complete("computer s", 8);
        assertEquals("computer science", phrase.get(0).query());
        assertTrue(phrase.get(0).together() >= 2, phrase.toString());
        for (int i = 1; i < phrase.size(); i++) {
            assertTrue(phrase.get(i - 1).together() >= phrase.get(i).together(), "ranked by words used together");
        }
        assertEquals(0, search.complete("comp", 5).get(0).together(), "a single word has nothing before it");

        List<SearchService.Completion> finished = search.complete("computr ", 5);
        assertEquals(List.of(new SearchService.Completion("computer", 0, 0, "computer", true)), finished);
        assertTrue(search.complete("computer ", 5).isEmpty());
        assertTrue(search.complete("", 5).isEmpty());
        assertTrue(search.complete("x".repeat(300), 5).isEmpty());
    }

    @Test
    void searchesAreRememberedPerUserAndCountedPerWord() {
        search.search(new SearchService.Request("computer science", "", "ana", SearchService.Sort.RELEVANCE, false, 1, false));
        search.search(new SearchService.Request("data science", "", "ana", SearchService.Sort.RELEVANCE, false, 1, false));
        search.search(new SearchService.Request("science", "", "bob", SearchService.Sort.RELEVANCE, false, 1, false));
        assertEquals(List.of("data science", "computer science"), search.recent("ana"));
        assertEquals(List.of("science"), search.recent("bob"));
        assertEquals("science", search.trending(1).get(0).word());
        assertEquals(3, search.searchFrequency().count("science"));
    }

    @Test
    void trendingLearnsOnlyCorrectedIndexedWords() throws Exception {
        search.search(new SearchService.Request("glaciolgy", "", "ana", SearchService.Sort.RELEVANCE, false, 1, false));
        search.search(new SearchService.Request("xyzzyq", "", "ana", SearchService.Sort.RELEVANCE, false, 1, false));
        search.search(new SearchService.Request("<script>alert(1)</script> science", "", "ana",
                SearchService.Sort.RELEVANCE, false, 1, false));
        search.search(new SearchService.Request("the science of data", "", "ana", SearchService.Sort.RELEVANCE, false, 1, false));
        SearchFrequency frequency = search.searchFrequency();
        assertEquals(1, frequency.count("glaciology"));
        assertEquals(0, frequency.count("glaciolgy"));
        assertEquals(0, frequency.count("xyzzyq"));
        assertEquals(0, frequency.count("script"));
        assertEquals(0, frequency.count("the"));
        assertEquals(1, frequency.count("science"));
        assertEquals(List.of("the science of data", "glaciology"), search.recent("ana"));

        frequency.record("bob", "<b>enginering</b>", List.of("enginering", "lerning", "science"));
        assertEquals(2, search.pruneSearchFrequency());
        assertEquals(0, frequency.count("enginering"));
        assertEquals(2, frequency.count("science"));
        assertTrue(search.recent("bob").isEmpty());
    }

    @Test
    void valueSortUsesTuitionTimeAndOfferRate() {
        SearchService.Result result = search.search(new SearchService.Request("computer", "", null,
                SearchService.Sort.VALUE, false, 1, false));
        assertEquals(List.of("UW0000000002", "UW0000000001"), ids(result));
        assertNotNull(result.hits().get(0).value());
        assertNull(run("computer").hits().get(0).value());

        SearchService.Result phrase = search.search(new SearchService.Request("computer science", "", null,
                SearchService.Sort.VALUE, false, 1, false));
        assertEquals(List.of("UW0000000001", "UW0000000002"), ids(phrase).subList(0, 2),
                "the program using the phrase outranks a cheaper one that only mentions both words");
    }

    @Test
    void resultCardsCarryFactsFoundOnThePage() {
        SearchService.Hit data = run("statistics").hits().get(0);
        assertEquals(List.of("IELTS 6.5"), data.requirements());
        assertEquals(1, search.frequency("statistics", "MG0000000001").count());
        assertEquals("statistics", search.topWords("MG0000000001", 20).stream()
                .filter(w -> w.word().equals("statistics")).findFirst().orElseThrow().word());
    }

    @Test
    void swappingTheCorpusMakesNewPagesSearchable() {
        Program fresh = TestData.program("windsor", "UW0000000099", "Master of Volcanology", "", "", "", "", "", "");
        fresh.setDetail(Columns.DESCRIPTION, "magma");
        Corpus next = Corpus.of(List.of(SourceRegistry.byId("windsor")), List.of(fresh), List.of(new SearchDocument(
                fresh.getId(), "windsor", fresh.getName(), fresh.getUrl(), "Volcanoes and magma chambers.",
                SearchDocument.TextSource.PAGE_SNAPSHOT, "", "")));
        assertEquals(0, run("magma").total());
        search.swap(next);
        assertEquals(List.of("UW0000000099"), ids(run("magma")));
        assertEquals("magma", search.complete("mag", 3).get(0).word());
    }
}
