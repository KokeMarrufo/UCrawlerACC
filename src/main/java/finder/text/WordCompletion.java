package finder.text;

import java.util.ArrayList;
import java.util.List;

/**
 * Completes the last word of the search box from the vocabulary {@link Trie}, most frequent
 * corpus words first. An empty or non-letter prefix returns nothing.
 */
public final class WordCompletion {
    public static final int DEFAULT_LIMIT = 8;
    private final Vocabulary vocabulary;

    public WordCompletion(Vocabulary vocabulary) {
        this.vocabulary = vocabulary;
    }

    public List<String> complete(String prefix) {
        return complete(prefix, DEFAULT_LIMIT);
    }

    public List<String> complete(String prefix, int limit) {
        List<String> words = new ArrayList<>();
        for (Trie.Completion completion : completeWithCounts(prefix, limit)) {
            words.add(completion.word());
        }
        return words;
    }

    public List<Trie.Completion> completeWithCounts(String prefix, int limit) {
        String normalized = normalize(prefix);
        if (normalized.isEmpty() || vocabulary == null || limit <= 0) {
            return List.of();
        }
        return vocabulary.trie().topCompletions(normalized, Math.min(limit, 50));
    }

    public static String normalize(String prefix) {
        if (prefix == null || prefix.isBlank()) {
            return "";
        }
        return Tokens.fold(prefix).replaceAll("[^a-z]", "");
    }
}
