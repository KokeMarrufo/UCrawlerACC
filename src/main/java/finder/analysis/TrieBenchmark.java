package finder.analysis;

import finder.AppConfig;
import finder.text.TST;
import finder.text.Tokens;
import finder.text.Trie;
import finder.universities.Corpus;
import finder.universities.SearchDocument;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Word completion: the standard 26-way {@link Trie} the portal uses versus the lab's ternary search
 * trie ({@link TST}), built from the same corpus word occurrences. This is a measurement, not a
 * portal feature.
 *
 * <pre>mvn -q compile exec:java -Dexec.mainClass=finder.analysis.TrieBenchmark</pre>
 *
 * It checks first that both give the same counts and the same top completions, then reports
 * nodes, memory (estimated from the node layout, and measured on the heap), lookup and completion
 * times, and how the TST's shape depends on the order words are inserted.
 */
public final class TrieBenchmark {
    private static final int K = 8;              // completions shown in the search bar

    private TrieBenchmark() {}

    public static void main(String[] args) throws InterruptedException {
        Corpus corpus = Corpus.load(AppConfig.dataDir(), AppConfig.pagesDir());
        List<String> stream = new ArrayList<>();
        int skipped = 0;
        for (SearchDocument document : corpus.documents()) {
            for (String word : Tokens.words(document.text())) {
                if (Measure.lettersOnly(word)) {
                    stream.add(word);
                } else {
                    skipped++; // the 26-way trie only takes a-z, so both get the same words
                }
            }
        }
        if (stream.isEmpty()) {
            System.out.println("No documents loaded. Nothing to measure.");
            return;
        }
        Trie trie = buildTrie(stream);
        TST tst = buildTst(stream);
        TST balanced = buildBalanced(stream);
        List<String> words = tst.keys(); // distinct words, alphabetical
        List<String> prefixes = prefixes(words, 3);

        System.out.println("Word completion: standard trie (26-way) vs ternary search trie (lab TST)");
        System.out.printf("documents %d | word occurrences %,d (%,d skipped: not a-z) | distinct words %,d%n",
                corpus.documents().size(), stream.size(), skipped, words.size());
        System.out.printf("completion prefixes timed: %,d (every prefix of 1-3 letters in the vocabulary), k = %d%n%n",
                prefixes.size(), K);

        // 1. Same answers
        int countMismatches = 0;
        for (String word : words) {
            if (trie.count(word) != tst.get(word)) {
                countMismatches++;
            }
        }
        for (String word : words) {
            if (trie.count(word) != balanced.get(word)) {
                countMismatches++;
            }
        }
        int completionMismatches = 0;
        for (String prefix : prefixes) {
            List<Trie.Completion> expected = trie.topCompletions(prefix, K);
            if (!expected.equals(tst.topCompletions(prefix, K)) || !expected.equals(balanced.topCompletions(prefix, K))) {
                completionMismatches++;
            }
        }
        System.out.printf("same answers (trie, TST, balanced TST): distinct words %s, counts %s, top-%d completions %s%n%n",
                trie.size() == tst.size() && tst.size() == balanced.size() ? "equal" : "DIFFER",
                countMismatches == 0 ? "equal" : countMismatches + " DIFFER",
                K, completionMismatches == 0 ? "equal" : completionMismatches + " DIFFER");

        // 2. Size
        long trieEstimate = trie.nodeCount() * 144L; // node 24 B + 26-slot array 120 B
        long tstEstimate = tst.nodeCount() * 32L;    // char, int, 3 references: 32 B
        long balancedEstimate = balanced.nodeCount() * 32L;
        long trieHeap = Measure.heapBytes(() -> buildTrie(stream));
        long tstHeap = Measure.heapBytes(() -> buildTst(stream));
        long balancedHeap = Measure.heapBytes(() -> buildBalanced(stream));
        header("size");
        row("nodes", trie.nodeCount(), tst.nodeCount(), balanced.nodeCount());
        row("estimated bytes (layout)", trieEstimate, tstEstimate, balancedEstimate);
        row("measured heap bytes", trieHeap, tstHeap, balancedHeap);
        System.out.println("  layout: 64-bit JVM, compressed references; trie node 24 B + child array 120 B, TST node 32 B");
        System.out.println();

        // 3. Time (median of the timed rounds)
        List<String> misses = misses(words, trie);
        double trieBuild = Measure.medianMillis(() -> buildTrie(stream).size());
        double tstBuild = Measure.medianMillis(() -> buildTst(stream).size());
        double balancedBuild = Measure.medianMillis(() -> buildBalanced(stream).size());
        double trieHits = Measure.medianMillis(() -> lookups(trie, words));
        double tstHits = Measure.medianMillis(() -> lookups(tst, words));
        double balancedHits = Measure.medianMillis(() -> lookups(balanced, words));
        double trieMisses = Measure.medianMillis(() -> lookups(trie, misses));
        double tstMisses = Measure.medianMillis(() -> lookups(tst, misses));
        double balancedMisses = Measure.medianMillis(() -> lookups(balanced, misses));
        double trieComplete = Measure.medianMillis(() -> completions(trie, prefixes));
        double tstComplete = Measure.medianMillis(() -> completions(tst, prefixes));
        double balancedComplete = Measure.medianMillis(() -> completions(balanced, prefixes));
        header("time, ms (median of " + Measure.ROUNDS + " rounds)");
        row("build from all occurrences", trieBuild, tstBuild, balancedBuild);
        row("look up every word (" + words.size() + ")", trieHits, tstHits, balancedHits);
        row("look up missing words (" + misses.size() + ")", trieMisses, tstMisses, balancedMisses);
        row("top-" + K + " for every prefix", trieComplete, tstComplete, balancedComplete);
        System.out.printf("  per completion: trie %.2f us, TST %.2f us, balanced TST %.2f us%n",
                trieComplete * 1000 / prefixes.size(), tstComplete * 1000 / prefixes.size(),
                balancedComplete * 1000 / prefixes.size());
        System.out.println("  balanced TST build = building the TST, then balance()");
        System.out.println();

        // 4. The TST's shape depends on insertion order; the trie's does not
        double letters = 0;
        for (String word : words) {
            letters += word.length();
        }
        System.out.printf("%-30s %14s %14s %8s%n", "nodes visited per word lookup", "average", "max", "height");
        System.out.printf("%-30s %14.2f %14s %8s%n", "trie (any order)", letters / words.size(), "word length", "-");
        List<String> shuffled = new ArrayList<>(words);
        Collections.shuffle(shuffled, new Random(8547));
        shape("TST, corpus order", tst, words);
        shape("TST, random order", buildTstDistinct(shuffled, tst), words);
        shape("TST, alphabetical order", buildTstDistinct(words, tst), words);
        TST sortedThenBalanced = buildTstDistinct(words, tst);
        sortedThenBalanced.balance();
        shape("TST, balanced (any order)", sortedThenBalanced, words);
        System.out.println("  corpus order: words go in as they first appear in the pages (how the portal would build it)");
    }

    // ---------------------------------------------------------------- builds

    private static Trie buildTrie(List<String> stream) {
        Trie trie = new Trie();
        for (String word : stream) {
            trie.insert(word);
        }
        return trie;
    }

    private static TST buildTst(List<String> stream) {
        TST tst = new TST();
        for (String word : stream) {
            tst.put(word);
        }
        return tst;
    }

    private static TST buildBalanced(List<String> stream) {
        TST tst = buildTst(stream);
        tst.balance();
        return tst;
    }

    /** Distinct words in the given order, each with its corpus count. */
    private static TST buildTstDistinct(List<String> order, TST counts) {
        TST tst = new TST();
        for (String word : order) {
            tst.put(word, counts.get(word));
        }
        return tst;
    }

    // ---------------------------------------------------------------- workloads

    private static long lookups(Trie trie, List<String> keys) {
        long total = 0;
        for (String key : keys) {
            total += trie.count(key);
        }
        return total;
    }

    private static long lookups(TST tst, List<String> keys) {
        long total = 0;
        for (String key : keys) {
            total += tst.get(key);
        }
        return total;
    }

    private static long completions(Trie trie, List<String> prefixes) {
        long total = 0;
        for (String prefix : prefixes) {
            total += trie.topCompletions(prefix, K).size();
        }
        return total;
    }

    private static long completions(TST tst, List<String> prefixes) {
        long total = 0;
        for (String prefix : prefixes) {
            total += tst.topCompletions(prefix, K).size();
        }
        return total;
    }

    /** Every distinct prefix of 1..maxLength letters, in the order the words list them. */
    private static List<String> prefixes(List<String> words, int maxLength) {
        Set<String> seen = new LinkedHashSet<>();
        for (String word : words) {
            for (int length = 1; length <= Math.min(maxLength, word.length()); length++) {
                seen.add(word.substring(0, length));
            }
        }
        return new ArrayList<>(seen);
    }

    /** Each word with its letters reversed, kept when that is not a word: realistic misses. */
    private static List<String> misses(List<String> words, Trie trie) {
        List<String> out = new ArrayList<>();
        for (String word : words) {
            String reversed = new StringBuilder(word).reverse().toString();
            if (!trie.contains(reversed)) {
                out.add(reversed);
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- measuring

    private static void shape(String label, TST tst, List<String> words) {
        long total = 0;
        int max = 0;
        for (String word : words) {
            int visited = tst.nodesVisited(word);
            total += visited;
            max = Math.max(max, visited);
        }
        System.out.printf("%-30s %14.2f %14d %8d%n", label, (double) total / words.size(), max, tst.height());
    }

    private static void header(String title) {
        System.out.printf("%-30s %12s %12s %12s %9s %9s%n", title, "trie", "TST", "TST bal.", "TST/trie", "bal/trie");
    }

    private static void row(String label, long trie, long tst, long balanced) {
        System.out.printf("%-30s %,12d %,12d %,12d %9.2f %9.2f%n", label, trie, tst, balanced,
                (double) tst / trie, (double) balanced / trie);
    }

    private static void row(String label, double trie, double tst, double balanced) {
        System.out.printf("%-30s %12.2f %12.2f %12.2f %9.2f %9.2f%n", label, trie, tst, balanced,
                tst / trie, balanced / trie);
    }
}
