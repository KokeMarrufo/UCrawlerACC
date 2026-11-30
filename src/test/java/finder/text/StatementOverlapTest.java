package finder.text;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class StatementOverlapTest {
    private static List<String> w(String text) {
        return StatementOverlap.words(StatementOverlap.tokens(text));
    }

    @Test
    void lcsCountsWordsSharedInOrder() {
        assertEquals(3, StatementOverlap.lcsLength(w("a b c d"), w("a c d")));
        assertEquals(0, StatementOverlap.lcsLength(w("one two"), w("three four")));
        assertEquals(4, StatementOverlap.lcsLength(w("x a y b z c w d"), w("a b c d")));
        assertEquals(0, StatementOverlap.lcsLength(List.of(), w("a b")));
    }

    @Test
    void kmpFindsEveryOccurrenceIncludingOverlaps() {
        assertEquals(List.of(0, 1), StatementOverlap.findAll(w("go go go go"), w("go go go")));
        assertEquals(List.of(1, 5), StatementOverlap.findAll(w("we like data and we like data science"), w("like data")));
        assertEquals(List.of(), StatementOverlap.findAll(w("short"), w("much longer pattern")));
    }

    @Test
    void copiedRunsKeepTheLongestNonOverlappingPassages() {
        List<String> a = w("my own start then the quick brown fox jumps over the lazy dog today and my own ending here");
        List<String> b = w("intro text the quick brown fox jumps over the lazy dog today more text");
        List<StatementOverlap.Run> runs = StatementOverlap.copiedRuns(a, b, 8);
        assertEquals(1, runs.size());
        assertEquals(4, runs.get(0).startA());
        assertEquals(2, runs.get(0).startB());
        assertEquals(10, runs.get(0).length());
        assertTrue(StatementOverlap.copiedRuns(a, b, 11).isEmpty());
    }

    @Test
    void shortSharedPhrasesAreNotFlagged() {
        String a = "I want to join the Master of Data Science at UBC because my work in retail forecasting showed me "
                + "how much I still have to learn about experimental design.";
        String b = "Since finishing my biology degree I have analysed field surveys, and the Master of Data Science at UBC "
                + "would give me the programming depth that ecology research now expects.";
        StatementOverlap.Result result = StatementOverlap.compare(w(a), w(b));
        assertFalse(result.flagsStatement(), "shared program name only: " + result);
        assertFalse(result.flagsPage());
        assertTrue(result.percent() < StatementOverlap.FLAG_PERCENT);
    }

    @Test
    void aCopiedStatementIsFlaggedWithItsShare() {
        String a = "I studied statistics and spent two years as a data analyst at a health insurer where I built claim "
                + "forecasting models in Python and SQL.";
        String b = "I studied engineering and spent two years as a data analyst at a health insurer where I built claim "
                + "forecasting models in Python and SQL.";
        StatementOverlap.Result result = StatementOverlap.compare(w(a), w(b));
        assertTrue(result.flagsStatement());
        assertEquals(96, result.percent());
        assertEquals(22, result.longestRun());
    }

    @Test
    void aPastedLinkIsOneWord() {
        assertEquals(List.of("see", "https://www.grad.ubc.ca/prospective-students/apply", "now"),
                w("See https://www.grad.ubc.ca/prospective-students/apply now"));
        assertEquals(List.of("write", "to", "grad@uwindsor.ca"), w("Write to grad@uwindsor.ca"));
    }

    @Test
    void highlightsMapCopiedWordsBackToTheOriginalCharacters() {
        String text = "Intro. The quick brown fox jumps over the lazy dog today! The end.";
        List<StatementOverlap.Token> tokens = StatementOverlap.tokens(text);
        List<String> source = w("x y the quick brown fox jumps over the lazy dog today z");
        StatementOverlap.Result result = StatementOverlap.compare(StatementOverlap.words(tokens), source);
        List<int[]> ranges = StatementOverlap.highlights(tokens, result.runs());
        assertEquals(1, ranges.size());
        assertEquals("The quick brown fox jumps over the lazy dog today", text.substring(ranges.get(0)[0], ranges.get(0)[1]));
    }
}
