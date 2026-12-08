package finder.text;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The lab TST as adapted for word counts, checked against the portal's 26-way Trie. */
class TSTTest {
    private static final List<String> TEXT = List.of(
            "she", "sells", "sea", "shells", "by", "the", "sea", "shore",
            "science", "sciences", "scientific", "science", "school", "science", "sea");

    @Test
    void countsWordsLikeTheLabPutAndKeepsTheLabQueries() {
        TST tst = new TST();
        for (String word : TEXT) {
            tst.put(word); // the lab's counting put
        }
        assertEquals(11, tst.size());
        assertEquals(3, tst.get("sea"));
        assertEquals(3, tst.get("science"));
        assertEquals(0, tst.get("scien"), "a prefix is not a word");
        assertTrue(tst.contains("shore"));
        assertFalse(tst.contains("shor"));
        assertEquals(List.of("school", "science", "sciences", "scientific", "sea", "sells", "she", "shells", "shore"),
                tst.prefixMatch("s"), "alphabetical, like the lab's in-order collect");
        assertEquals(List.of("science", "sciences", "scientific"), tst.prefixMatch("scien"));
        assertEquals(List.of("sea", "she", "the"), tst.wildcardMatch("..."));
        assertEquals("shells", tst.longestPrefixOf("shellsort"));
        assertEquals(tst.size(), tst.keys().size());

        tst.put("sea", 10); // sets, does not add
        assertEquals(10, tst.get("sea"));
        tst.add("sea", 2);
        assertEquals(12, tst.get("sea"));
        assertEquals(11, tst.size(), "updating a word does not add one");
        assertThrows(IllegalArgumentException.class, () -> tst.put(""));
        assertThrows(NullPointerException.class, () -> tst.get(null));
    }

    @Test
    void topCompletionsMatchTheTrieWhateverTheInsertionOrder() {
        List<String> words = new ArrayList<>(TEXT);
        for (int i = 0; i < 300; i++) {
            words.add("word" + (char) ('a' + i % 26) + (char) ('a' + (i * 7) % 26));
        }
        Trie trie = new Trie();
        for (String word : words) {
            trie.insert(word);
        }
        for (int seed = 0; seed < 5; seed++) {
            List<String> order = new ArrayList<>(words);
            Collections.shuffle(order, new Random(seed));
            TST tst = new TST();
            for (String word : order) {
                tst.put(word);
            }
            for (String prefix : List.of("s", "sc", "sci", "sh", "sea", "w", "wor", "worda", "x", "science")) {
                assertEquals(trie.topCompletions(prefix, 4), tst.topCompletions(prefix, 4), "prefix " + prefix);
            }
        }
        TST tst = new TST();
        tst.put("science");
        assertEquals(List.of(), tst.topCompletions("", 4));
        assertEquals(List.of(), tst.topCompletions("s", 0));
    }

    @Test
    void sortedInsertionMakesLongerSiblingChains() {
        // Alphabetical insertion links siblings through right pointers only: lookups visit more nodes
        List<String> words = new ArrayList<>();
        for (char a = 'a'; a <= 'z'; a++) {
            for (char b = 'a'; b <= 'z'; b++) {
                words.add("" + a + b);
            }
        }
        TST sorted = new TST();
        for (String word : words) {
            sorted.put(word);
        }
        List<String> shuffled = new ArrayList<>(words);
        Collections.shuffle(shuffled, new Random(1));
        TST random = new TST();
        for (String word : shuffled) {
            random.put(word);
        }
        assertEquals(sorted.nodeCount(), random.nodeCount(), "same words, same number of nodes");
        assertEquals(52, sorted.nodesVisited("zz"), "26 first-letter siblings, then 26 second-letter ones");
        assertTrue(random.nodesVisited("zz") < 52);
        assertTrue(random.height() < sorted.height());

        // balance(): each set of 26 siblings becomes a balanced BST, at most 5 deep
        List<String> keysBefore = sorted.keys();
        int nodesBefore = sorted.nodeCount();
        sorted.balance();
        assertEquals(keysBefore, sorted.keys(), "same words, same order");
        assertEquals(nodesBefore, sorted.nodeCount(), "same number of nodes");
        int worst = 0;
        for (String word : words) {
            assertEquals(1, sorted.get(word));
            worst = Math.max(worst, sorted.nodesVisited(word));
        }
        assertEquals(10, worst, "5 comparisons per letter at most, instead of 52");
        assertEquals(10, sorted.height());
    }

    @Test
    void balanceKeepsCountsCompletionsAndWordsThatArePrefixesOfOthers() {
        TST tst = new TST();
        for (String word : TEXT) {
            tst.put(word);
        }
        tst.put("s", 4);     // a one-letter word that is also every s-word's prefix
        tst.put("scie", 2);  // a word in the middle of a longer word's path
        List<String> keys = tst.keys();
        List<Trie.Completion> forS = tst.topCompletions("s", 20);
        List<Trie.Completion> forSci = tst.topCompletions("sci", 20);
        tst.balance();
        assertEquals(keys, tst.keys());
        assertEquals(forS, tst.topCompletions("s", 20));
        assertEquals(forSci, tst.topCompletions("sci", 20));
        assertEquals(4, tst.get("s"));
        assertEquals(2, tst.get("scie"));
        assertEquals(3, tst.get("science"));
        assertEquals(13, tst.size());
        tst.add("newword", 1); // still usable after a rebuild
        assertEquals(1, tst.get("newword"));
        assertEquals(14, tst.size());

        TST empty = new TST();
        empty.balance();
        assertEquals(0, empty.size());
        assertEquals(List.of(), empty.keys());
    }
}
