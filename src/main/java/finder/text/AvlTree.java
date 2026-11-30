package finder.text;

import java.util.ArrayList;
import java.util.List;

/**
 * AVL tree of vocabulary words: the spell checker's dictionary.
 * Rotations keep the height O(log n) however the words arrive (the catalog is close to sorted,
 * which would turn a plain binary search tree into a linked list), so "is this query word in the
 * vocabulary?" is a logarithmic lookup and an in-order walk yields the words alphabetically.
 * Spelling candidates come from the trie ({@link Trie#withinDistance}), not from walking this tree.
 */
public final class AvlTree {
    private Node root;
    private int size;

    public void insert(String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        root = insert(root, key);
    }

    public boolean contains(String key) {
        if (key == null) {
            return false;
        }
        Node node = root;
        while (node != null) {
            int cmp = key.compareTo(node.key);
            if (cmp == 0) {
                return true;
            }
            node = cmp < 0 ? node.left : node.right;
        }
        return false;
    }

    public int height() {
        return height(root);
    }

    /** Number of distinct words, kept as a counter so this is O(1). */
    public int size() {
        return size;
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
        List<String> out = new ArrayList<>();
        inOrder(root, out);
        return out;
    }

    /** Visits every word in alphabetical order without copying the tree into a list. */
    public void forEachInOrder(java.util.function.Consumer<String> visitor) {
        java.util.ArrayDeque<Node> stack = new java.util.ArrayDeque<>();
        Node node = root;
        while (node != null || !stack.isEmpty()) {
            while (node != null) {
                stack.push(node);
                node = node.left;
            }
            node = stack.pop();
            visitor.accept(node.key);
            node = node.right;
        }
    }

    /** True when every node's subtrees differ in height by at most one and keys are ordered. Used by tests. */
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
        if (left < 0 || right < 0 || Math.abs(left - right) > 1) {
            return -1;
        }
        return 1 + Math.max(left, right);
    }

    private Node insert(Node node, String key) {
        if (node == null) {
            size++;
            return new Node(key);
        }
        int cmp = key.compareTo(node.key);
        if (cmp < 0) {
            node.left = insert(node.left, key);
        } else if (cmp > 0) {
            node.right = insert(node.right, key);
        } else {
            return node;
        }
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
        Node x = y.left;
        Node moved = x.right;
        x.right = y;
        y.left = moved;
        updateHeight(y);
        updateHeight(x);
        return x;
    }

    private Node rotateLeft(Node x) {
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

    private void inOrder(Node node, List<String> out) {
        if (node == null) {
            return;
        }
        inOrder(node.left, out);
        out.add(node.key);
        inOrder(node.right, out);
    }

    private static final class Node {
        private final String key;
        private Node left;
        private Node right;
        private int height = 1;

        private Node(String key) {
            this.key = key;
        }
    }
}
