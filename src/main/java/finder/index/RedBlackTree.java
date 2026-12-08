package finder.index;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * Red-black tree from the lab, adapted for search frequency: it maps each searched word
 * to the number of times it was searched.
 *
 * <p>The lab tree stored {@code long} keys only. The adaptation:
 * <ul>
 *   <li>keys are words ({@code String}, compared with {@code compareTo}) and each node carries a
 *       count;</li>
 *   <li>inserting a word that is already there updates its count instead of adding a duplicate;</li>
 *   <li>{@link #delete} returns whether the word was there instead of printing a message;</li>
 *   <li>added: {@link #get}, {@link #size}, {@link #clear}, an in-order {@link #forEach},
 *       {@link #values}, {@link #removeIf}, and {@link #height} / {@link #isValid} for the tests.</li>
 * </ul>
 * Insertion, rotations, transplant and both fix-ups are the lab's. The red-black
 * rules (root black, leaves black, no red node with a red child, equal black height on every
 * path) keep the height at most 2·log(n + 1), so get, insert and delete are O(log n).
 *
 * <p>Not thread-safe; {@link SearchFrequency} guards it with its own lock.
 */
public class RedBlackTree {
    private final int RED = 0;
    private final int BLACK = 1;

    class Node {
        String key;
        int count;
        int color;
        Node left, right, parent;

        Node(String key, int count) {
            this.key = key;
            this.count = count;
            this.color = RED; // New nodes are always red
            this.left = null;
            this.right = null;
            this.parent = null;
        }
    }

    private Node root = null;
    private final Node TNULL = new Node(null, 0); // Sentinel node for null leaves
    private int size = 0;
    private long rotations = 0; // rotations done so far, for the AVL comparison (added)

    public RedBlackTree() {
        TNULL.color = BLACK; // TNULL is always black
        root = TNULL; // Initialize root to point to sentinel node
    }

    // Insert a word with its count; a word already in the tree gets the new count (adapted)
    public void insert(String key, int count) {
        Node y = null;
        Node x = this.root;

        while (x != TNULL) { // Find the correct position for the new node
            y = x;
            int cmp = key.compareTo(x.key);
            if (cmp == 0) {
                x.count = count; // Already there: update, no duplicate node
                return;
            }
            if (cmp < 0) {
                x = x.left;
            } else {
                x = x.right;
            }
        }

        Node node = new Node(key, count);
        node.left = TNULL;
        node.right = TNULL;
        node.parent = y; // Set the parent of the new node
        if (y == null) {
            root = node; // If the tree was empty, set root to the new node
        } else if (key.compareTo(y.key) < 0) {
            y.left = node;
        } else {
            y.right = node;
        }
        size++;

        if (node.parent == null) {
            node.color = BLACK; // The root node should be black
            return;
        }

        if (node.parent.parent == null) {
            return;
        }

        fixInsert(node); // Fix the tree to maintain Red-Black properties
    }

    // Fixing the red-black tree after insert
    private void fixInsert(Node k) {
        Node u;
        while (k.parent.color == RED) {
            if (k.parent == k.parent.parent.right) {
                u = k.parent.parent.left; // uncle
                if (u.color == RED) {
                    // Case 1: Uncle is RED
                    u.color = BLACK;
                    k.parent.color = BLACK;
                    k.parent.parent.color = RED;
                    k = k.parent.parent;
                } else {
                    if (k == k.parent.left) {
                        // Case 2: Uncle is BLACK and k is left child
                        k = k.parent;
                        rightRotate(k);
                    }
                    // Case 3: Uncle is BLACK and k is right child
                    k.parent.color = BLACK;
                    k.parent.parent.color = RED;
                    leftRotate(k.parent.parent);
                }
            } else {
                u = k.parent.parent.right; // uncle
                if (u.color == RED) {
                    // Mirror Case 1: Uncle is RED
                    u.color = BLACK;
                    k.parent.color = BLACK;
                    k.parent.parent.color = RED;
                    k = k.parent.parent;
                } else {
                    if (k == k.parent.right) {
                        // Mirror Case 2: Uncle is BLACK and k is right child
                        k = k.parent;
                        leftRotate(k);
                    }
                    // Mirror Case 3: Uncle is BLACK and k is left child
                    k.parent.color = BLACK;
                    k.parent.parent.color = RED;
                    rightRotate(k.parent.parent);
                }
            }
            if (k == root) {
                break;
            }
        }
        root.color = BLACK;
    }

    // Perform left rotation
    private void leftRotate(Node x) {
        rotations++;
        Node y = x.right;
        x.right = y.left;
        if (y.left != TNULL) {
            y.left.parent = x;
        }
        y.parent = x.parent;
        if (x.parent == null) {
            this.root = y;
        } else if (x == x.parent.left) {
            x.parent.left = y;
        } else {
            x.parent.right = y;
        }
        y.left = x;
        x.parent = y;
    }

    // Perform right rotation
    private void rightRotate(Node x) {
        rotations++;
        Node y = x.left;
        x.left = y.right;
        if (y.right != TNULL) {
            y.right.parent = x;
        }
        y.parent = x.parent;
        if (x.parent == null) {
            this.root = y;
        } else if (x == x.parent.right) {
            x.parent.right = y;
        } else {
            x.parent.left = y;
        }
        y.right = x;
        x.parent = y;
    }

    // Search the tree
    public boolean search(String key) {
        return searchTreeHelper(this.root, key) != TNULL;
    }

    // The word's count, or 0 when it is not in the tree (added)
    public int get(String key) {
        Node node = searchTreeHelper(this.root, key);
        return node == TNULL ? 0 : node.count;
    }

    // Search the tree helper: the word's node, or TNULL (adapted to return the node)
    private Node searchTreeHelper(Node node, String key) {
        if (key == null) {
            return TNULL;
        }
        while (node != TNULL) {
            int cmp = key.compareTo(node.key);
            if (cmp == 0) {
                return node;
            }
            node = cmp < 0 ? node.left : node.right;
        }
        return TNULL;
    }

    // Delete a node from the tree; false when the word was not there (adapted)
    public boolean delete(String key) {
        return deleteNodeHelper(this.root, key);
    }

    private boolean deleteNodeHelper(Node node, String key) {
        Node z = searchTreeHelper(node, key);
        Node x, y;

        if (z == TNULL) {
            return false; // Couldn't find key in the tree
        }

        y = z;
        int yOriginalColor = y.color;
        if (z.left == TNULL) {
            x = z.right;
            rbTransplant(z, z.right);
        } else if (z.right == TNULL) {
            x = z.left;
            rbTransplant(z, z.left);
        } else {
            y = minValueNode(z.right);
            yOriginalColor = y.color;
            x = y.right;
            if (y.parent == z) {
                x.parent = y;
            } else {
                rbTransplant(y, y.right);
                y.right = z.right;
                y.right.parent = y;
            }
            rbTransplant(z, y);
            y.left = z.left;
            y.left.parent = y;
            y.color = z.color;
        }
        size--;
        if (yOriginalColor == BLACK) {
            fixDelete(x);
        }
        return true;
    }

    private void rbTransplant(Node u, Node v) {
        if (u.parent == null) {
            root = v;
        } else if (u == u.parent.left) {
            u.parent.left = v;
        } else {
            u.parent.right = v;
        }
        v.parent = u.parent;
    }

    private Node minValueNode(Node node) {
        while (node.left != TNULL) {
            node = node.left;
        }
        return node;
    }

    private void fixDelete(Node x) {
        Node s;
        while (x != root && x.color == BLACK) {
            if (x == x.parent.left) {
                s = x.parent.right;
                if (s.color == RED) {
                    s.color = BLACK;
                    x.parent.color = RED;
                    leftRotate(x.parent);
                    s = x.parent.right;
                }
                if (s.left.color == BLACK && s.right.color == BLACK) {
                    s.color = RED;
                    x = x.parent;
                } else {
                    if (s.right.color == BLACK) {
                        s.left.color = BLACK;
                        s.color = RED;
                        rightRotate(s);
                        s = x.parent.right;
                    }
                    s.color = x.parent.color;
                    x.parent.color = BLACK;
                    s.right.color = BLACK;
                    leftRotate(x.parent);
                    x = root;
                }
            } else {
                s = x.parent.left;
                if (s.color == RED) {
                    s.color = BLACK;
                    x.parent.color = RED;
                    rightRotate(x.parent);
                    s = x.parent.left;
                }
                if (s.left.color == BLACK && s.right.color == BLACK) {
                    s.color = RED;
                    x = x.parent;
                } else {
                    if (s.left.color == BLACK) {
                        s.right.color = BLACK;
                        s.color = RED;
                        leftRotate(s);
                        s = x.parent.left;
                    }
                    s.color = x.parent.color;
                    x.parent.color = BLACK;
                    s.left.color = BLACK;
                    rightRotate(x.parent);
                    x = root;
                }
            }
        }
        x.color = BLACK;
    }

    // ---------------------------------------------------------------- added for search frequency

    // Number of words, kept as a counter so this is O(1)
    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    public void clear() {
        root = TNULL;
        size = 0;
    }

    // Visits every word and its count in alphabetical order (iterative in-order walk), O(n)
    public void forEach(BiConsumer<String, Integer> visitor) {
        Deque<Node> stack = new ArrayDeque<>();
        Node node = root;
        while (node != TNULL || !stack.isEmpty()) {
            while (node != TNULL) {
                stack.push(node);
                node = node.left;
            }
            node = stack.pop();
            visitor.accept(node.key, node.count);
            node = node.right;
        }
    }

    // Words in alphabetical order
    public List<String> keys() {
        List<String> out = new ArrayList<>(size);
        forEach((key, count) -> out.add(key));
        return out;
    }

    // Counts in alphabetical order of their words
    public List<Integer> values() {
        List<Integer> out = new ArrayList<>(size);
        forEach((key, count) -> out.add(count));
        return out;
    }

    // Deletes every word drop accepts; returns how many. O(n + r log n) for r deleted
    public int removeIf(Predicate<String> drop) {
        List<String> doomed = new ArrayList<>();
        forEach((key, count) -> {
            if (drop.test(key)) {
                doomed.add(key);
            }
        });
        for (String key : doomed) {
            delete(key);
        }
        return doomed.size();
    }

    // Height in nodes, 0 when empty
    public int height() {
        return height(root);
    }

    // Rotations done since the tree was created, for the AVL comparison (added)
    public long rotations() {
        return rotations;
    }

    // Nodes compared to find the word, hit or miss, for the AVL comparison (added)
    public int nodesVisited(String key) {
        int visited = 0;
        Node node = root;
        while (node != TNULL) {
            visited++;
            int cmp = key.compareTo(node.key);
            if (cmp == 0) {
                break;
            }
            node = cmp < 0 ? node.left : node.right;
        }
        return visited;
    }

    private int height(Node node) {
        if (node == TNULL) {
            return 0;
        }
        return 1 + Math.max(height(node.left), height(node.right));
    }

    // True when the red-black rules hold and words are in search-tree order. Used by tests
    public boolean isValid() {
        if (root.color != BLACK || TNULL.color != BLACK || (root != TNULL && root.parent != null)) {
            return false;
        }
        return blackHeight(root, null, null) >= 0;
    }

    // Black height of the subtree, or -1 when a rule, a parent link or the order is broken
    private int blackHeight(Node node, String low, String high) {
        if (node == TNULL) {
            return 1;
        }
        if ((low != null && node.key.compareTo(low) <= 0) || (high != null && node.key.compareTo(high) >= 0)) {
            return -1;
        }
        if (node.color == RED && (node.left.color == RED || node.right.color == RED)) {
            return -1;
        }
        if ((node.left != TNULL && node.left.parent != node) || (node.right != TNULL && node.right.parent != node)) {
            return -1;
        }
        int left = blackHeight(node.left, low, node.key);
        int right = blackHeight(node.right, node.key, high);
        if (left < 0 || right < 0 || left != right) {
            return -1;
        }
        return left + (node.color == BLACK ? 1 : 0);
    }
}
