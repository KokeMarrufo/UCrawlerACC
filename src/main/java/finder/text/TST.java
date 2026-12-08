package finder.text;

import finder.rank.BinaryHeap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/*************************************************************************
 *  Ternary search trie (TST) from the COMP 8547 lab (Sedgewick and Wayne's TST), adapted to hold
 *  vocabulary words with their corpus counts, so it can be measured against {@link Trie} for word
 *  completion ({@link finder.analysis.TrieBenchmark}).
 *
 *  Adapted:
 *    - the value is a word count (an int, 0 = no word ends here) instead of a generic Value, so
 *      counting a word (the lab's putCount) needs no unchecked casts;
 *    - java.util lists replace algs4's Queue, and the StdOut test client is gone;
 *    - put/get reject null and empty keys the same way;
 *    - added: add(word, n), topCompletions(prefix, k) ranked like Trie's, nodeCount(), height()
 *      and nodesVisited(key) for the measurements.
 *
 *  Optimized (measured with TrieBenchmark):
 *    - insert walks the tree once: the lab's put called contains() first, a second full walk;
 *    - get and insert are loops instead of recursion;
 *    - balance() rebuilds the trie so each set of sibling letters is a BST balanced by the number
 *      of words below each letter, whatever order the words came in;
 *    - topCompletions only builds a word's string when its count can enter the top k.
 *
 *  Remarks
 *  --------
 *    - can't use a key that is the empty string ""
 *
 *************************************************************************/

public class TST {
    private int N;       // size: number of distinct words
    private Node root;   // root of TST
    private int nodes;   // number of nodes, for the memory comparison (added)

    private static class Node {
        private char c;                 // character
        private Node left, mid, right;  // left, middle, and right subtries
        private int count;              // times the word ending here was added; 0 = no word (adapted)
    }

    // return number of distinct words
    public int size() {
        return N;
    }

   /**************************************************************
    * Is string key in the symbol table?
    **************************************************************/
    public boolean contains(String key) {
        return get(key) > 0;
    }

    // The word's count, 0 when absent (adapted: was the generic value, or null)
    public int get(String key) {
        check(key);
        Node x = get(root, key, 0);
        if (x == null) return 0;
        return x.count;
    }

    // return subtrie corresponding to given key (optimized: a loop instead of recursion)
    private Node get(Node x, String key, int d) {
        while (x != null) {
            char c = key.charAt(d);
            if      (c < x.c)                x = x.left;
            else if (c > x.c)                x = x.right;
            else if (d < key.length() - 1) { x = x.mid; d++; }
            else                             return x;
        }
        return null;
    }


   /**************************************************************
    * Insert string s into the symbol table.
    **************************************************************/
    // Sets the word's count (adapted: was put(s, val))
    public void put(String s, int count) {
        check(s);
        if (count <= 0) throw new IllegalArgumentException("count must be >= 1");
        Node x = node(s);
        if (x.count == 0) N++;
        x.count = count;
    }

    // One more occurrence of s (the lab's counting put)
    public void put(String s) {
        add(s, 1);
    }

    // n more occurrences of s, like Trie.insert(word, count) (added)
    public void add(String s, int n) {
        check(s);
        if (n <= 0) return;
        Node x = node(s);
        if (x.count == 0) N++;   // new key -> n, seen again -> +n
        x.count += n;
    }

    /**
     * The node where s ends, creating the missing nodes on the way. One walk down the tree: the
     * lab's put first called contains(s), which walked it a second time (optimized).
     */
    private Node node(String s) {
        if (root == null) root = newNode(s.charAt(0));
        Node x = root;
        int d = 0;
        while (true) {
            char c = s.charAt(d);
            if (c < x.c) {
                if (x.left == null) x.left = newNode(c);
                x = x.left;
            } else if (c > x.c) {
                if (x.right == null) x.right = newNode(c);
                x = x.right;
            } else if (d < s.length() - 1) {
                d++;
                if (x.mid == null) x.mid = newNode(s.charAt(d));
                x = x.mid;
            } else {
                return x;
            }
        }
    }

    private Node newNode(char c) {
        Node x = new Node();
        x.c = c;
        nodes++;
        return x;
    }

    private static void check(String key) {
        if (key == null) throw new NullPointerException();
        if (key.length() == 0) throw new IllegalArgumentException("key must have length >= 1");
    }

   /**************************************************************
    * Find and return longest prefix of s in TST
    **************************************************************/
    public String longestPrefixOf(String s) {
        if (s == null || s.length() == 0) return null;
        int length = 0;
        Node x = root;
        int i = 0;
        while (x != null && i < s.length()) {
            char c = s.charAt(i);
            if      (c < x.c) x = x.left;
            else if (c > x.c) x = x.right;
            else {
                i++;
                if (x.count > 0) length = i;
                x = x.mid;
            }
        }
        return s.substring(0, length);
    }

    // all keys in symbol table, in alphabetical order
    public List<String> keys() {
        List<String> queue = new ArrayList<>();
        collect(root, "", queue);
        return queue;
    }

    // all keys starting with given prefix
    public List<String> prefixMatch(String prefix) {
        check(prefix);
        List<String> queue = new ArrayList<>();
        Node x = get(root, prefix, 0);
        if (x == null) return queue;
        if (x.count > 0) queue.add(prefix);
        collect(x.mid, prefix, queue);
        return queue;
    }

    // all keys in subtrie rooted at x with given prefix
    private void collect(Node x, String prefix, List<String> queue) {
        if (x == null) return;
        collect(x.left,  prefix,       queue);
        if (x.count > 0) queue.add(prefix + x.c);
        collect(x.mid,   prefix + x.c, queue);
        collect(x.right, prefix,       queue);
    }


    // return all keys matching given wildcard pattern
    public List<String> wildcardMatch(String pat) {
        check(pat);
        List<String> queue = new ArrayList<>();
        collect(root, "", 0, pat, queue);
        return queue;
    }

    private void collect(Node x, String prefix, int i, String pat, List<String> q) {
        if (x == null) return;
        char c = pat.charAt(i);
        if (c == '.' || c < x.c) collect(x.left, prefix, i, pat, q);
        if (c == '.' || c == x.c) {
            if (i == pat.length() - 1 && x.count > 0) q.add(prefix + x.c);
            if (i < pat.length() - 1) collect(x.mid, prefix + x.c, i+1, pat, q);
        }
        if (c == '.' || c > x.c) collect(x.right, prefix, i, pat, q);
    }

   /**************************************************************
    * Added for word completion and the measurements
    **************************************************************/

    /**
     * The k most frequent words starting with the prefix, most frequent first; ties go to the
     * shorter word, then alphabetical order (the same ranking as {@link Trie#topCompletions}).
     * Finds the prefix's node, then visits only its middle subtrie, keeping the best k in a bounded
     * min-heap.
     */
    public List<Trie.Completion> topCompletions(String prefix, int k) {
        List<Trie.Completion> out = new ArrayList<>();
        if (prefix == null || prefix.isEmpty() || k <= 0) return out;
        Node x = get(root, prefix, 0);
        if (x == null) return out;
        Comparator<Trie.Completion> better = Comparator.comparingInt(Trie.Completion::count)
                .thenComparing(Comparator.comparingInt((Trie.Completion t) -> t.word().length()).reversed())
                .thenComparing(Comparator.comparing(Trie.Completion::word).reversed());
        // Max-heap on "worse", so the root is the weakest of the k kept so far
        BinaryHeap<Trie.Completion> kept = new BinaryHeap<>(better.reversed());
        if (x.count > 0) offer(new Trie.Completion(prefix, x.count), kept, k, better);
        gatherTop(x.mid, new StringBuilder(prefix), kept, k, better);
        while (!kept.isEmpty()) out.add(kept.pop());
        java.util.Collections.reverse(out);
        return out;
    }

    private void gatherTop(Node x, StringBuilder path, BinaryHeap<Trie.Completion> kept, int k,
                           Comparator<Trie.Completion> better) {
        if (x == null) return;
        gatherTop(x.left, path, kept, k, better);          // siblings: same position, smaller char
        path.append(x.c);
        // Only build the word's string when its count can enter the top k (optimized)
        if (x.count > 0 && (kept.size() < k || x.count >= kept.peek().count())) {
            offer(new Trie.Completion(path.toString(), x.count), kept, k, better);
        }
        gatherTop(x.mid, path, kept, k, better);           // next position of the word
        path.setLength(path.length() - 1);
        gatherTop(x.right, path, kept, k, better);         // siblings: same position, larger char
    }

    private static void offer(Trie.Completion candidate, BinaryHeap<Trie.Completion> kept, int k,
                              Comparator<Trie.Completion> better) {
        if (kept.size() < k) {
            kept.push(candidate);
        } else if (better.compare(candidate, kept.peek()) > 0) {
            kept.pop();
            kept.push(candidate);
        }
    }

    /**
     * Rebuilds the trie from its own words so that each set of sibling letters (the left/right
     * links at one position) is a BST balanced by weight: the letter that holds the middle word
     * goes on top, so letters that start many words (s, c, p) sit near the top and lookups of
     * the average word take fewer steps (optimized). The words, counts and completions do not
     * change; only the shape does. Inserting words in alphabetical order otherwise chains
     * siblings through right links, up to 26 comparisons per position. O(n) for n nodes, after
     * one in-order walk.
     */
    public void balance() {
        List<String> words = new ArrayList<>(N);
        List<Integer> counts = new ArrayList<>(N);
        collectCounts(root, new StringBuilder(), words, counts);
        nodes = 0;
        root = build(words, counts, 0, words.size(), 0);
    }

    private void collectCounts(Node x, StringBuilder path, List<String> words, List<Integer> counts) {
        if (x == null) return;
        collectCounts(x.left, path, words, counts);
        path.append(x.c);
        if (x.count > 0) {
            words.add(path.toString());
            counts.add(x.count);
        }
        collectCounts(x.mid, path, words, counts);
        path.setLength(path.length() - 1);
        collectCounts(x.right, path, words, counts);
    }

    // words[lo, hi) are in order, share their first d characters and are all longer than d
    private Node build(List<String> words, List<Integer> counts, int lo, int hi, int d) {
        if (lo >= hi) return null;
        List<int[]> groups = new ArrayList<>(); // [first, end) of each run with the same char at d
        int start = lo;
        for (int i = lo + 1; i <= hi; i++) {
            if (i == hi || words.get(i).charAt(d) != words.get(start).charAt(d)) {
                groups.add(new int[] {start, i});
                start = i;
            }
        }
        return siblings(words, counts, groups, 0, groups.size(), d);
    }

    // The letter holding the middle word becomes the node; smaller letters go left, larger right
    private Node siblings(List<String> words, List<Integer> counts, List<int[]> groups, int gLo, int gHi, int d) {
        if (gLo >= gHi) return null;
        int middleWord = (groups.get(gLo)[0] + groups.get(gHi - 1)[1] - 1) >>> 1;
        int m = gLo;
        while (groups.get(m)[1] <= middleWord) m++;
        int first = groups.get(m)[0];
        int end = groups.get(m)[1];
        Node x = newNode(words.get(first).charAt(d));
        if (words.get(first).length() == d + 1) {   // the word that ends here sorts first
            x.count = counts.get(first);
            first++;
        }
        x.mid = build(words, counts, first, end, d + 1);
        x.left = siblings(words, counts, groups, gLo, m, d);
        x.right = siblings(words, counts, groups, m + 1, gHi, d);
        return x;
    }

    // Number of nodes (one per character per distinct branch)
    public int nodeCount() {
        return nodes;
    }

    // Longest root-to-node path, counting left, middle and right links
    public int height() {
        return height(root);
    }

    private int height(Node x) {
        if (x == null) return 0;
        return 1 + Math.max(height(x.mid), Math.max(height(x.left), height(x.right)));
    }

    /**
     * Nodes visited (character comparisons) to find the key, hit or miss. A standard trie visits
     * exactly one node per character; here left/right steps among siblings come on top.
     */
    public int nodesVisited(String key) {
        check(key);
        int visited = 0;
        Node x = root;
        int d = 0;
        while (x != null) {
            visited++;
            char c = key.charAt(d);
            if      (c < x.c)                x = x.left;
            else if (c > x.c)                x = x.right;
            else if (d < key.length() - 1) { x = x.mid; d++; }
            else                             break;
        }
        return visited;
    }
}
