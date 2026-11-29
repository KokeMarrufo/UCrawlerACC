package finder.text;

import finder.rank.MergeSort;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Spelling suggestions from the corpus vocabulary, by edit distance (with adjacent swaps).
 *
 * <ul>
 *   <li><b>Is the word known?</b> One O(log V) lookup in the AVL tree ({@link Vocabulary#contains}).</li>
 *   <li><b>Which words are close?</b> {@link Trie#withinDistance}: a depth-first walk of the trie that
 *       carries one edit-distance row per node and abandons a branch once every cell of its row is
 *       over the limit. Candidates are within distance 2, or 1 for words of four letters or fewer,
 *       where two edits change the word completely.</li>
 *   <li><b>Order.</b> Closer words first; among equally close words the more frequent one, so
 *       "scince" suggests "science" before "since".</li>
 *   <li><b>Typos inside the corpus.</b> The vocabulary is built from real pages, so their typos are
 *       "known" words too ("busiess" occurs once). A word seen at most {@value #SUSPECT_MAX_COUNT}
 *       times is suspect when a non-stopword within the same distance is at least
 *       {@value #SUSPECT_RATIO}× more frequent; that word is offered as the fix.</li>
 * </ul>
 */
public final class SpellChecker {
    public static final int MAX_DISTANCE = 2;
    public static final int SUSPECT_MAX_COUNT = 2;
    public static final int SUSPECT_RATIO = 20;
    private static final Comparator<Suggestion> ORDER = Comparator.comparingInt(Suggestion::distance)
            .thenComparing(Comparator.comparingInt(Suggestion::frequency).reversed())
            .thenComparing(Suggestion::word);

    private final Vocabulary vocabulary;

    public SpellChecker(Vocabulary vocabulary) {
        this.vocabulary = vocabulary;
    }

    public List<Suggestion> suggest(String word) {
        return suggest(word, MAX_DISTANCE, 8);
    }

    public List<Suggestion> suggest(String word, int maxDistance, int limit) {
        List<Suggestion> found = new ArrayList<>();
        String needle = normalize(word);
        if (needle == null || vocabulary == null || limit <= 0) {
            return found;
        }
        for (Trie.Match match : vocabulary.trie().withinDistance(needle, allowedDistance(needle, maxDistance))) {
            if (!match.word().equals(needle)) {
                found.add(new Suggestion(match.word(), match.distance(), match.count()));
            }
        }
        return first(MergeSort.sort(found, ORDER), limit);
    }

    /**
     * The same answer as {@link #suggest(String, int, int)} by brute force: every vocabulary word, in
     * AVL order, against the banded distance. O(V·m·k) for V words; kept to check the trie walk.
     */
    public List<Suggestion> suggestByScanning(String word, int maxDistance, int limit) {
        List<Suggestion> found = new ArrayList<>();
        String needle = normalize(word);
        if (needle == null || vocabulary == null || limit <= 0) {
            return found;
        }
        int allowed = allowedDistance(needle, maxDistance);
        vocabulary.tree().forEachInOrder(candidate -> {
            if (!candidate.equals(needle)) {
                int distance = EditDistance.distance(needle, candidate, allowed);
                if (distance <= allowed) {
                    found.add(new Suggestion(candidate, distance, vocabulary.count(candidate)));
                }
            }
        });
        return first(MergeSort.sort(found, ORDER), limit);
    }

    /** True when the word is in the dictionary (AVL lookup). */
    public boolean known(String word) {
        return vocabulary != null && word != null && vocabulary.contains(word.toLowerCase(Locale.ROOT));
    }

    /**
     * For a rare corpus word, the much more frequent word it is probably a typo of ("busiess" →
     * "business"); null when the word is unknown, common, or has no such neighbour.
     */
    public Suggestion likelyIntended(String word) {
        String needle = normalize(word);
        if (needle == null || vocabulary == null || Tokens.isStopword(needle)) {
            return null;
        }
        int count = vocabulary.count(needle);
        if (count == 0 || count > SUSPECT_MAX_COUNT) {
            return null;
        }
        for (Suggestion option : suggest(needle, MAX_DISTANCE, 20)) {
            if (!Tokens.isStopword(option.word()) && option.frequency() >= SUSPECT_RATIO * count) {
                return option;
            }
        }
        return null;
    }

    /** The best replacement for one word, or null when it looks right. */
    public Suggestion fix(String word) {
        if (word == null || Tokens.isStopword(word)) {
            return null;
        }
        if (known(word)) {
            return likelyIntended(word);
        }
        List<Suggestion> options = suggest(word, MAX_DISTANCE, 1);
        return options.isEmpty() ? null : options.get(0);
    }

    /**
     * "Did you mean": replaces each unknown or suspect query word with its best suggestion. Returns
     * null when every word looks right or no doubtful word has a suggestion.
     */
    public Correction correct(List<String> queryWords) {
        if (queryWords == null || queryWords.isEmpty()) {
            return null;
        }
        List<String> corrected = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        for (String word : queryWords) {
            Suggestion fix = fix(word);
            if (fix == null) {
                corrected.add(word);
            } else {
                corrected.add(fix.word());
                changed.add(word);
            }
        }
        return changed.isEmpty() ? null : new Correction(String.join(" ", corrected), changed);
    }

    private static int allowedDistance(String needle, int maxDistance) {
        return needle.length() <= 4 ? Math.min(1, maxDistance) : maxDistance;
    }

    private static String normalize(String word) {
        if (word == null || word.isBlank()) {
            return null;
        }
        String needle = Tokens.fold(word.trim()).replaceAll("[^a-z]", "");
        return needle.length() < 2 ? null : needle;
    }

    private static <T> List<T> first(List<T> items, int limit) {
        return items.size() > limit ? new ArrayList<>(items.subList(0, limit)) : items;
    }

    public record Suggestion(String word, int distance, int frequency) {}

    /** A corrected query and the original words that were replaced. */
    public record Correction(String query, List<String> replaced) {}
}
