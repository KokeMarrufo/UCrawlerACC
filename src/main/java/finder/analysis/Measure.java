package finder.analysis;

import java.util.function.Supplier;

/** Timing and heap measurement shared by the benchmarks. Not used by the portal. */
final class Measure {
    static final int ROUNDS = 9;         // timed rounds; the median is reported
    static final int WARMUP = 3;         // untimed rounds first, so the JIT has compiled the code
    static final int MEMORY_COPIES = 8;  // structures kept alive at once for the heap measure
    private static long sink;            // keeps the JIT from removing timed work

    private Measure() {}

    /** Median wall time of one run, after warm-up runs. */
    static double medianMillis(Supplier<Object> work) {
        for (int i = 0; i < WARMUP; i++) {
            sink += work.get().hashCode();
        }
        double[] times = new double[ROUNDS];
        for (int i = 0; i < ROUNDS; i++) {
            long start = System.nanoTime();
            sink += work.get().hashCode();
            times[i] = (System.nanoTime() - start) / 1_000_000.0;
        }
        // insertion sort: the course rules keep library sorting out of the code
        for (int i = 1; i < times.length; i++) {
            double value = times[i];
            int j = i - 1;
            while (j >= 0 && times[j] > value) {
                times[j + 1] = times[j];
                j--;
            }
            times[j + 1] = value;
        }
        return times[ROUNDS / 2];
    }

    /** Heap growth per structure, with several copies alive so one measurement is not noise. */
    static long heapBytes(Supplier<Object> build) throws InterruptedException {
        Object[] keep = new Object[MEMORY_COPIES];
        long before = usedAfterGc();
        for (int i = 0; i < keep.length; i++) {
            keep[i] = build.get();
        }
        long after = usedAfterGc();
        sink += keep.length + keep[0].hashCode();
        return (after - before) / keep.length;
    }

    private static long usedAfterGc() throws InterruptedException {
        Runtime runtime = Runtime.getRuntime();
        for (int i = 0; i < 4; i++) {
            System.gc();
            Thread.sleep(60);
        }
        return runtime.totalMemory() - runtime.freeMemory();
    }

    /** True for a non-empty word of a-z only: the words the trie and the trending counts take. */
    static boolean lettersOnly(String word) {
        if (word.isEmpty()) {
            return false;
        }
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c < 'a' || c > 'z') {
                return false;
            }
        }
        return true;
    }
}
