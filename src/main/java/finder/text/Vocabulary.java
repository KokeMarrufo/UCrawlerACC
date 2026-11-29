package finder.text;

import java.util.Collection;

/**
 * Every word seen in the corpus, kept in two self-implemented structures for two access patterns:
 * an {@link AvlTree} (balanced, ordered dictionary: O(log n) membership for "is this word misspelled?"
 * and in-order iteration for spelling candidates) and a {@link Trie} with corpus counts (prefix
 * completion ranked by frequency, and frequency tie-breaks for spelling suggestions).
 */
public final class Vocabulary {
    private final AvlTree tree = new AvlTree();
    private final Trie trie = new Trie();

    public void add(String word) {
        if (word == null || word.isBlank()) {
            return;
        }
        tree.insert(word);
        trie.insert(word);
    }

    public void addAll(Collection<String> words) {
        if (words == null) {
            return;
        }
        for (String word : words) {
            add(word);
        }
    }

    public void addText(String text) {
        addAll(Tokens.words(text));
    }

    public boolean contains(String word) {
        return word != null && tree.contains(word);
    }

    /** Corpus occurrences of the word. */
    public int count(String word) {
        return trie.count(word);
    }

    public AvlTree tree() {
        return tree;
    }

    public Trie trie() {
        return trie;
    }

    public int size() {
        return tree.size();
    }
}
