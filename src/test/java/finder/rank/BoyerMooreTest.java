package finder.rank;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BoyerMooreTest {

    @Test
    void detectsMultipleKeywordHits() {
        BoyerMoore searchEngine = new BoyerMoore("index");
        String corpus = "index builder and index optimizer";

        assertEquals(2, searchEngine.evaluateFrequency(corpus));
    }

    @Test
    void detectsOverlappingSubstrings() {
        BoyerMoore searchEngine = new BoyerMoore("aba");

        assertEquals(2, searchEngine.evaluateFrequency("ababa"));
    }

    @Test
    void matchesRepeatedMultiWordQueries() {
        String source = "search engine and search engine";
        String phrase = "search engine";

        assertEquals(2, BoyerMoore.countPhrase(source, phrase));
    }

    @Test
    void avoidsPartialTokenMatches() {
        assertEquals(1, BoyerMoore.countPhrase(
                "rank ranking", "rank"));
    }

    @Test
    void normalizesLetterCaseAndSymbols() {
        assertEquals(2, BoyerMoore.countPhrase(
                "Query Planner; QUERY PLANNER!",
                "query planner"));
    }

    @Test
    void normalizesDiacriticsInTokens() {
        assertEquals(2, BoyerMoore.countPhrase(
                "Café cafe", "cafe"));
    }

    @Test
    void handlesConsecutiveOverlappingPhrases() {
        assertEquals(2, BoyerMoore.countPhrase(
                "alpha alpha alpha", "alpha alpha"));
    }

    @Test
    void returnsZeroWhenAbsentOrTooShort() {
        BoyerMoore searchEngine = new BoyerMoore("index");

        assertEquals(0, searchEngine.evaluateFrequency("ranking"));
        assertEquals(0, searchEngine.evaluateFrequency("ind"));
    }

    @Test
    void returnsZeroOnBlankOrNullInputs() {
        assertEquals(0, BoyerMoore.countPhrase("", "alpha"));
        assertEquals(0, BoyerMoore.countPhrase("alpha", ""));
        assertEquals(0, BoyerMoore.countPhrase(null, "alpha"));
        assertEquals(0, BoyerMoore.countPhrase("alpha", null));
    }
}