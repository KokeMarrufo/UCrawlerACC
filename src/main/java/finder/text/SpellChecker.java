package finder.text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Spelling suggestions from the corpus vocabulary, by edit distance.
 *
 * <p>A word is "misspelled" when the AVL dictionary does not contain it. Candidates are every
 * vocabulary word within distance 2 (distance 1 for words of four letters or fewer, where two
 * edits change the word completely). Closer words come first; among equally close words the one
 * that occurs more often in the corpus wins, so "scince" suggests "science" before "since".
 */
public final class SpellChecker {
    public static final int MAX_DISTANCE = 2;
    private final Vocabulary vocabulary;

    public SpellChecker(Vocabulary vocabulary) {
        this.vocabulary = vocabulary;
    }

    public List<Suggestion> suggest(String word) {
        return suggest(word, MAX_DISTANCE, 8);
    }

    public List<Suggestion> suggest(String word, int maxDistance, int limit) {
        List<Suggestion> found = new ArrayList<>();
        if (word == null || word.isBlank() || vocabulary == null || limit <= 0) {
            return found;
        }
        String needle = Tokens.fold(word.trim()).replaceAll("[^a-z]", "");
        if (needle.length() < 2) {
            return found;
        }
        int allowed = needle.length() <= 4 ? Math.min(1, maxDistance) : maxDistance;
        vocabulary.tree().forEachInOrder(candidate -> {
            if (candidate.equals(needle)) {
                return;
            }
            int distance = EditDistance.distance(needle, candidate, allowed);
            if (distance <= allowed) {
                found.add(new Suggestion(candidate, distance, vocabulary.count(candidate)));
            }
        });
        found.sort(Comparator.comparingInt(Suggestion::distance)
                .thenComparing(Comparator.comparingInt(Suggestion::frequency).reversed())
                .thenComparing(Suggestion::word));
        return found.size() > limit ? new ArrayList<>(found.subList(0, limit)) : found;
    }

    public boolean known(String word) {
        return vocabulary != null && word != null && vocabulary.contains(word.toLowerCase(Locale.ROOT));
    }

    /**
     * "Did you mean": replaces each unknown query word with its best suggestion. Returns null
     * when every word is already known or no unknown word has a suggestion.
     */
    public Correction correct(List<String> queryWords) {
        if (queryWords == null || queryWords.isEmpty()) {
            return null;
        }
        List<String> corrected = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        for (String word : queryWords) {
            if (known(word) || Tokens.isStopword(word)) {
                corrected.add(word);
                continue;
            }
            List<Suggestion> options = suggest(word, MAX_DISTANCE, 1);
            if (options.isEmpty()) {
                corrected.add(word);
            } else {
                corrected.add(options.get(0).word());
                changed.add(word);
            }
        }
        return changed.isEmpty() ? null : new Correction(String.join(" ", corrected), changed);
    }

    public record Suggestion(String word, int distance, int frequency) {}

    /** A corrected query and the original words that were replaced. */
    public record Correction(String query, List<String> replaced) {}
}
