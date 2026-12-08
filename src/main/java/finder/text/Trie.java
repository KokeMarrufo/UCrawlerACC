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
    private int nodes = 1; // the root; for the memory comparison with TST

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
                nodes++;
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

    /** Nodes in the trie, root included. Each one holds a 26-slot child array. */
    public int nodeCount() {
        return nodes;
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
        // Only build the word's string when its count can enter the top k
        if (node.count > 0 && (kept.size() < k || node.count >= kept.peek().count())) {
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

    /**
     * Every word within {@code maxDistance} edits of {@code word} (insert, delete, substitute, swap
     * of adjacent letters; see {@link EditDistance}). The walk carries one dynamic-programming row per
     * trie node: a child's row is computed from its parent's row in O(m) for a word of length m, and
     * a subtree is skipped as soon as the smallest value in a row exceeds the limit, because every
     * longer path only adds edits. Words that share a prefix share the rows of that prefix, so the
     * cost is O(m · visited nodes) instead of O(m · n) for every one of the V vocabulary words.
     */
    public List<Match> withinDistance(String word, int maxDistance) {
        List<Match> out = new ArrayList<>();
        if (word == null || word.isEmpty() || !lettersOnly(word) || maxDistance < 0) {
            return out;
        }
        int[] first = new int[word.length() + 1];
        for (int j = 0; j < first.length; j++) {
            first[j] = j;
        }
        StringBuilder path = new StringBuilder();
        for (int slot = 0; slot < ALPHABET; slot++) {
            Node child = root.children[slot];
            if (child != null) {
                path.append((char) ('a' + slot));
                walk(child, (char) ('a' + slot), (char) 0, null, first, word, maxDistance, path, out, null);
                path.setLength(0);
            }
        }
        return out;
    }

    /**
     * Completions of every prefix within {@code maxDistance} edits of the typed prefix ("lern" →
     * "lear…" → learning, learn), the {@code k} most frequent first. When a trie node's path
     * matches the typed prefix, its whole subtree is gathered and the walk does not go below it.
     */
    public List<Match> fuzzyCompletions(String prefix, int maxDistance, int k) {
        List<Match> out = new ArrayList<>();
        if (prefix == null || prefix.isEmpty() || !lettersOnly(prefix) || maxDistance < 0 || k <= 0) {
            return out;
        }
        int[] first = new int[prefix.length() + 1];
        for (int j = 0; j < first.length; j++) {
            first[j] = j;
        }
        Comparator<Match> better = Comparator.comparingInt(Match::count)
                .thenComparing(Comparator.comparingInt(Match::distance).reversed())
                .thenComparing(Comparator.comparing(Match::word).reversed());
        BinaryHeap<Match> kept = new BinaryHeap<>(better.reversed());
        StringBuilder path = new StringBuilder();
        for (int slot = 0; slot < ALPHABET; slot++) {
            Node child = root.children[slot];
            if (child != null) {
                path.append((char) ('a' + slot));
                walk(child, (char) ('a' + slot), (char) 0, null, first, prefix, maxDistance, path, null,
                        new Gather(kept, k, better));
                path.setLength(0);
            }
        }
        while (!kept.isEmpty()) {
            out.add(kept.pop());
        }
        java.util.Collections.reverse(out);
        return out;
    }

    private record Gather(BinaryHeap<Match> kept, int k, Comparator<Match> better) {
        void offer(Match candidate) {
            if (kept.size() < k) {
                kept.push(candidate);
            } else if (better.compare(candidate, kept.peek()) > 0) {
                kept.pop();
                kept.push(candidate);
            }
        }
    }

    /**
     * One step of the row walk. {@code previous} is the row of the parent path, {@code beforePrevious}
     * the grandparent's (needed for adjacent swaps). In word mode ({@code gather == null}) a node whose
     * last cell is within the limit is a match; in prefix mode its whole subtree is offered instead.
     */
    private void walk(Node node, char letter, char previousLetter, int[] beforePrevious, int[] previous,
                      String target, int limit, StringBuilder path, List<Match> words, Gather gather) {
        int n = target.length();
        int[] row = new int[n + 1];
        row[0] = previous[0] + 1;
        int min = row[0];
        for (int j = 1; j <= n; j++) {
            int cost = target.charAt(j - 1) == letter ? 0 : 1;
            int best = Math.min(Math.min(row[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
            if (beforePrevious != null && j > 1
                    && target.charAt(j - 2) == letter && target.charAt(j - 1) == previousLetter) {
                best = Math.min(best, beforePrevious[j - 2] + 1);
            }
            row[j] = best;
            min = Math.min(min, best);
        }
        if (gather != null && row[n] <= limit) {
            offerSubtree(node, path, row[n], gather);
            return;
        }
        if (gather == null && row[n] <= limit && node.count > 0) {
            words.add(new Match(path.toString(), row[n], node.count));
        }
        if (min > limit) {
            return;
        }
        for (int slot = 0; slot < ALPHABET; slot++) {
            Node child = node.children[slot];
            if (child != null) {
                path.append((char) ('a' + slot));
                walk(child, (char) ('a' + slot), letter, previous, row, target, limit, path, words, gather);
                path.setLength(path.length() - 1);
            }
        }
    }

    private void offerSubtree(Node node, StringBuilder path, int distance, Gather gather) {
        if (node.count > 0) {
            gather.offer(new Match(path.toString(), distance, node.count));
        }
        for (int slot = 0; slot < ALPHABET; slot++) {
            Node child = node.children[slot];
            if (child != null) {
                path.append((char) ('a' + slot));
                offerSubtree(child, path, distance, gather);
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

    /** A word found by edit distance: its distance from the target and its corpus count. */
    public record Match(String word, int distance, int count) {}

    private static final class Node {
        private final Node[] children = new Node[ALPHABET];
        private int count;
    }
}
