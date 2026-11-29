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
    void aQueryWithOneMisspelledWordRunsTheCorrectedQuery(@TempDir Path dir) {
        SearchService search = new SearchService(corpus, new SearchFrequency(dir.resolve("f.tsv")));
        SearchService.Result result = search.search(SearchService.Request.of("data scince"));
        assertTrue(result.autoCorrected());
        assertEquals("data science", result.correction().query());
        assertTrue(result.hits().get(0).phraseHits() > 0);

        assertFalse(search.search(SearchService.Request.of("the of and")).ok());
    }

    private static List<String> words(List<SearchService.Completion> completions) {
        return completions.stream().map(SearchService.Completion::query).toList();
    }
}
