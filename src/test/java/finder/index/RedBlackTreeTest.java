package finder.index;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The lab red-black tree as adapted for search frequency (word → count). */
class RedBlackTreeTest {

    private static int maxHeight(int n) {
        return (int) Math.floor(2 * Math.log(n + 1) / Math.log(2));
    }

    private static String word(int i) {
        return String.format("w%04d", i); // zero-padded, so numeric order is alphabetical order
    }

    @Test
    void alphabeticalInsertsStayBalancedAndValid() {
        // Words in alphabetical order turn a plain binary search tree into a 1000-node chain
        RedBlackTree tree = new RedBlackTree();
        for (int i = 1; i <= 1000; i++) {
            tree.insert(word(i), i);
            assertTrue(tree.isValid(), "rules hold after inserting " + word(i));
        }
        assertEquals(1000, tree.size());
        assertTrue(tree.height() <= maxHeight(1000), "height " + tree.height());
        assertEquals(500, tree.get(word(500)));
        assertEquals(0, tree.get("missing"));
        assertEquals(0, tree.get(null));
    }

    @Test
    void insertingAWordAgainUpdatesItsCountAndWalksAlphabetically() {
        RedBlackTree tree = new RedBlackTree();
        for (String w : List.of("pear", "apple", "fig", "kiwi", "banana", "apple")) {
            tree.insert(w, tree.get(w) + 1);
        }
        assertEquals(5, tree.size(), "no duplicate node for apple");
        assertEquals(2, tree.get("apple"));
        assertEquals(List.of("apple", "banana", "fig", "kiwi", "pear"), tree.keys());
        assertEquals(List.of(2, 1, 1, 1, 1), tree.values());
        assertTrue(tree.search("fig"));
        assertFalse(tree.search("grape"));
        assertTrue(tree.isValid());
    }

    @Test
    void randomInsertsAndDeletesKeepEveryRule() {
        Random random = new Random(8547);
        RedBlackTree tree = new RedBlackTree();
        Map<String, Integer> expected = new HashMap<>();
        for (int step = 0; step < 4000; step++) {
            String w = word(random.nextInt(600));
            if (random.nextInt(3) == 0) {
                assertEquals(expected.remove(w) != null, tree.delete(w), "delete " + w);
            } else {
                tree.insert(w, step);
                expected.put(w, step);
            }
            assertTrue(tree.isValid(), "rules hold after step " + step);
            assertEquals(expected.size(), tree.size());
        }
        for (Map.Entry<String, Integer> entry : expected.entrySet()) {
            assertEquals(entry.getValue(), tree.get(entry.getKey()));
        }
        assertTrue(tree.height() <= maxHeight(tree.size()));
    }

    @Test
    void deleteEverythingThenReuse() {
        RedBlackTree tree = new RedBlackTree();
        for (int i = 0; i < 200; i++) {
            tree.insert(word(i), i);
        }
        for (int i = 199; i >= 0; i -= 2) {
            assertTrue(tree.delete(word(i)));
        }
        for (int i = 0; i < 200; i += 2) {
            assertTrue(tree.delete(word(i)));
            assertTrue(tree.isValid());
        }
        assertTrue(tree.isEmpty());
        assertEquals(0, tree.height());
        assertFalse(tree.delete(word(5)), "deleting from an empty tree is a no-op, with no message");
        tree.insert("back", 7);
        assertEquals(7, tree.get("back"));
        assertTrue(tree.isValid());
        tree.clear();
        assertTrue(tree.isEmpty());
    }

    @Test
    void removeIfDeletesMatchingWords() {
        RedBlackTree tree = new RedBlackTree();
        for (int i = 0; i < 50; i++) {
            tree.insert("w" + i, i);
        }
        assertEquals(5, tree.removeIf(w -> w.endsWith("7")), "w7, w17, w27, w37, w47");
        assertEquals(45, tree.size());
        assertFalse(tree.search("w17"));
        assertTrue(tree.search("w16"));
        assertTrue(tree.isValid());
    }
}
