package finder.text;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * AVL tree of words, each with a count: the spell checker's dictionary.
 * Rotations keep the height O(log n) however the words arrive (the catalog is close to sorted,
 * which would turn a plain binary search tree into a linked list), so "is this query word in the
 * vocabulary?" is a logarithmic lookup and an in-order walk yields the words alphabetically.
 * Spelling candidates come from the trie ({@link Trie#withinDistance}), not from walking this tree.
 *
 * <p>The vocabulary only uses it as a set ({@link #insert(String)}, {@link #contains}). The count,
 * {@link #get}, {@link #delete} and {@link #removeIf} give it the same operations as the search
 * frequency's {@link finder.index.RedBlackTree}, so the two can be compared
 * ({@link finder.analysis.SearchTreeBenchmark}).
 */
public final class AvlTree {
    private Node root;
    private int size;
    private long rotations; // rotations done so far, for the red-black comparison

    /** Adds the word if it is new (count 0); a word already there is left as it is. */
    public void insert(String key) {
        if (key == null || key.isEmpty() || find(key) != null) {
            return;
        }
        root = insert(root, key, 0);
    }

    /** Sets the word's count; a word already in the tree keeps its node and only the count changes. */
    public void insert(String key, int count) {
        if (key == null || key.isEmpty()) {
            return;
        }
        Node existing = find(key);
        if (existing != null) {
            existing.count = count; // the shape does not change, so nothing to rebalance
            return;
        }
        root = insert(root, key, count);
    }

    public boolean contains(String key) {
        return find(key) != null;
    }

    /** The word's count, or 0 when it is not in the tree. */
    public int get(String key) {
        Node node = find(key);
        return node == null ? 0 : node.count;
    }

    /** Removes the word; false when it was not there. */
    public boolean delete(String key) {
        if (find(key) == null) {
            return false;
        }
        root = delete(root, key);
        size--;
        return true;
    }

    /** Deletes every word {@code drop} accepts; returns how many. */
    public int removeIf(Predicate<String> drop) {
        List<String> doomed = new ArrayList<>();
        forEachInOrder(key -> {
            if (drop.test(key)) {
                doomed.add(key);
            }
        });
        for (String key : doomed) {
            delete(key);
        }
        return doomed.size();
    }

    public int height() {
        return height(root);
    }

    /** Number of distinct words, kept as a counter so this is O(1). */
    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    public void clear() {
        root = null;
        size = 0;
    }

    public List<String> wordsWithPrefix(String prefix) {
        List<String> out = new ArrayList<>();
        if (prefix == null || prefix.isEmpty()) {
            return out;
        }
        collectPrefix(root, prefix, out);
        return out;
    }

    public List<String> allWords() {
        List<String> out = new ArrayList<>(size);
        forEachInOrder(out::add);
        return out;
    }

    /** Counts in the same alphabetical order as {@link #allWords()}. */
    public List<Integer> counts() {
        List<Integer> out = new ArrayList<>(size);
        forEach((key, count) -> out.add(count));
        return out;
    }

    /** Visits every word in alphabetical order without copying the tree into a list. */
    public void forEachInOrder(Consumer<String> visitor) {
        forEach((key, count) -> visitor.accept(key));
    }

    /** Visits every word and its count in alphabetical order (iterative in-order walk). */
    public void forEach(BiConsumer<String, Integer> visitor) {
        Deque<Node> stack = new ArrayDeque<>();
        Node node = root;
        while (node != null || !stack.isEmpty()) {
            while (node != null) {
                stack.push(node);
                node = node.left;
            }
            node = stack.pop();
            visitor.accept(node.key, node.count);
            node = node.right;
        }
    }

    /** Rotations done since the tree was created (a double rotation counts as two). */
    public long rotations() {
        return rotations;
    }

    /** Nodes compared to find the word, hit or miss. */
    public int nodesVisited(String key) {
        int visited = 0;
        Node node = root;
        while (node != null) {
            visited++;
            int cmp = key.compareTo(node.key);
            if (cmp == 0) {
                break;
            }
            node = cmp < 0 ? node.left : node.right;
        }
        return visited;
    }

    /**
     * True when keys are ordered, every node's subtrees differ in height by at most one, and every
     * stored height is right. Used by tests.
     */
    public boolean isBalanced() {
        return checkBalanced(root, null, null) >= 0;
    }

    private int checkBalanced(Node node, String low, String high) {
        if (node == null) {
            return 0;
        }
        if ((low != null && node.key.compareTo(low) <= 0) || (high != null && node.key.compareTo(high) >= 0)) {
            return -1;
        }
        int left = checkBalanced(node.left, low, node.key);
        int right = checkBalanced(node.right, node.key, high);
        if (left < 0 || right < 0 || Math.abs(left - right) > 1 || node.height != 1 + Math.max(left, right)) {
            return -1;
        }
        return node.height;
    }

    private Node find(String key) {
        if (key == null) {
            return null;
        }
        Node node = root;
        while (node != null) {
            int cmp = key.compareTo(node.key);
            if (cmp == 0) {
                return node;
            }
            node = cmp < 0 ? node.left : node.right;
        }
        return null;
    }

    /** Inserts a key known to be absent, rebalancing on the way back up. */
    private Node insert(Node node, String key, int count) {
        if (node == null) {
            size++;
            return new Node(key, count);
        }
        if (key.compareTo(node.key) < 0) {
            node.left = insert(node.left, key, count);
        } else {
            node.right = insert(node.right, key, count);
        }
        updateHeight(node);
        return balance(node);
    }

    /** Deletes a key known to be present, rebalancing on the way back up. */
    private Node delete(Node node, String key) {
        int cmp = key.compareTo(node.key);
        if (cmp < 0) {
            node.left = delete(node.left, key);
        } else if (cmp > 0) {
            node.right = delete(node.right, key);
        } else {
            if (node.left == null) {
                return node.right;
            }
            if (node.right == null) {
                return node.left;
            }
            // Two children: the successor (smallest on the right) takes this node's place
            Node successor = node.right;
            while (successor.left != null) {
                successor = successor.left;
            }
            Node replacement = new Node(successor.key, successor.count);
            replacement.right = deleteMin(node.right);
            replacement.left = node.left;
            node = replacement;
        }
        updateHeight(node);
        return balance(node);
    }

    private Node deleteMin(Node node) {
        if (node.left == null) {
            return node.right;
        }
        node.left = deleteMin(node.left);
        updateHeight(node);
        return balance(node);
    }

    private Node balance(Node node) {
        int factor = balanceFactor(node);
        if (factor > 1) {
            if (balanceFactor(node.left) < 0) {
                node.left = rotateLeft(node.left);
            }
            return rotateRight(node);
        }
        if (factor < -1) {
            if (balanceFactor(node.right) > 0) {
                node.right = rotateRight(node.right);
            }
            return rotateLeft(node);
        }
        return node;
    }

    private int balanceFactor(Node node) {
        return node == null ? 0 : height(node.left) - height(node.right);
    }

    private Node rotateRight(Node y) {
        rotations++;
        Node x = y.left;
        Node moved = x.right;
        x.right = y;
        y.left = moved;
        updateHeight(y);
        updateHeight(x);
        return x;
    }

    private Node rotateLeft(Node x) {
        rotations++;
        Node y = x.right;
        Node moved = y.left;
        y.left = x;
        x.right = moved;
        updateHeight(x);
        updateHeight(y);
        return y;
    }

    private void updateHeight(Node node) {
        node.height = 1 + Math.max(height(node.left), height(node.right));
    }

    private int height(Node node) {
        return node == null ? 0 : node.height;
    }

    private void collectPrefix(Node node, String prefix, List<String> out) {
        if (node == null) {
            return;
        }
        if (node.key.startsWith(prefix)) {
            collectPrefix(node.left, prefix, out);
            out.add(node.key);
            collectPrefix(node.right, prefix, out);
        } else if (node.key.compareTo(prefix) < 0) {
            collectPrefix(node.right, prefix, out);
        } else {
            collectPrefix(node.left, prefix, out);
        }
    }

    private static final class Node {
        private final String key;
        private int count;
        private Node left;
        private Node right;
        private int height = 1;

        private Node(String key, int count) {
            this.key = key;
            this.count = count;
        }
    }
}
