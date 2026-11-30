package finder.index;

import java.util.Arrays;

/** Positions of one token inside one document, stored in a growable int array. */
public final class Posting {
    private final String docId;
    private int[] positions = new int[4];
    private int size;

    public Posting(String docId) {
        this.docId = docId;
    }

    void add(int position) {
        if (size == positions.length) {
            positions = Arrays.copyOf(positions, size * 2);
        }
        positions[size++] = position;
    }

    public String docId() {
        return docId;
    }

    /** How many times the token occurs in the document. */
    public int count() {
        return size;
    }

    public int[] positions() {
        return Arrays.copyOf(positions, size);
    }

    /** Binary search; positions are appended in reading order, so the array is sorted. */
    public boolean contains(int position) {
        return Arrays.binarySearch(positions, 0, size, position) >= 0;
    }

    /** First token position, used to pick a snippet. */
    public int firstPosition() {
        return size == 0 ? -1 : positions[0];
    }
}
