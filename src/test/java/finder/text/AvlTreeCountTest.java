package finder.text;

import finder.index.RedBlackTree;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The AVL tree's counts, delete and removeIf: the operations compared against the red-black tree. */
class AvlTreeCountTest {

    private static String word(int i) {
        return String.format("w%04d", i); // zero-padded, so numeric order is alphabetical order
    }

    @Test
    void alphabeticalInsertsStayWithinTheAvlBound() {
        AvlTree tree = new AvlTree();
        for (int i = 1; i <= 1000; i++) {
            tree.insert(word(i), i);
            assertTrue(tree.isBalanced(), "AVL rule holds after inserting " + word(i));
        }
        assertEquals(1000, tree.size());
        assertTrue(tree.height() <= 1.4405 * Math.log(1002) / Math.log(2), "height " + tree.height());
        assertEquals(500, tree.get(word(500)));
        assertEquals(0, tree.get("missing"));
        assertEquals(0, tree.get(null));
    }

    @Test
    void updatingACountDoesNotRotate() {
        AvlTree tree = new AvlTree();
        for (String w : List.of("pear", "apple", "fig", "kiwi", "banana")) {
            tree.insert(w, 1);
        }
        long rotations = tree.rotations();
        for (int i = 0; i < 10; i++) {
            tree.insert("apple", tree.get("apple") + 1);
        }
        assertEquals(11, tree.get("apple"));
        assertEquals(5, tree.size(), "no duplicate node");
        assertEquals(rotations, tree.rotations(), "an existing word only changes its count");
        assertEquals(List.of("apple", "banana", "fig", "kiwi", "pear"), tree.allWords());
        assertEquals(List.of(11, 1, 1, 1, 1), tree.counts());
    }

    @Test
    void randomInsertsAndDeletesAgreeWithTheRedBlackTree() {
        Random random = new Random(8547);
        AvlTree avl = new AvlTree();
        RedBlackTree redBlack = new RedBlackTree();
        Map<String, Integer> expected = new HashMap<>();
        for (int step = 0; step < 4000; step++) {
            String w = word(random.nextInt(600));
            if (random.nextInt(3) == 0) {
                boolean present = expected.remove(w) != null;
                assertEquals(present, avl.delete(w), "delete " + w);
                assertEquals(present, redBlack.delete(w));
            } else {
                avl.insert(w, step);
                redBlack.insert(w, step);
                expected.put(w, step);
            }
            assertTrue(avl.isBalanced(), "AVL rule holds after step " + step);
            assertEquals(expected.size(), avl.size());
        }
        assertEquals(redBlack.keys(), avl.allWords());
        assertEquals(redBlack.values(), avl.counts());
        assertTrue(avl.height() <= redBlack.height(), "AVL is at most as tall as red-black");
    }

    @Test
    void removeIfAndClear() {
        AvlTree tree = new AvlTree();
        for (int i = 0; i < 50; i++) {
            tree.insert("w" + i, i);
        }
        assertEquals(5, tree.removeIf(w -> w.endsWith("7")));
        assertEquals(45, tree.size());
        assertFalse(tree.contains("w17"));
        assertTrue(tree.isBalanced());
        assertFalse(tree.delete("w17"), "already gone");
        tree.clear();
        assertTrue(tree.isEmpty());
        assertEquals(0, tree.height());
    }
}
