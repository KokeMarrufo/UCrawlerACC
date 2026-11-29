package finder.rank;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Top-down mergesort, O(n log n) in every case and stable: items that compare equal keep their
 * input order. Stability is why it orders the weighted and "program fit" lists, where many programs
 * share a score and the earlier (keyword-ranked) order should survive the tie.
 */
public final class MergeSort {
    private MergeSort() {}

    /** Returns a new list sorted so that {@code comparator} says each item comes before the next. */
    @SuppressWarnings("unchecked")
    public static <T> List<T> sort(List<T> items, Comparator<? super T> comparator) {
        if (items == null || items.isEmpty()) {
            return new ArrayList<>();
        }
        Object[] array = items.toArray();
        Object[] buffer = new Object[array.length];
        sort(array, buffer, 0, array.length, (Comparator<Object>) comparator);
        List<T> out = new ArrayList<>(array.length);
        for (Object item : array) {
            out.add((T) item);
        }
        return out;
    }

    private static void sort(Object[] items, Object[] buffer, int lo, int hi, Comparator<Object> comparator) {
        if (hi - lo <= 1) {
            return;
        }
        int mid = (lo + hi) >>> 1;
        sort(items, buffer, lo, mid, comparator);
        sort(items, buffer, mid, hi, comparator);
        if (comparator.compare(items[mid - 1], items[mid]) <= 0) {
            return;
        }
        int left = lo;
        int right = mid;
        int out = lo;
        while (left < mid && right < hi) {
            // "<=" takes from the left run on ties, which is what makes the sort stable
            if (comparator.compare(items[left], items[right]) <= 0) {
                buffer[out++] = items[left++];
            } else {
                buffer[out++] = items[right++];
            }
        }
        while (left < mid) {
            buffer[out++] = items[left++];
        }
        while (right < hi) {
            buffer[out++] = items[right++];
        }
        System.arraycopy(buffer, lo, items, lo, hi - lo);
    }
}
