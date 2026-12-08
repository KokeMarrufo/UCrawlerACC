package finder.index;

import finder.TestData;
import finder.text.HtmlParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Inverted index, frequency count and search frequency. */
class IndexTest {
    private InvertedIndex index;

    @BeforeEach
    void build() throws Exception {
        index = new InvertedIndex();
        for (String name : List.of("alpha", "beta", "gamma")) {
            HtmlParser.ParsedPage page = HtmlParser.read(Path.of("src/test/resources/fixtures/" + name + ".html"));
            index.addDocument(name, page.title() + " " + page.text());
        }
    }

    @Test
    void indexCountsOccurrencesPerDocument() {
        assertEquals(2, index.frequency("glaciers", "alpha"));
        assertEquals(1, index.frequency("glaciers", "beta"));
        assertEquals(0, index.frequency("glaciers", "gamma"));
        assertEquals(2, index.documentFrequency("glaciers"));
        assertEquals(3, index.totalFrequency("glaciers"));
        assertEquals(2, index.frequency("GLACIERS", "alpha"), "lookups are case-insensitive");
        assertEquals(3, index.documentCount());
        assertTrue(index.knows("beta"));
        assertFalse(index.knows("delta"));
    }

    @Test
    void postingsKeepSortedPositions() {
        InvertedIndex small = new InvertedIndex();
        small.addDocument("d1", "data science and more data science");
        Posting data = small.postings("data").get(0);
        assertArrayEquals(new int[] {0, 4}, data.positions());
        assertTrue(data.contains(4));
        assertFalse(data.contains(1));
        assertEquals(0, data.firstPosition());
        assertEquals(6, small.length("d1"));
    }

    @Test
    void phraseCountUsesPositions() {
        InvertedIndex small = new InvertedIndex();
        small.addDocument("d1", "Data science. Science of data. data science again");
        small.addDocument("d2", "science data");
        assertEquals(2, small.phraseCount(List.of("data", "science"), "d1"));
        assertEquals(0, small.phraseCount(List.of("data", "science"), "d2"));
        assertEquals(0, small.phraseCount(List.of("data"), "d1"));
        assertEquals(0, small.phraseCount(List.of("data", "missing"), "d1"));

        small.addDocument("d3", "big data science lab");
        assertEquals(3, small.phraseTotal(List.of("data", "science")));
        assertEquals(1, small.phraseTotal(List.of("science", "data")));
        assertEquals(0, small.phraseTotal(List.of("missing", "data")));
        assertEquals(0, small.phraseTotal(List.of("data")));
    }

    @Test
    void keywordScoresSumOccurrencesAndReportMissingWords() {
        Map<String, Integer> scores = index.keywordScores(List.of("glaciers", "harbor"));
        assertEquals(2, scores.get("alpha"));
        assertTrue(scores.get("gamma") >= 3);
        assertEquals(List.of("zebra"), index.missing(List.of("glaciers", "zebra")));
        assertTrue(index.keywordScores(List.of("zebra")).isEmpty());
        assertTrue(index.keywordScores(null).isEmpty());
    }

    @Test
    void duplicateDocumentIdsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> index.addDocument("alpha", "again"));
    }

    @Test
    void frequencyCountExplainsBadInput() {
        FrequencyCount counts = new FrequencyCount(TestData.corpus());
        String computerScience = "UW0000000001";
        String publicHealth = "MG0000000002";
        assertEquals(2, counts.count("computer", computerScience).count());
        assertTrue(counts.count("computer", publicHealth).ok());
        assertEquals(0, counts.count("computer", publicHealth).count());
        assertEquals("That page is not in the index.", counts.count("computer", "nowhere").error());
        assertEquals("Enter a word to count.", counts.count(" ", computerScience).error());
        assertFalse(counts.count("two words", computerScience).ok());
        assertEquals(Map.of("computer", 2, "zebra", 0), counts.counts(List.of("computer", "zebra"), computerScience));
    }

    @Test
    void topWordsComeFromAHeapAndSkipStopwords() {
        List<FrequencyCount.WordCount> top = FrequencyCount.topWords(
                "thesis thesis thesis glacier glacier and the the the the research", 3);
        assertEquals(List.of(new FrequencyCount.WordCount("thesis", 3), new FrequencyCount.WordCount("glacier", 2),
                new FrequencyCount.WordCount("research", 1)), top);
    }

    @Test
    void topicsSkipWordsEveryProgramPageUsesAndCourseCodes() {
        String page = "Program requirements: full time program. Take CHL 398, CHL 401 and CHL 5004 in Epidemiology. "
                + "FCE 69 counts. Epidemiology seminar on epidemiology methods. MBA 2027 intake; MBA cohort; MBA. "
                + "IELTS 6.5 overall, IELTS required, ielts. Complete 2.0 FCE in year one and 1.5 FCEs later; 0.5 FCE.";
        List<String> words = FrequencyCount.topWords(page, 10).stream().map(FrequencyCount.WordCount::word).toList();
        assertEquals("epidemiology", words.get(0));
        for (String noise : List.of("program", "requirements", "full", "time", "chl", "fce", "fces")) {
            assertFalse(words.contains(noise), noise + " in " + words);
        }
        assertTrue(words.contains("mba"), "a year after a word does not make it a course code");
        assertTrue(words.contains("ielts"), "a decimal score is not a course number");
    }

    @Test
    void topicsSkipWebAddressesAndPluralCourseCodes() {
        String page = "Urban design studio. See https://www.grad.ubc.ca/urban-design and www.sala.ubc.ca/urban for urban "
                + "design. Visit https://sala.ubc.ca again: https://sala.ubc.ca/apply. FCEs are listed; FCEs vary; FCEs. "
                + "Design reviews.";
        List<String> words = FrequencyCount.topWords(page, 10).stream().map(FrequencyCount.WordCount::word).toList();
        assertEquals(List.of("design", "urban"), words.subList(0, 2), words.toString());
        for (String noise : List.of("https", "http", "www", "sala", "fces")) {
            assertFalse(words.contains(noise), noise + " in " + words);
        }
    }

    @Test
    void searchFrequencyCountsWordsTracksRecentAndPersists(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("search-frequency.tsv");
        SearchFrequency frequency = new SearchFrequency(file);
        frequency.record("ana", "data science", List.of("data", "science"));
        frequency.record("ana", "public health", List.of("public", "health"));
        frequency.record("ben", "Data Science", List.of("data", "science"));
        frequency.record("ana", "data  science", List.of("data", "science"));
        assertEquals(3, frequency.count("data"));
        assertEquals(List.of("data science", "public health"), frequency.recent("ana"));
        assertEquals("data", frequency.trending(1).get(0).word());
        assertEquals(8, frequency.totalSearches());

        SearchFrequency reloaded = new SearchFrequency(file);
        reloaded.load();
        assertEquals(3, reloaded.count("data"));
        assertEquals(List.of("data science", "public health"), reloaded.recent("ana"));
        assertEquals(List.of("Data Science"), reloaded.recent("ben"));
    }

    @Test
    void recentSearchesAreBounded(@TempDir Path dir) throws Exception {
        SearchFrequency frequency = new SearchFrequency(dir.resolve("f.tsv"));
        for (int i = 0; i < 20; i++) {
            frequency.record("ana", "query " + i, List.of("query"));
        }
        assertEquals(SearchFrequency.RECENT_PER_USER, frequency.recent("ana").size());
        assertEquals("query 19", frequency.recent("ana").get(0));
    }

    @Test
    void corruptFrequencyLinesAreSkipped(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("f.tsv");
        Files.writeString(file, "data\t4\nbroken line\nscience\tnot-a-number\n\thealth\n");
        SearchFrequency frequency = new SearchFrequency(file);
        frequency.load();
        assertEquals(4, frequency.count("data"));
        assertEquals(1, frequency.ranking().size());
    }
}
