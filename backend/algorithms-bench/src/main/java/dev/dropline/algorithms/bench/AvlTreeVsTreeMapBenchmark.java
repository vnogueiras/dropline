package dev.dropline.algorithms.bench;

import dev.dropline.algorithms.avl.AvlTree;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

/**
 * AvlTree (persistent: every put copies a path) vs TreeMap (mutable red-black tree), with the card's workload:
 * 100k inserts, 100k lookups, 10k range queries. Each benchmark method does the whole batch, so the score is
 * milliseconds per batch.
 *
 * <p>Expected: TreeMap wins inserts (it changes nodes in place, AvlTree allocates ~log2(n) new nodes per put);
 * lookups are close (both are balanced binary search trees). The point of AvlTree is lock-free snapshots for
 * concurrent readers, not raw speed.
 *
 * <p>Run: {@code ./mvnw -P bench -pl algorithms-bench -am package -DskipTests} then
 * {@code java -jar algorithms-bench/target/benchmarks.jar}.
 */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(2)
public class AvlTreeVsTreeMapBenchmark {

    private static final int KEYS = 100_000;
    private static final int RANGE_QUERIES = 10_000;
    private static final int RANGE_WIDTH = 100;

    private int[] keys; // random order, so inserts don't favour either tree
    private int[] rangeStarts;
    private AvlTree<Integer, Integer> filledAvl;
    private TreeMap<Integer, Integer> filledTreeMap;

    @Setup(Level.Trial)
    public void setUp() {
        Random random = new Random(42);
        List<Integer> shuffled = new ArrayList<>();
        for (int i = 0; i < KEYS; i++) {
            shuffled.add(i);
        }
        Collections.shuffle(shuffled, random);
        keys = shuffled.stream().mapToInt(Integer::intValue).toArray();
        rangeStarts = random.ints(RANGE_QUERIES, 0, KEYS - RANGE_WIDTH).toArray();

        filledAvl = AvlTree.empty();
        filledTreeMap = new TreeMap<>();
        for (int key : keys) {
            filledAvl = filledAvl.put(key, key);
            filledTreeMap.put(key, key);
        }
    }

    @Benchmark
    public AvlTree<Integer, Integer> insert100kAvlTree() {
        AvlTree<Integer, Integer> tree = AvlTree.empty();
        for (int key : keys) {
            tree = tree.put(key, key);
        }
        return tree;
    }

    @Benchmark
    public TreeMap<Integer, Integer> insert100kTreeMap() {
        TreeMap<Integer, Integer> map = new TreeMap<>();
        for (int key : keys) {
            map.put(key, key);
        }
        return map;
    }

    @Benchmark
    public void lookup100kAvlTree(Blackhole blackhole) {
        for (int key : keys) {
            blackhole.consume(filledAvl.get(key));
        }
    }

    @Benchmark
    public void lookup100kTreeMap(Blackhole blackhole) {
        for (int key : keys) {
            blackhole.consume(filledTreeMap.get(key));
        }
    }

    @Benchmark
    public void range10kAvlTree(Blackhole blackhole) {
        for (int from : rangeStarts) {
            List<Map.Entry<Integer, Integer>> result = filledAvl.range(from, from + RANGE_WIDTH);
            blackhole.consume(result);
        }
    }

    @Benchmark
    public void range10kTreeMap(Blackhole blackhole) {
        for (int from : rangeStarts) {
            // copied into a list, like AvlTree.range returns, so both do the same work
            blackhole.consume(List.copyOf(filledTreeMap.subMap(from, from + RANGE_WIDTH).entrySet()));
        }
    }
}
