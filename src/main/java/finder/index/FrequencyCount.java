package finder.index;

import finder.rank.BinaryHeap;
import finder.text.Tokens;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Frequency count: how many times a word occurs on one program page (one URL), read from the
 * inverted index, plus the most frequent content words of a page for the "page insights" panel.
 * An unknown page is an error, not a count of zero.
 */
public final class FrequencyCount {
    private final InvertedIndex index;

    public FrequencyCount(InvertedIndex index) {
        this.index = index;
    }

    public Result count(String word, String docId) {
        if (docId == null || docId.isBlank() || index == null || !index.knows(docId)) {
            return Result.error("That page is not in the index.");
        }
        if (word == null || word.isBlank()) {
            return Result.error("Enter a word to count.");
        }
        List<String> tokens = Tokens.words(word);
        if (tokens.size() != 1) {
            return Result.error("Count one word at a time (letters only, at least two).");
        }
        return Result.ok(tokens.get(0), index.frequency(tokens.get(0), docId));
    }

    /** Per-term counts for a result card: "machine ×12, learning ×9". */
    public Map<String, Integer> counts(List<String> terms, String docId) {
        Map<String, Integer> out = new java.util.LinkedHashMap<>();
        if (terms == null) {
            return out;
        }
        for (String term : terms) {
            out.put(term, index.frequency(term, docId));
        }
        return out;
    }

    /**
     * The k most frequent non-stopword words of a text. Counting is one pass with a hash map;
     * the top k come out of a heap built bottom-up from the counts.
     */
    public static List<WordCount> topWords(String text, int k) {
        Map<String, Integer> counts = new HashMap<>();
        for (String word : Tokens.words(text)) {
            if (word.length() > 2 && !Tokens.isStopword(word)) {
                counts.merge(word, 1, Integer::sum);
            }
        }
        List<WordCount> all = new ArrayList<>();
        counts.forEach((word, count) -> all.add(new WordCount(word, count)));
        Comparator<WordCount> order = Comparator.comparingInt(WordCount::count)
                .thenComparing(Comparator.comparing(WordCount::word).reversed());
        return BinaryHeap.of(all, order).popTop(k);
    }

    public record WordCount(String word, int count) {}

    public record Result(boolean ok, String word, int count, String error) {
        public static Result ok(String word, int count) {
            return new Result(true, word, count, "");
        }

        public static Result error(String error) {
            return new Result(false, "", 0, error);
        }
    }
}
