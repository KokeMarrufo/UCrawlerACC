package finder.text;

import finder.rank.BinaryHeap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Prefix tree over lowercase a–z words, with a corpus count on every word node.
 *
 * <p>Word completion walks from the root to the node for the typed prefix (O(prefix length)),
 * then visits only that node's subtree. {@link #topCompletions} keeps the k most frequent words of
 * the subtree in a bounded min-heap, so the search bar suggests "science" before "scientometrics"
 * after typing "sci", instead of listing words alphabetically.
 */
public final class Trie {
    private static final int ALPHABET = 26;

    private final Node root = new Node();
    private int words;

    public void insert(String word) {
        insert(word, 1);
    }

    /** Adds {@code count} occurrences of {@code word}. Words with characters outside a–z are ignored. */
    public void insert(String word, int count) {
        if (word == null || word.isEmpty() || count <= 0 || !lettersOnly(word)) {
            return;
        }
        Node node = root;
        for (int i = 0; i < word.length(); i++) {
            int slot = word.charAt(i) - 'a';
            if (node.children[slot] == null) {
                node.children[slot] = new Node();
            }
            node = node.children[slot];
        }
        if (node.count == 0) {
            words++;
        }
        node.count += count;
    }

    public boolean contains(String word) {
        return count(word) > 0;
    }

    /** How many times the word was inserted; 0 when it is absent. */
    public int count(String word) {
        Node node = find(word);
        return node == null ? 0 : node.count;
    }

    public int size() {
        return words;
    }

    /** Every word that starts with the prefix, in alphabetical order (the children array is ordered a–z). */
    public List<String> wordsWithPrefix(String prefix, int limit) {
        List<String> out = new ArrayList<>();
        Node start = find(prefix);
        if (start == null || limit <= 0) {
            return out;
        }
        collect(start, new StringBuilder(prefix), out, limit);
        return out;
    }

    /**
     * The {@code k} most frequent words under the prefix, most frequent first; ties go to the
     * shorter word, then alphabetical order. The heap never holds more than {@code k} entries.
     */
    public List<Completion> topCompletions(String prefix, int k) {
        List<Completion> out = new ArrayList<>();
        Node start = find(prefix);
        if (start == null || k <= 0) {
            return out;
        }
        Comparator<Completion> better = Comparator.comparingInt(Completion::count)
                .thenComparing(Comparator.comparingInt((Completion c) -> c.word().length()).reversed())
                .thenComparing(Comparator.comparing(Completion::word).reversed());
        // Max-heap on "worse", so the root is the weakest of the k kept so far.
        BinaryHeap<Completion> kept = new BinaryHeap<>(better.reversed());
        gatherTop(start, new StringBuilder(prefix), kept, k, better);
        while (!kept.isEmpty()) {
            out.add(kept.pop());
        }
        java.util.Collections.reverse(out);
        return out;
    }

    private void gatherTop(Node node, StringBuilder path, BinaryHeap<Completion> kept, int k, Comparator<Completion> better) {
        if (node.count > 0) {
            Completion candidate = new Completion(path.toString(), node.count);
            if (kept.size() < k) {
                kept.push(candidate);
            } else if (better.compare(candidate, kept.peek()) > 0) {
                kept.pop();
                kept.push(candidate);
            }
        }
        for (int slot = 0; slot < ALPHABET; slot++) {
            Node child = node.children[slot];
            if (child != null) {
                path.append((char) ('a' + slot));
                gatherTop(child, path, kept, k, better);
                path.setLength(path.length() - 1);
            }
        }
    }

    private void collect(Node node, StringBuilder path, List<String> out, int limit) {
        if (out.size() >= limit) {
            return;
        }
        if (node.count > 0) {
            out.add(path.toString());
        }
        for (int slot = 0; slot < ALPHABET && out.size() < limit; slot++) {
            Node child = node.children[slot];
            if (child != null) {
                path.append((char) ('a' + slot));
                collect(child, path, out, limit);
                path.setLength(path.length() - 1);
            }
        }
    }

    private Node find(String prefix) {
        if (prefix == null || !lettersOnly(prefix)) {
            return null;
        }
        Node node = root;
        for (int i = 0; i < prefix.length() && node != null; i++) {
            node = node.children[prefix.charAt(i) - 'a'];
        }
        return node;
    }

    private static boolean lettersOnly(String word) {
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c < 'a' || c > 'z') {
                return false;
            }
        }
        return true;
    }

    public record Completion(String word, int count) {}

    private static final class Node {
        private final Node[] children = new Node[ALPHABET];
        private int count;
    }
}
