package finder.text;

import finder.index.FrequencyCount;
import finder.index.InvertedIndex;
import finder.index.SearchFrequency;
import finder.portal.SearchService;
import finder.rank.KeywordRanker;
import finder.universities.Corpus;
import finder.universities.SearchDocument;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Knuth–Morris–Pratt matching and the page frequency counts built on it. */
class KmpTest {

    @Test
    void prefixTableMatchesTheTextbookExamples() {
        assertArrayEquals(new int[] {0, 0, 1, 2, 0}, Kmp.prefixTable("ababc"));
        assertArrayEquals(new int[] {0, 1, 2, 3}, Kmp.prefixTable("aaaa"));
        assertArrayEquals(new int[] {0, 0, 0, 1, 2, 3, 0}, Kmp.prefixTable("abcabcd"));
        assertArrayEquals(new int[] {0, 1, 0, 1, 2, 2, 3}, Kmp.prefixTable("aabaaab"));
    }

    @Test
    void findAllReportsEveryStartIncludingOverlaps() {
        assertEquals(List.of(0, 2, 4), Kmp.findAll("abababa", "aba"));
        assertEquals(List.of(0, 1, 2), Kmp.findAll("aaaa", "aa"));
        assertEquals(List.of(10), Kmp.findAll("ababcabcabababd", "ababd"));
        assertEquals(List.of(), Kmp.findAll("abc", "abcd"));
        assertEquals(List.of(), Kmp.findAll("abc", ""));
        assertEquals(List.of(), Kmp.findAll(null, "a"));
        assertEquals(0, Kmp.count("hello", "z"));
    }

    @Test
    void theSameKmpWorksOverWordListsForStatementOverlap() {
        assertArrayEquals(new int[] {0, 0, 1, 2, 0}, Kmp.prefixTable(List.of("a", "b", "a", "b", "c")));
        List<String> text = List.of("i", "love", "data", "i", "love", "data", "science");
        assertEquals(List.of(0, 3), Kmp.findAll(text, List.of("i", "love", "data")));
        assertEquals(List.of(), Kmp.findAll(text, List.of()));
        assertEquals(List.of(), Kmp.findAll(List.of("a"), List.of("a", "b")));
        assertEquals(Kmp.findAll(text, List.of("love", "data")), StatementOverlap.findAll(text, List.of("love", "data")),
                "StatementOverlap uses this KMP, not a copy");
    }

    @Test
    void countWordsMatchesWholeWordsOnly() {
        String page = "Data Science (MSc). Our data-science program uses big data; see the Database course.\n"
                + "Machine\nLearning and machine-learning, MACHINE LEARNING.";
        assertEquals(3, Kmp.countWords(page, "data"));          // not "Database"
        assertEquals(2, Kmp.countWords(page, "data science"));  // across "-" and case
        assertEquals(3, Kmp.countWords(page, "Machine learning")); // across a line break
        assertEquals(0, Kmp.countWords(page, "base"));
        assertEquals(0, Kmp.countWords(page, " "));
        assertEquals(2, Kmp.countWords("data data", "data"));   // neighbours share one space
        assertEquals(1, Kmp.countWords("Café résumé", "cafe"));  // accents folded like the index
    }

    @Test
    void frequencyCountUsesKmpOnPageText() {
        InvertedIndex index = new InvertedIndex();
        String alpha = "Machine learning lab. Applied machine learning and machine vision.";
        index.addDocument("alpha", alpha);
        FrequencyCount counts = new FrequencyCount(index, id -> "alpha".equals(id) ? alpha : null);
        assertEquals(3, counts.count("machine", "alpha").count());
        assertEquals(Map.of("machine", 3, "learning", 2, "zebra", 0),
                counts.counts(List.of("machine", "learning", "zebra"), "alpha"));
        assertEquals(2, counts.phraseCount(List.of("machine", "learning"), "alpha"));
        assertEquals("That page is not in the index.", counts.count("machine", "nowhere").error());
    }

    @Test
    void kmpAgreesWithTheInvertedIndexOnEveryBundledPage() {
        Corpus corpus = Corpus.load(Path.of("data"));
        List<String> words = List.of("data", "science", "engineering", "research", "thesis", "the");
        List<List<String>> phrases = List.of(List.of("data", "science"), List.of("machine", "learning"),
                List.of("computer", "science"));
        int compared = 0;
        for (SearchDocument document : corpus.documents()) {
            String normalized = Kmp.normalize(document.text());
            for (String word : words) {
                assertEquals(corpus.index().frequency(word, document.docId()),
                        Kmp.countInNormalized(normalized, Kmp.normalize(word)), word + " on " + document.docId());
                compared++;
            }
            for (List<String> phrase : phrases) {
                assertEquals(corpus.index().phraseCount(phrase, document.docId()),
                        Kmp.countInNormalized(normalized, Kmp.normalize(String.join(" ", phrase))),
                        phrase + " on " + document.docId());
            }
        }
        assertTrue(compared > 1000, "compared " + compared);
    }

    @Test
    void pageMatchSumsKmpCounts() {
        InvertedIndex index = new InvertedIndex();
        String text = "Data science and data engineering. Data science again.";
        index.addDocument("a", text);
        FrequencyCount counts = new FrequencyCount(index, id -> text);
        FrequencyCount.PageMatch match = counts.match(List.of("data", "science", "zebra"),
                List.of("data", "science"), "a");
        assertEquals(5, match.occurrences());
        assertEquals(2, match.matchedTerms());
        assertEquals(2, match.phraseHits());
        assertEquals(0, counts.match(List.of("data"), List.of("data"), "a").phraseHits());
    }

    @Test
    void displayedCardCountsAreKmpAndAgreeWithTheIndexRanking() {
        Corpus corpus = Corpus.load(Path.of("data"));
        SearchService search = new SearchService(corpus, new SearchFrequency(null));
        for (String query : List.of("data science", "machine learning", "civil engineering", "nursing")) {
            long started = System.nanoTime();
            SearchService.Result result = search.search(SearchService.Request.of(query));
            long millis = (System.nanoTime() - started) / 1_000_000;
            assertFalse(result.hits().isEmpty(), query);
            assertTrue(millis < 2_000, query + " took " + millis + " ms");
            KeywordRanker.Hit previous = null;
            for (SearchService.Hit hit : result.hits()) {
                String page = hit.document().text();
                int total = 0;
                int matched = 0;
                for (String term : result.terms()) {
                    int n = Kmp.countWords(page, term);
                    assertEquals(n, hit.termCounts().get(term), term + " on " + hit.program().getId());
                    total += n;
                    matched += n > 0 ? 1 : 0;
                }
                assertEquals(total, hit.score(), query + " on " + hit.program().getId());
                int phraseHits = query.contains(" ") ? Kmp.countWords(page, query) : 0;
                assertEquals(phraseHits, hit.phraseHits(), query + " on " + hit.program().getId());
                KeywordRanker.Hit current = new KeywordRanker.Hit(hit.program().getId(), hit.program().getName(),
                        hit.score(), matched, hit.nameTerms(), hit.phraseHits());
                if (previous != null) {
                    assertTrue(KeywordRanker.ORDER.compare(previous, current) >= 0,
                            query + ": " + previous.name() + " should not rank below " + current.name());
                }
                previous = current;
            }
        }
    }
}
