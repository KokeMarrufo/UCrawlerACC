package finder.analysis;

import finder.AppConfig;
import finder.index.RedBlackTree;
import finder.text.AvlTree;
import finder.text.Tokens;
import finder.universities.Corpus;
import finder.universities.SearchDocument;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Search frequency: the red-black tree the portal uses ({@link RedBlackTree}, adapted from the
 * course lab) versus the spell checker's AVL tree ({@link AvlTree}), which has the same
 * word → count operations. This is a measurement, not a portal feature.
 *
 * <pre>mvn -q compile exec:java -Dexec.mainClass=finder.analysis.SearchTreeBenchmark</pre>
 *
 * There is no real search log to replay, so it simulates one: each searched word is a random word
 * occurrence from the corpus, so common words are searched more often, and stopwords are skipped
 * as the portal skips them. Both trees then do what {@code SearchFrequency} does:
 * <ul>
 *   <li>record searches: look the word up and store count + 1;</li>
 *   <li>load the saved file after a restart: words inserted most searched first;</li>
 *   <li>count(word) lookups;</li>
 *   <li>prune: delete words that should no longer be counted.</li>
 * </ul>
 */
public final class SearchTreeBenchmark {
    private static final int SEARCHED_WORDS = 300_000; // simulated searched words (a 2-word query is 2)
    private static final int PRUNE_EVERY = 5;          // prune deletes about one word in five

    private SearchTreeBenchmark() {}

    public static void main(String[] args) throws InterruptedException {
        Corpus corpus = Corpus.load(AppConfig.dataDir(), AppConfig.pagesDir());
        List<String> occurrences = new ArrayList<>();
        for (SearchDocument document : corpus.documents()) {
            for (String word : Tokens.words(document.text())) {
                if (Measure.lettersOnly(word) && !Tokens.isStopword(word)) {
                    occurrences.add(word);
                }
            }
        }
        if (occurrences.isEmpty()) {
            System.out.println("No documents loaded. Nothing to measure.");
            return;
        }
        Random random = new Random(8547);
        List<String> searches = new ArrayList<>(SEARCHED_WORDS);
        for (int i = 0; i < SEARCHED_WORDS; i++) {
            searches.add(occurrences.get(random.nextInt(occurrences.size())));
        }

        // 1. Record every search, as SearchFrequency.record does
        AvlTree avl = new AvlTree();
        RedBlackTree redBlack = new RedBlackTree();
        record(avl, searches);
        record(redBlack, searches);
        List<String> words = redBlack.keys();                 // distinct searched words, alphabetical
        List<String> fileOrder = mostSearchedFirst(redBlack); // the order search-frequency.tsv is saved in

        System.out.println("Search frequency: AVL tree vs red-black tree (lab), word -> count");
        System.out.printf("simulated searches: %,d searched words drawn from %,d corpus word occurrences (stopwords skipped)%n",
                searches.size(), occurrences.size());
        System.out.printf("distinct searched words: %,d%n%n", words.size());
        boolean sameCounts = avl.allWords().equals(words) && avl.counts().equals(redBlack.values());
        System.out.printf("same answers: words and counts %s; AVL rules %s, red-black rules %s%n%n",
                sameCounts ? "equal" : "DIFFER", avl.isBalanced() ? "hold" : "BROKEN", redBlack.isValid() ? "hold" : "BROKEN");

        // 2. Shape
        header("shape after recording");
        row("height (nodes)", avl.height(), redBlack.height());
        row("height bound for n words", avlBound(words.size()), redBlackBound(words.size()));
        row("nodes visited per lookup, avg", average(avl, words), average(redBlack, words));
        row("nodes visited per lookup, max", max(avl, words), max(redBlack, words));
        row("rotations while recording", avl.rotations(), redBlack.rotations());
        System.out.println();

        // 3. Rotations and shape for the other ways the tree is filled
        AvlTree avlLoaded = load(new AvlTree(), fileOrder, redBlack);
        RedBlackTree rbLoaded = load(new RedBlackTree(), fileOrder, redBlack);
        AvlTree avlSorted = load(new AvlTree(), words, redBlack);
        RedBlackTree rbSorted = load(new RedBlackTree(), words, redBlack);
        header("rotations / height when loading");
        row("restart: most searched first", avlLoaded.rotations(), rbLoaded.rotations());
        row("  height", avlLoaded.height(), rbLoaded.height());
        row("  nodes visited per lookup, avg", average(avlLoaded, words), average(rbLoaded, words));
        row("alphabetical (BST worst case)", avlSorted.rotations(), rbSorted.rotations());
        row("  height", avlSorted.height(), rbSorted.height());
        row("  nodes visited per lookup, avg", average(avlSorted, words), average(rbSorted, words));
        AvlTree avlPruned = load(new AvlTree(), fileOrder, redBlack);
        RedBlackTree rbPruned = load(new RedBlackTree(), fileOrder, redBlack);
        long avlBefore = avlPruned.rotations();
        long rbBefore = rbPruned.rotations();
        int pruned = avlPruned.removeIf(SearchTreeBenchmark::pruned);
        rbPruned.removeIf(SearchTreeBenchmark::pruned);
        row("prune " + pruned + " words: rotations", avlPruned.rotations() - avlBefore, rbPruned.rotations() - rbBefore);
        System.out.printf("  after prune: AVL rules %s, red-black rules %s, same words %s%n%n",
                avlPruned.isBalanced() ? "hold" : "BROKEN", rbPruned.isValid() ? "hold" : "BROKEN",
                avlPruned.allWords().equals(rbPruned.keys()) ? "yes" : "NO");

        // 4. Memory: the words themselves are shared, so this is the nodes only
        header("memory (nodes; the word strings are shared)");
        row("estimated bytes (layout)", words.size() * 32L, (words.size() + 1) * 40L);
        row("measured heap bytes", Measure.heapBytes(() -> load(new AvlTree(), fileOrder, redBlack)),
                Measure.heapBytes(() -> load(new RedBlackTree(), fileOrder, redBlack)));
        System.out.println("  layout: 64-bit JVM, compressed references; AVL node: key, count, height, 2 links = 32 B;");
        System.out.println("  red-black node: key, count, colour, 3 links (with parent) = 40 B, plus one shared TNULL");
        System.out.println();

        // 5. Time
        List<String> misses = new ArrayList<>();
        for (String word : words) {
            String reversed = new StringBuilder(word).reverse().toString();
            if (!redBlack.search(reversed)) {
                misses.add(reversed);
            }
        }
        header("time, ms (median of " + Measure.ROUNDS + " rounds)");
        row("record " + searches.size() + " searched words",
                Measure.medianMillis(() -> record(new AvlTree(), searches).size()),
                Measure.medianMillis(() -> record(new RedBlackTree(), searches).size()));
        row("restart: load " + fileOrder.size() + " words",
                Measure.medianMillis(() -> load(new AvlTree(), fileOrder, redBlack).size()),
                Measure.medianMillis(() -> load(new RedBlackTree(), fileOrder, redBlack).size()));
        row("count() every word",
                Measure.medianMillis(() -> lookups(avl, words)),
                Measure.medianMillis(() -> lookups(redBlack, words)));
        row("count() missing words (" + misses.size() + ")",
                Measure.medianMillis(() -> lookups(avl, misses)),
                Measure.medianMillis(() -> lookups(redBlack, misses)));
        row("prune one word in five",
                Measure.medianMillis(() -> load(new AvlTree(), fileOrder, redBlack).removeIf(SearchTreeBenchmark::pruned)),
                Measure.medianMillis(() -> load(new RedBlackTree(), fileOrder, redBlack).removeIf(SearchTreeBenchmark::pruned)));
        System.out.println("  load and prune times include building the tree from the file order");
    }

    // ---------------------------------------------------------------- workloads

    private static AvlTree record(AvlTree tree, List<String> searches) {
        for (String word : searches) {
            tree.insert(word, tree.get(word) + 1);
        }
        return tree;
    }

    private static RedBlackTree record(RedBlackTree tree, List<String> searches) {
        for (String word : searches) {
            tree.insert(word, tree.get(word) + 1);
        }
        return tree;
    }

    private static AvlTree load(AvlTree tree, List<String> order, RedBlackTree counts) {
        for (String word : order) {
            tree.insert(word, counts.get(word));
        }
        return tree;
    }

    private static RedBlackTree load(RedBlackTree tree, List<String> order, RedBlackTree counts) {
        for (String word : order) {
            tree.insert(word, counts.get(word));
        }
        return tree;
    }

    private static long lookups(AvlTree tree, List<String> keys) {
        long total = 0;
        for (String key : keys) {
            total += tree.get(key);
        }
        return total;
    }

    private static long lookups(RedBlackTree tree, List<String> keys) {
        long total = 0;
        for (String key : keys) {
            total += tree.get(key);
        }
        return total;
    }

    /** About one word in five, chosen by the word itself so both trees drop the same ones. */
    private static boolean pruned(String word) {
        return Math.floorMod(word.hashCode(), PRUNE_EVERY) == 0;
    }

    /** Words most searched first, ties alphabetical: the order SearchFrequency saves them in. */
    private static List<String> mostSearchedFirst(RedBlackTree counts) {
        // counting sort by count (descending); the in-order walk keeps ties alphabetical
        int top = 0;
        for (int count : counts.values()) {
            top = Math.max(top, count);
        }
        List<List<String>> buckets = new ArrayList<>(top + 1);
        for (int i = 0; i <= top; i++) {
            buckets.add(new ArrayList<>());
        }
        counts.forEach((word, count) -> buckets.get(count).add(word));
        List<String> out = new ArrayList<>(counts.size());
        for (int count = top; count >= 1; count--) {
            out.addAll(buckets.get(count));
        }
        return out;
    }

    // ---------------------------------------------------------------- shape metrics

    private static double average(AvlTree tree, List<String> words) {
        long total = 0;
        for (String word : words) {
            total += tree.nodesVisited(word);
        }
        return (double) total / words.size();
    }

    private static double average(RedBlackTree tree, List<String> words) {
        long total = 0;
        for (String word : words) {
            total += tree.nodesVisited(word);
        }
        return (double) total / words.size();
    }

    private static long max(AvlTree tree, List<String> words) {
        int max = 0;
        for (String word : words) {
            max = Math.max(max, tree.nodesVisited(word));
        }
        return max;
    }

    private static long max(RedBlackTree tree, List<String> words) {
        int max = 0;
        for (String word : words) {
            max = Math.max(max, tree.nodesVisited(word));
        }
        return max;
    }

    /** AVL height bound: about 1.44 log(n + 2). */
    private static long avlBound(int n) {
        return (long) Math.floor(1.4405 * Math.log(n + 2) / Math.log(2) - 0.3277);
    }

    /** Red-black height bound: 2 log(n + 1). */
    private static long redBlackBound(int n) {
        return (long) Math.floor(2 * Math.log(n + 1) / Math.log(2));
    }

    // ---------------------------------------------------------------- printing

    private static void header(String title) {
        System.out.printf("%-36s %12s %12s %8s%n", title, "AVL", "red-black", "RB/AVL");
    }

    private static void row(String label, long avl, long redBlack) {
        System.out.printf("%-36s %,12d %,12d %8.2f%n", label, avl, redBlack, avl == 0 ? 0 : (double) redBlack / avl);
    }

    private static void row(String label, double avl, double redBlack) {
        System.out.printf("%-36s %12.2f %12.2f %8.2f%n", label, avl, redBlack, redBlack / avl);
    }
}
