package finder.text;

import finder.universities.Corpus;
import finder.portal.SearchService;
import finder.index.SearchFrequency;
import finder.index.FrequencyCount;
import finder.universities.SearchDocument;
import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class FrequencyIntegrationTest {
    @Test
    void portalCountsAgreeWithTheIndexForEveryBundledProgram(@TempDir Path dir) {
        SearchDocument sample = new SearchDocument("sample", "toronto", "Example", "",
                "Computer,COMPUTER computers coMputer.", SearchDocument.TextSource.PAGE_SNAPSHOT, "", "");
        FrequencyCount counter = new FrequencyCount(Corpus.of(List.of(), List.of(), List.of(sample)));
        assertEquals(3, counter.count("computer", "sample").count());
        assertEquals(Map.of("computer", 3, "computers", 1), counter.counts(List.of("computer", "computers"), "sample"));
        Corpus corpus = Corpus.load(Path.of("data"));
        SearchService search = new SearchService(corpus, new SearchFrequency(dir.resolve("history.tsv")));
        assertEquals(408, corpus.documents().size());
        for (var document : corpus.documents()) {
            for (String word : List.of("research", "computer", "the", "zzmissingzz")) {
                int expected = Collections.frequency(Tokens.words(document.text()), word);
                assertEquals(expected, search.frequency(word, document.docId()).count(), document.docId());
                assertEquals(expected, corpus.index().frequency(word, document.docId()), document.docId());
            }
        }
        assertFalse(search.frequency("!!!", "UTFC27E12259").ok());
        assertFalse(search.frequency("computer", "missing").ok());
        var results = search.search(new SearchService.Request("computer", "toronto", null,
                SearchService.Sort.RELEVANCE, false, 1, false));
        var card = results.hits().stream().filter(hit -> hit.document().docId().equals("UTFC27E12259"))
                .findFirst().orElseThrow();
        assertEquals(7, card.termCounts().get("computer"));
        assertEquals(7, search.frequency("COMPUTER", "UTFC27E12259").count());
    }
}
