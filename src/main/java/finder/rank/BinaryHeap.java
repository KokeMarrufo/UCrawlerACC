package finder.rank;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * Array-backed binary max-heap. The comparator decides priority: a positive compare means the
 * first value is higher and belongs closer to the root.
 *
 * <p>{@link #of} builds a heap from n items bottom-up in O(n) (Floyd's method), which is what the
 * keyword ranker uses: build once from every matching page, then pop only the top k results in
 * O(k log n) instead of sorting all n.
 */
public final class BinaryHeap<T> {
    private final List<T> heap;
    private final Comparator<T> comparator;

    public BinaryHeap(Comparator<T> comparator) {
        if (comparator == null) {
            throw new IllegalArgumentException("Heap comparator is required");
        }
        this.comparator = comparator;
        this.heap = new ArrayList<>();
    }

    /** Bottom-up heap construction in O(n). */
    public static <T> BinaryHeap<T> of(Collection<T> items, Comparator<T> comparator) {
        BinaryHeap<T> built = new BinaryHeap<>(comparator);
        if (items != null) {
            built.heap.addAll(items);
            for (int i = built.heap.size() / 2 - 1; i >= 0; i--) {
                built.siftDown(i);
            }
        }
        return built;
    }

    public void push(T value) {
        heap.add(value);
        siftUp(heap.size() - 1);
    }

    public T pop() {
        if (heap.isEmpty()) {
            throw new NoSuchElementException("Heap is empty");
        }
        T top = heap.get(0);
        T last = heap.remove(heap.size() - 1);
        if (!heap.isEmpty()) {
            heap.set(0, last);
            siftDown(0);
        }
        return top;
    }

    public T peek() {
        if (heap.isEmpty()) {
            throw new NoSuchElementException("Heap is empty");
        }
        return heap.get(0);
    }

    /** Pops up to {@code k} items in priority order. */
    public List<T> popTop(int k) {
        List<T> out = new ArrayList<>(Math.max(0, Math.min(k, heap.size())));
        while (out.size() < k && !heap.isEmpty()) {
            out.add(pop());
        }
        return out;
    }

    public boolean isEmpty() {
        return heap.isEmpty();
    }

    public int size() {
        return heap.size();
    }

    private void siftUp(int index) {
        while (index > 0) {
            int parent = (index - 1) / 2;
            if (comparator.compare(heap.get(index), heap.get(parent)) <= 0) {
                break;
            }
            swap(index, parent);
            index = parent;
        }
    }

    private void siftDown(int index) {
        int size = heap.size();
        while (true) {
            int left = index * 2 + 1;
            int right = left + 1;
            int best = index;
            if (left < size && comparator.compare(heap.get(left), heap.get(best)) > 0) {
                best = left;
            }
            if (right < size && comparator.compare(heap.get(right), heap.get(best)) > 0) {
                best = right;
            }
            if (best == index) {
                return;
            }
            swap(index, best);
            index = best;
        }
    }

    private void swap(int left, int right) {
        T tmp = heap.get(left);
        heap.set(left, heap.get(right));
        heap.set(right, tmp);
    }
}
