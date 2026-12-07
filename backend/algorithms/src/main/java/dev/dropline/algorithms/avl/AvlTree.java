package dev.dropline.algorithms.avl;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * An immutable (persistent), self-balancing binary search tree: a sorted map.
 *
 * <p>Every "change" ({@link #put}, {@link #remove}) returns a <em>new</em> tree and leaves this one untouched. Only
 * the nodes on the path from the root to the changed key are copied, O(log n); every other subtree is shared between
 * the old and the new tree. So a reader holding a tree can never see it change, which lets the event timeline swap
 * trees through an {@code AtomicReference} without any locking (P1-21).
 *
 * <p>The AVL invariant (the heights of every node's two subtrees differ by at most 1) keeps the height below
 * ~1.44·log₂(n + 2). That bounds every operation to O(log n), and it bounds the depth of the recursive algorithms
 * below: about 30 levels for a billion keys, so there is no risk of a {@link StackOverflowError}.
 *
 * <p>Keys and values must not be {@code null} (like {@link Map#of}): a {@code null} value would make
 * {@link #get} ambiguous, and entries are returned as {@link Map#entry}, which rejects {@code null}.
 *
 * @param <K> the key type; comparable to itself or to a supertype (for example {@code LocalDate}, which is a
 *     {@code Comparable<ChronoLocalDate>})
 * @param <V> the value type
 */
public final class AvlTree<K extends Comparable<? super K>, V> {

    private record Node<K, V>(K key, V value, Node<K, V> left, Node<K, V> right, int height) {}

    // every empty tree is the same: immutable, so one shared instance is enough (like List.of())
    private static final AvlTree<?, ?> EMPTY = new AvlTree<>(null, 0);

    private final Node<K, V> root;
    private final int size;

    private AvlTree(Node<K, V> root, int size) {
        this.root = root;
        this.size = size;
    }

    /** The empty tree. */
    @SuppressWarnings("unchecked") // safe: the empty tree contains no K and no V
    public static <K extends Comparable<? super K>, V> AvlTree<K, V> empty() {
        return (AvlTree<K, V>) EMPTY;
    }

    /** The number of keys, O(1). */
    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return root == null;
    }

    /** Height of the tree (0 when empty), O(1). */
    public int height() {
        return height(root);
    }

    // ---- reading ------------------------------------------------------------------------------------------------

    /** The value for {@code key}, O(log n). */
    public Optional<V> get(K key) {
        Objects.requireNonNull(key, "key");
        return Optional.ofNullable(find(root, key)).map(Node::value);
    }

    /** Whether {@code key} is in the tree, O(log n). */
    public boolean containsKey(K key) {
        Objects.requireNonNull(key, "key");
        return find(root, key) != null;
    }

    /** The entry with the greatest key ≤ {@code key}, O(log n). */
    public Optional<Map.Entry<K, V>> floor(K key) {
        Objects.requireNonNull(key, "key");
        return Optional.ofNullable(floor(root, key)).map(AvlTree::entry);
    }

    /** The entry with the smallest key ≥ {@code key}, O(log n). The calendar's "next event after X". */
    public Optional<Map.Entry<K, V>> ceiling(K key) {
        Objects.requireNonNull(key, "key");
        return Optional.ofNullable(ceiling(root, key)).map(AvlTree::entry);
    }

    /** The entry with the smallest key ≥ {@code key}, O(log n). The calendar's "next event after X". */
    public Optional<Map.Entry<K, V>> higher(K key) {
        Objects.requireNonNull(key, "key");
        return Optional.ofNullable(higher(root, key)).map(AvlTree::entry);
    }

    /**
     * All entries with {@code fromInclusive ≤ key < toExclusive}, in key order. O(log n + k) for k results: the
     * recursive walk skips every subtree that lies completely outside the range.
     */
    public List<Map.Entry<K, V>> range(K fromInclusive, K toExclusive) {
        Objects.requireNonNull(fromInclusive, "fromInclusive");
        Objects.requireNonNull(toExclusive, "toExclusive");
        if (fromInclusive.compareTo(toExclusive) > 0) {
            throw new IllegalArgumentException("fromInclusive " + fromInclusive + " > toExclusive " + toExclusive);
        }
        List<Map.Entry<K, V>> result = new ArrayList<>();
        range(root, fromInclusive, toExclusive, result);
        return List.copyOf(result);
    }

    /**
     * All entries in key order. Lazy: entries are produced one by one with an explicit stack (O(height) memory), so a
     * {@code limit(10)} on a huge tree touches only about 10 + height nodes.
     */
    public Stream<Map.Entry<K, V>> stream() {
        return StreamSupport.stream(new InOrderSpliterator<>(root, size), false);
    }

    // ---- changing (returns a new tree) ----------------------------------------------------------------------

    /**
     * Returns a new tree with {@code key} mapped to {@code value}; this tree is unchanged. An existing key keeps its
     * place and gets the new value. O(log n).
     */
    public AvlTree<K, V> put(K key, V value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        // the recursion returns only the new subtree, so ask first whether the key is new: one more O(log n) walk,
        // much simpler than returning a (node, added) pair from every recursive call
        int newSize = find(root, key) == null ? size + 1 : size;
        return new AvlTree<>(put(root, key, value), newSize);
    }

    /**
     * Returns a new tree without {@code key}; this tree is unchanged. If the key isn't there, returns {@code this}:
     * nothing changed, so there is nothing to copy. O(log n).
     */
    public AvlTree<K, V> remove(K key) {
        Objects.requireNonNull(key, "key");
        if (find(root, key) == null) {
            return this;
        }
        return new AvlTree<>(remove(root, key), size - 1);
    }

    // ---- recursive algorithms ---------------------------------------------------------------------------------
    // Each returns the root of the new subtree. On the way back up, every node on the path is rebuilt around its
    // new child (with a new height) and rebalanced: that is where the AVL rotations happen.

    private static <K extends Comparable<? super K>, V> Node<K, V> put(Node<K, V> node, K key, V value) {
        if (node == null) {
            return new Node<>(key, value, null, null, 1);
        }
        int cmp = key.compareTo(node.key());
        if (cmp < 0) {
            return rebalance(node(node.key(), node.value(), put(node.left(), key, value), node.right()));
        }
        if (cmp > 0) {
            return rebalance(node(node.key(), node.value(), node.left(), put(node.right(), key, value)));
        }
        // same key: replace the value, keep the shape (no height change, nothing to rebalance)
        return node(key, value, node.left(), node.right());
    }

    // only called when the key exists (see remove(K)), so the recursion always ends at the key, never at null
    private static <K extends Comparable<? super K>, V> Node<K, V> remove(Node<K, V> node, K key) {
        int cmp = key.compareTo(node.key());
        if (cmp < 0) {
            return rebalance(node(node.key(), node.value(), remove(node.left(), key), node.right()));
        }
        if (cmp > 0) {
            return rebalance(node(node.key(), node.value(), node.left(), remove(node.right(), key)));
        }
        // found it. Zero or one child: the child (or null) takes its place
        if (node.left() == null) {
            return node.right();
        }
        if (node.right() == null) {
            return node.left();
        }
        // two children: the in-order successor (smallest key on the right) takes its place,
        // which keeps every left key smaller and every right key larger
        Node<K, V> successor = min(node.right());
        return rebalance(node(successor.key(), successor.value(), node.left(), removeMin(node.right())));
    }

    private static <K, V> Node<K, V> min(Node<K, V> node) {
        return node.left() == null ? node : min(node.left());
    }

    private static <K, V> Node<K, V> removeMin(Node<K, V> node) {
        if (node.left() == null) {
            return node.right();
        }
        return rebalance(node(node.key(), node.value(), removeMin(node.left()), node.right()));
    }

    private static <K extends Comparable<? super K>, V> Node<K, V> find(Node<K, V> node, K key) {
        if (node == null) {
            return null;
        }
        int cmp = key.compareTo(node.key());
        if (cmp == 0) {
            return node;
        }
        return find(cmp < 0 ? node.left() : node.right(), key);
    }

    private static <K extends Comparable<? super K>, V> Node<K, V> floor(Node<K, V> node, K key) {
        if (node == null) {
            return null;
        }
        int cmp = key.compareTo(node.key());
        if (cmp == 0) {
            return node;
        }
        if (cmp < 0) {
            return floor(node.left(), key); // everything here and to the right is too big
        }
        // node is a candidate, but there may be a closer key in its right subtree
        Node<K, V> closer = floor(node.right(), key);
        return closer != null ? closer : node;
    }

    // mirror image of floor
    private static <K extends Comparable<? super K>, V> Node<K, V> ceiling(Node<K, V> node, K key) {
        if (node == null) {
            return null;
        }
        int cmp = key.compareTo(node.key());
        if (cmp == 0) {
            return node;
        }
        if (cmp > 0) {
            return ceiling(node.right(), key);
        }
        Node<K, V> closer = ceiling(node.left(), key);
        return closer != null ? closer : node;
    }

    private static <K extends Comparable<? super K>, V> Node<K, V> higher(Node<K, V> node, K key) {
        if (node == null) {
            return null;
        }
        if (key.compareTo(node.key()) >= 0) {
            return higher(node.right(), key); // node is not higher than key, and neither is anything on its left
        }
        Node<K, V> closer = higher(node.left(), key); // node is a candidate; maybe there's a closer one on the left
        return closer != null ? closer : node;
    }

    // In-order walk (left, node, right) that prunes: a left subtree only holds smaller keys, so it is skipped when
    // the node is already below the range; the right subtree is skipped when the node is already at or past the end.
    private static <K extends Comparable<? super K>, V> void range(
            Node<K, V> node, K from, K to, List<Map.Entry<K, V>> result) {
        if (node == null) {
            return;
        }
        boolean aboveFrom = node.key().compareTo(from) > 0;
        boolean belowTo = node.key().compareTo(to) < 0;
        if (aboveFrom) {
            range(node.left(), from, to, result);
        }
        if (node.key().compareTo(from) >= 0 && belowTo) {
            result.add(entry(node));
        }
        if (belowTo) {
            range(node.right(), from, to, result);
        }
    }

    // ---- AVL balancing ----------------------------------------------------------------------------------------

    /** The only way nodes are built after insertion: the height is always computed from the children, O(1). */
    private static <K, V> Node<K, V> node(K key, V value, Node<K, V> left, Node<K, V> right) {
        return new Node<>(key, value, left, right, 1 + Math.max(height(left), height(right)));
    }

    private static int height(Node<?, ?> node) {
        return node == null ? 0 : node.height();
    }

    /** Left height minus right height. AVL keeps it in -1..1; right after one put or remove it can be -2 or 2. */
    private static int balance(Node<?, ?> node) {
        return height(node.left()) - height(node.right());
    }

    /**
     * Restores |balance| ≤ 1 at this node, assuming both children are already valid AVL trees.
     *
     * <pre>
     *   LL  left-heavy, left child left-heavy or even     → rotate right
     *   LR  left-heavy, left child right-heavy            → rotate the left child left, then this node right
     *   RR  right-heavy, right child right-heavy or even  → rotate left
     *   RL  right-heavy, right child left-heavy           → rotate the right child right, then this node left
     * </pre>
     */
    private static <K, V> Node<K, V> rebalance(Node<K, V> node) {
        return switch (balance(node)) {
            case 2 ->
                balance(node.left()) >= 0
                        ? rotateRight(node) // LL
                        : rotateRight(node(node.key(), node.value(), rotateLeft(node.left()), node.right())); // LR
            case -2 ->
                balance(node.right()) <= 0
                        ? rotateLeft(node) // RR
                        : rotateLeft(node(node.key(), node.value(), node.left(), rotateRight(node.right()))); // RL
            default -> node; // -1, 0, 1: already balanced (one put/remove never makes it worse than ±2)
        };
    }

    /*
     *        y                x
     *       / \              / \
     *      x   C    →       A   y
     *     / \                  / \
     *    A   B                B   C
     *
     * A < x < B < y < C stays true; only x and y are rebuilt, A, B and C are shared.
     */
    private static <K, V> Node<K, V> rotateRight(Node<K, V> y) {
        Node<K, V> x = y.left();
        return node(x.key(), x.value(), x.left(), node(y.key(), y.value(), x.right(), y.right()));
    }

    // mirror image of rotateRight
    private static <K, V> Node<K, V> rotateLeft(Node<K, V> x) {
        Node<K, V> y = x.right();
        return node(y.key(), y.value(), node(x.key(), x.value(), x.left(), y.left()), y.right());
    }

    private static <K, V> Map.Entry<K, V> entry(Node<K, V> node) {
        return Map.entry(node.key(), node.value()); // Java 9: immutable entry
    }

    // ---- in-order iteration -------------------------------------------------------------------------------------

    /** In-order traversal without recursion: the stack holds the nodes on the path that still wait for their turn. */
    private static final class InOrderSpliterator<K, V> extends Spliterators.AbstractSpliterator<Map.Entry<K, V>> {
        private final Deque<Node<K, V>> stack = new ArrayDeque<>();

        InOrderSpliterator(Node<K, V> root, int size) {
            super(
                    size,
                    Spliterator.ORDERED
                            | Spliterator.DISTINCT
                            | Spliterator.NONNULL
                            | Spliterator.IMMUTABLE
                            | Spliterator.SIZED);
            pushLeftSpine(root);
        }

        // the smallest key of a subtree is at the end of its left spine
        private void pushLeftSpine(Node<K, V> node) {
            for (Node<K, V> current = node; current != null; current = current.left()) {
                stack.push(current);
            }
        }

        @Override
        public boolean tryAdvance(Consumer<? super Map.Entry<K, V>> action) {
            if (stack.isEmpty()) {
                return false;
            }
            Node<K, V> node = stack.pop();
            pushLeftSpine(node.right()); // next come the keys between this node and its parent
            action.accept(entry(node));
            return true;
        }
    }

    /**
     * The tree's shape in one line, for tests: {@code key(left,right)}, {@code ·} for a missing child, and a leaf as
     * just its key. {@code 2(1,3)} is 2 with children 1 and 3.
     */
    String shape() {
        return shape(root);
    }

    private static String shape(Node<?, ?> node) {
        if (node == null) {
            return "·";
        }
        if (node.left() == null && node.right() == null) {
            return String.valueOf(node.key());
        }
        return node.key() + "(" + shape(node.left()) + "," + shape(node.right()) + ")";
    }

    // ---- invariant checker for tests --------------------------------------------------------------------------

    /**
     * Checks every invariant, O(n): keys strictly ordered, every stored height equal to the recomputed one, every
     * balance factor in -1..1, and {@code size} equal to the number of nodes. Package-private: for tests only.
     */
    boolean isValid() {
        return isValid(root, null, null) && count(root) == size;
    }

    private static <K extends Comparable<? super K>> boolean isValid(Node<K, ?> node, K lower, K upper) {
        if (node == null) {
            return true;
        }
        boolean ordered = (lower == null || node.key().compareTo(lower) > 0)
                && (upper == null || node.key().compareTo(upper) < 0);
        return ordered
                && node.height() == computeHeight(node)
                && Math.abs(balance(node)) <= 1
                && isValid(node.left(), lower, node.key())
                && isValid(node.right(), node.key(), upper);
    }

    // the definition of height, recomputed from scratch: O(n), only for the checker
    private static int computeHeight(Node<?, ?> node) {
        return node == null ? 0 : 1 + Math.max(computeHeight(node.left()), computeHeight(node.right()));
    }

    private static int count(Node<?, ?> node) {
        return node == null ? 0 : 1 + count(node.left()) + count(node.right());
    }
}
