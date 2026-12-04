package dev.dropline.algorithms.avl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.TreeMap;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class AvlTreeTest {

    private static AvlTree<Integer, String> treeOf(int... keys) {
        AvlTree<Integer, String> tree = AvlTree.empty();
        for (int key : keys) {
            tree = tree.put(key, "v" + key);
        }
        return tree;
    }

    @Test
    void emptyTreeHasNothing() {
        AvlTree<Integer, String> tree = AvlTree.empty();

        assertThat(tree.isEmpty()).isTrue();
        assertThat(tree.size()).isZero();
        assertThat(tree.height()).isZero();
        assertThat(tree.get(1)).isEmpty();
        assertThat(tree.floor(1)).isEmpty();
        assertThat(tree.ceiling(1)).isEmpty();
        assertThat(tree.range(0, 10)).isEmpty();
        assertThat(tree.stream()).isEmpty();
        assertThat(tree.shape()).isEqualTo("·");
        assertThat(tree.isValid()).isTrue();
    }

    @Test
    void nullsAreRejected() {
        AvlTree<Integer, String> tree = treeOf(1);

        assertThatNullPointerException().isThrownBy(() -> tree.put(null, "x"));
        assertThatNullPointerException().isThrownBy(() -> tree.put(2, null));
        assertThatNullPointerException().isThrownBy(() -> tree.get(null));
        assertThatNullPointerException().isThrownBy(() -> tree.containsKey(null));
        assertThatNullPointerException().isThrownBy(() -> tree.remove(null));
        assertThatNullPointerException().isThrownBy(() -> tree.floor(null));
        assertThatNullPointerException().isThrownBy(() -> tree.ceiling(null));
        assertThatNullPointerException().isThrownBy(() -> tree.range(null, 1));
        assertThatNullPointerException().isThrownBy(() -> tree.range(1, null));
    }

    @Test
    void acceptsKeysThatAreComparableThroughASupertype() {
        // LocalDate implements Comparable<ChronoLocalDate>, not Comparable<LocalDate>:
        // this compiles only thanks to the bound K extends Comparable<? super K>
        AvlTree<LocalDate, String> tree = AvlTree.<LocalDate, String>empty()
                .put(LocalDate.of(2026, 12, 24), "eve")
                .put(LocalDate.of(2026, 12, 1), "first");

        assertThat(tree.ceiling(LocalDate.of(2026, 12, 2))).contains(Map.entry(LocalDate.of(2026, 12, 24), "eve"));
        assertThat(tree.isValid()).isTrue();
    }

    @Nested
    class Put {

        @Test
        void storesAndFindsValues() {
            AvlTree<Integer, String> tree = treeOf(10, 5, 15, 3);

            assertThat(tree.size()).isEqualTo(4);
            assertThat(tree.get(3)).contains("v3");
            assertThat(tree.get(15)).contains("v15");
            assertThat(tree.get(7)).isEmpty();
            assertThat(tree.containsKey(5)).isTrue();
            assertThat(tree.containsKey(7)).isFalse();
            assertThat(tree.isValid()).isTrue();
        }

        @Test
        void existingKeyGetsTheNewValueWithoutGrowing() {
            AvlTree<Integer, String> tree = treeOf(10, 5, 15).put(15, "new");

            assertThat(tree.size()).isEqualTo(3);
            assertThat(tree.get(15)).contains("new");
            assertThat(tree.shape()).isEqualTo("10(5,15)");
        }

        @Test
        void leavesTheOriginalTreeUnchanged() {
            AvlTree<Integer, String> original = treeOf(10, 5, 15);

            AvlTree<Integer, String> changed = original.put(20, "v20").put(10, "replaced");

            assertThat(original.size()).isEqualTo(3);
            assertThat(original.get(20)).isEmpty();
            assertThat(original.get(10)).contains("v10");
            assertThat(original.shape()).isEqualTo("10(5,15)");
            assertThat(changed.size()).isEqualTo(4);
            assertThat(changed.get(10)).contains("replaced");
        }

        @Test
        void sortedInsertsStayBalanced() {
            // the worst case for a plain binary search tree: it would become a 1023-node linked list
            AvlTree<Integer, String> tree = treeOf(IntStream.range(0, 1023).toArray());

            assertThat(tree.height()).isEqualTo(10); // the minimum possible: 2^10 - 1 = 1023 keys
            assertThat(tree.isValid()).isTrue();
        }
    }

    /** Each rotation case on the smallest tree that triggers it. The diagrams double as failure messages. */
    @Nested
    class Rotations {

        @Test
        void leftLeftRotatesRight() {
            String diagram = """
                        3                2
                       /                / \\
                      2       →        1   3
                     /
                    1
                    """;
            assertThat(treeOf(3, 2, 1).shape()).as(diagram).isEqualTo("2(1,3)");
        }

        @Test
        void rightRightRotatesLeft() {
            String diagram = """
                    1                    2
                     \\                  / \\
                      2       →        1   3
                       \\
                        3
                    """;
            assertThat(treeOf(1, 2, 3).shape()).as(diagram).isEqualTo("2(1,3)");
        }

        @Test
        void leftRightRotatesTheChildLeftThenTheNodeRight() {
            String diagram = """
                      3            3              2
                     /            /              / \\
                    1      →     2       →      1   3
                     \\          /
                      2        1
                    """;
            assertThat(treeOf(3, 1, 2).shape()).as(diagram).isEqualTo("2(1,3)");
        }

        @Test
        void rightLeftRotatesTheChildRightThenTheNodeLeft() {
            String diagram = """
                    1            1                2
                     \\            \\              / \\
                      3    →       2     →      1   3
                     /              \\
                    2                3
                    """;
            assertThat(treeOf(1, 3, 2).shape()).as(diagram).isEqualTo("2(1,3)");
        }

        @Test
        void rotationKeepsTheMiddleSubtreeOnTheOtherSide() {
            String diagram = """
                          5                      3
                         / \\                    / \\
                        3   6     put 1 →      2   5
                       / \\                    /   / \\
                      2   4                  1   4   6
                    """;
            // B (here 4) moves from x's right to y's left: the subtree that changes parent in every rotation
            assertThat(treeOf(5, 3, 6, 2, 4).put(1, "v1").shape()).as(diagram).isEqualTo("3(2(1,·),5(4,6))");
        }
    }

    @Nested
    class Remove {

        @Test
        void removesALeaf() {
            AvlTree<Integer, String> tree = treeOf(10, 5, 15).remove(5);

            assertThat(tree.size()).isEqualTo(2);
            assertThat(tree.shape()).isEqualTo("10(·,15)");
        }

        @Test
        void removesANodeWithOnlyARightChild() {
            assertThat(treeOf(10, 5, 15, 20).remove(15).shape()).isEqualTo("10(5,20)");
        }

        @Test
        void removesANodeWithOnlyALeftChild() {
            assertThat(treeOf(10, 5, 15, 12).remove(15).shape()).isEqualTo("10(5,12)");
        }

        @Test
        void removesANodeWithTwoChildrenUsingItsSuccessor() {
            AvlTree<Integer, String> tree = treeOf(10, 5, 15, 3, 7, 12, 20).remove(10);

            assertThat(tree.shape()).isEqualTo("12(5(3,7),15(·,20))");
            assertThat(tree.get(12)).contains("v12"); // the successor moved up with its value
        }

        @Test
        void rebalancesAfterRemoving() {
            // removing 1 leaves 3 right-heavy by 2: an RR rotation
            assertThat(treeOf(2, 1, 3, 4).remove(1).shape()).isEqualTo("3(2,4)");
        }

        @Test
        void removingTheLastKeyGivesAnEmptyTree() {
            assertThat(treeOf(1).remove(1).isEmpty()).isTrue();
        }

        @Test
        void missingKeyReturnsTheSameInstance() {
            AvlTree<Integer, String> tree = treeOf(10, 5, 15);

            assertThat(tree.remove(99)).isSameAs(tree);
        }

        @Test
        void leavesTheOriginalTreeUnchanged() {
            AvlTree<Integer, String> original = treeOf(10, 5, 15);

            original.remove(10);

            assertThat(original.shape()).isEqualTo("10(5,15)");
        }
    }

    @Nested
    class Queries {

        private final AvlTree<Integer, String> tree = treeOf(10, 20, 30, 40, 50);

        @Test
        void floorIsTheGreatestKeyAtOrBelow() {
            assertThat(tree.floor(30)).contains(Map.entry(30, "v30"));
            assertThat(tree.floor(35)).contains(Map.entry(30, "v30"));
            assertThat(tree.floor(99)).contains(Map.entry(50, "v50"));
            assertThat(tree.floor(5)).isEmpty();
        }

        @Test
        void ceilingIsTheSmallestKeyAtOrAbove() {
            assertThat(tree.ceiling(30)).contains(Map.entry(30, "v30"));
            assertThat(tree.ceiling(35)).contains(Map.entry(40, "v40"));
            assertThat(tree.ceiling(5)).contains(Map.entry(10, "v10"));
            assertThat(tree.ceiling(99)).isEmpty();
        }

        @Test
        void rangeIncludesFromAndExcludesTo() {
            assertThat(tree.range(20, 40)).containsExactly(Map.entry(20, "v20"), Map.entry(30, "v30"));
            assertThat(tree.range(15, 45)).extracting(Map.Entry::getKey).containsExactly(20, 30, 40);
            assertThat(tree.range(30, 30)).isEmpty();
            assertThat(tree.range(0, 100)).hasSize(5);
        }

        @Test
        void rangeRejectsFromAfterTo() {
            assertThatIllegalArgumentException().isThrownBy(() -> tree.range(40, 20));
        }

        @Test
        void streamIsInKeyOrderAndLazy() {
            AvlTree<Integer, String> shuffled = treeOf(40, 10, 50, 30, 20);

            assertThat(shuffled.stream()).extracting(Map.Entry::getKey).containsExactly(10, 20, 30, 40, 50);
            assertThat(shuffled.stream().limit(2)).extracting(Map.Entry::getKey).containsExactly(10, 20);
            assertThat(shuffled.stream().spliterator().getExactSizeIfKnown()).isEqualTo(5);
        }
    }

    // ---- properties: random operations compared with TreeMap ----------------------------------------------------

    static LongStream seeds() {
        return LongStream.rangeClosed(1, 1_000);
    }

    /**
     * Property test without a library (jqwik doesn't support JUnit 6 yet, see P1-20): 1,000 seeded runs of random
     * puts and removes, with TreeMap (the JDK's red-black tree) as the reference. Fixed seeds, so a failure always
     * reproduces: the seed is in the test name.
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void behavesLikeTreeMap(long seed) {
        Random random = new Random(seed);
        AvlTree<Integer, Integer> tree = AvlTree.empty();
        TreeMap<Integer, Integer> reference = new TreeMap<>();

        for (int step = 0; step < 200; step++) {
            int key = random.nextInt(100); // small key space: many replaces and removes of existing keys
            if (random.nextInt(3) == 0) {
                tree = tree.remove(key);
                reference.remove(key);
            } else {
                tree = tree.put(key, step);
                reference.put(key, step);
            }
            assertThat(tree.isValid()).as("AVL invariants after step %d", step).isTrue();
        }

        assertThat(tree.size()).isEqualTo(reference.size());
        assertThat((double) tree.height()).isLessThanOrEqualTo(maxAvlHeight(tree.size()));
        assertThat(tree.stream().toList()).isEqualTo(new ArrayList<>(reference.entrySet()));

        int probe = random.nextInt(110) - 5;
        int to = probe + random.nextInt(40);
        assertThat(tree.get(probe)).isEqualTo(Optional.ofNullable(reference.get(probe)));
        assertThat(tree.floor(probe).orElse(null)).isEqualTo(copy(reference.floorEntry(probe)));
        assertThat(tree.ceiling(probe).orElse(null)).isEqualTo(copy(reference.ceilingEntry(probe)));
        assertThat(tree.range(probe, to))
                .isEqualTo(new ArrayList<>(reference.subMap(probe, to).entrySet()));
    }

    @ParameterizedTest(name = "{0} random keys")
    @ValueSource(ints = {10, 1_000, 50_000})
    void heightStaysWithinTheAvlBound(int count) {
        AvlTree<Integer, String> tree = AvlTree.empty();
        Random random = new Random(count);
        for (int i = 0; i < count; i++) {
            tree = tree.put(random.nextInt(), "x");
        }

        assertThat((double) tree.height()).isLessThanOrEqualTo(maxAvlHeight(tree.size()));
    }

    // an AVL tree with n keys is never higher than 1.4405 · log2(n + 2) - 0.3277
    private static double maxAvlHeight(int size) {
        return 1.4405 * (Math.log(size + 2) / Math.log(2)) - 0.3277;
    }

    // TreeMap's floorEntry/ceilingEntry are snapshots with TreeMap's own equals; Map.entry compares the same way
    private static Map.Entry<Integer, Integer> copy(Map.Entry<Integer, Integer> entry) {
        return entry == null ? null : Map.entry(entry.getKey(), entry.getValue());
    }
}
