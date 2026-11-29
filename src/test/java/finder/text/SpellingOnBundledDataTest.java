package finder.text;

import finder.index.SearchFrequency;
import finder.portal.SearchService;
import finder.universities.Corpus;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Spelling help and suggestions against the real five-university pages, where typos live in the corpus. */
class SpellingOnBundledDataTest {
    private static Corpus corpus;
    private static SpellChecker checker;

    @BeforeAll
    static void load() {
        corpus = Corpus.load(Path.of("data"), Path.of("data", "pages"));
        checker = new SpellChecker(corpus.vocabulary());
    }

    @Test
    void typosThatAppearOnTheSavedPagesAreStillFixed() {
        assertTrue(checker.known("compter"), "the McGill French page has \"compter\" once");
        assertEquals("computer", checker.fix("compter").word());
        assertEquals("business", checker.fix("busiess").word());
        assertEquals("psychology", checker.fix("pyschology").word());
        assertNull(checker.fix("bern"), "a researcher's first name; its only close common word is the stopword \"been\"");
        assertNull(checker.fix("engineering"));
    }

    @Test
    void trieSearchMatchesAFullVocabularyScan() {
        for (String word : List.of("scince", "enginering", "pyschology", "machne", "nursng", "helth", "data", "mba")) {
            assertEquals(checker.suggestByScanning(word, 2, Integer.MAX_VALUE),
                    checker.suggest(word, 2, Integer.MAX_VALUE), word);
        }
    }

    @Test
    void completionsKeepOnlyWordsThatFollowThePreviousWord(@TempDir Path dir) {
        SearchService search = new SearchService(corpus, new SearchFrequency(dir.resolve("f.tsv")));
        List<String> typed = words(search.complete("machne lea", 6));
        assertEquals("machine learning", typed.get(0));
        assertFalse(typed.contains("machine least"));
        assertFalse(typed.contains("machine leadership"));

        assertEquals("machine learning", words(search.complete("machine lern", 6)).get(0));
        List<String> science = words(search.complete("data scince", 6));
        assertEquals("data science", science.get(0));
        assertFalse(science.contains("data since"));
    }

    @Test
    void completionNeverOffersPageTyposStopwordsOrFarFetchedPrefixes(@TempDir Path dir) {
        SearchService search = new SearchService(corpus, new SearchFrequency(dir.resolve("f.tsv")));
        List<String> compter = words(search.complete("compter", 6));
        assertEquals("computer", compter.get(0), "a once-seen page typo is replaced by the word it stands for");
        assertFalse(compter.contains("compter"));
        List<String> lern = words(search.complete("lern", 6));
        assertEquals("learning", lern.get(0));
        for (String unrelated : List.of("length", "lenses", "dernieres")) {
            assertFalse(lern.contains(unrelated), "a whole word one edit away beats fuzzy prefixes: " + lern);
        }
        List<String> the = words(search.complete("the", 6));
        for (String stopword : List.of("the", "their", "they", "them", "there", "these")) {
            assertFalse(the.contains(stopword), "stopwords are not completions: " + the);
        }
        assertEquals("machine", words(search.complete("mach", 6)).get(0), "plain prefixes are unchanged");
    }

    @Test
    void aQueryWithOneMisspelledWordRunsTheCorrectedQuery(@TempDir Path dir) {
        SearchService search = new SearchService(corpus, new SearchFrequency(dir.resolve("f.tsv")));
        SearchService.Result result = search.search(SearchService.Request.of("data scince"));
        assertTrue(result.autoCorrected());
        assertEquals("data science", result.correction().query());
        assertTrue(result.hits().get(0).phraseHits() > 0);

        assertFalse(search.search(SearchService.Request.of("the of and")).ok());
    }

    @Test
    void markupIsNeverCorrectedIntoWords(@TempDir Path dir) {
        SearchService search = new SearchService(corpus, new SearchFrequency(dir.resolve("f.tsv")));
        SearchService.Result result = search.search(SearchService.Request.of("<script>alert(1)</script>"));
        assertFalse(result.autoCorrected(), "no 'ecrit albert'");
        assertTrue(result.correction() == null, "no 'Did you mean' for markup either");
        assertTrue(search.complete("<script>alert(1)", 6).isEmpty(), "no 'cripton' completion");
        assertTrue(search.search(SearchService.Request.of("data scince")).autoCorrected(), "plain typos still are");
    }

    @Test
    void theStatementCheckFlagsTyposButNotNamesInflectionsOrRareWords() {
        String statement = "I graduated from the University of Windsor and worked as a developer at Shopify, where I "
                + "built data pipelines. I want to deepen my knowlege of statistics and applied reserch. "
                + "Priya volunteered with me. Thank you for considering my aplication.";
        List<SpellChecker.Issue> issues = checker.checkText(statement, 20);
        assertEquals(List.of("knowlege", "reserch", "aplication"), issues.stream().map(SpellChecker.Issue::word).toList());
        SpellChecker.Issue first = issues.get(0);
        assertEquals("knowlege", statement.substring(first.start(), first.end()), "offsets point at the word");
        assertEquals("knowledge", first.suggestions().get(0));
        assertEquals("application", issues.get(2).suggestions().get(0));

        assertEquals("Research", checker.checkText("Reserch matters.", 5).get(0).suggestions().get(0),
                "a capitalised first word keeps its capital");
        assertTrue(checker.checkText("I worked at Reserch Labs in Ottawa.", 5).isEmpty(),
                "a capital in mid-sentence is a name, even when it looks like a typo");
        assertEquals(List.of("Reserch"), checker.checkText("Thank you. Reserch is next", 5).stream()
                .map(SpellChecker.Issue::word).toList(), "after a full stop the capital only starts the sentence");
        assertEquals(List.of("passionate", "passionate"), checker.checkText("I am pasionate and passionat about it.", 5)
                .stream().map(issue -> issue.suggestions().get(0)).toList(), "one edit away needs only two sightings");
        assertTrue(checker.checkText("", 5).isEmpty());
        assertEquals(1, checker.checkText("knowlege reserch aplication", 1).size(), "the issue limit is respected");
    }

    @Test
    void regularEndingsOnKnownWordsAreNotTreatedAsCorpusTypos() {
        assertNull(checker.likelyIntended("worked"), "\"worked\" is \"work\" + ed, not a typo of it");
        assertNull(checker.fix("worked"), "so a search for it is not auto-corrected either");
    }

    private static List<String> words(List<SearchService.Completion> completions) {
        return completions.stream().map(SearchService.Completion::query).toList();
    }
}
