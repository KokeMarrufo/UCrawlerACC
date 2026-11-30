package finder.text;

/**
 * Edit distance with insert, delete, substitute and swap-two-adjacent-letters, each cost 1
 * (the "optimal string alignment" form of Damerau–Levenshtein). Swaps are the most common typing
 * slip: plain Levenshtein puts "pyschology" two edits from "psychology", this puts it one.
 *
 * <ul>
 *   <li>{@link #table} fills the full (m+1)×(n+1) dynamic-programming matrix: O(m·n) time and space.</li>
 *   <li>{@link #distance(String, String, int)} only computes the diagonal band
 *       {@code max(1, i-k) ≤ j ≤ min(n, i+k)} of each row; every cell outside the band is k+1,
 *       because reaching it needs more than k inserts or deletes. Time O(k·min(m, n)), space
 *       O(n), and it stops early when a whole band row exceeds k.</li>
 * </ul>
 */
public final class EditDistance {
    private EditDistance() {}

    /** Full matrix: {@code table[i][j]} is the distance between the first i chars of a and the first j chars of b. */
    public static int[][] table(String a, String b) {
        String left = a == null ? "" : a;
        String right = b == null ? "" : b;
        int[][] dp = new int[left.length() + 1][right.length() + 1];
        for (int i = 0; i <= left.length(); i++) {
            dp[i][0] = i;
        }
        for (int j = 0; j <= right.length(); j++) {
            dp[0][j] = j;
        }
        for (int i = 1; i <= left.length(); i++) {
            for (int j = 1; j <= right.length(); j++) {
                int cost = left.charAt(i - 1) == right.charAt(j - 1) ? 0 : 1;
                int best = Math.min(Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1), dp[i - 1][j - 1] + cost);
                if (swapped(left, right, i, j)) {
                    best = Math.min(best, dp[i - 2][j - 2] + 1);
                }
                dp[i][j] = best;
            }
        }
        return dp;
    }

    /** Exact distance from the full matrix. */
    public static int distance(String a, String b) {
        int[][] dp = table(a, b);
        return dp[dp.length - 1][dp[0].length - 1];
    }

    /** Distance capped at {@code limit + 1}: any value above the limit is reported as {@code limit + 1}. */
    public static int distance(String left, String right, int limit) {
        int over = limit + 1;
        if (left == null || right == null || limit < 0) {
            return over;
        }
        if (left.equals(right)) {
            return 0;
        }
        int m = left.length();
        int n = right.length();
        if (Math.abs(m - n) > limit) {
            return over;
        }
        int[] beforePrevious = new int[n + 1];
        int[] previous = new int[n + 1];
        int[] current = new int[n + 1];
        for (int j = 0; j <= n; j++) {
            previous[j] = j <= limit ? j : over;
        }
        for (int i = 1; i <= m; i++) {
            int from = Math.max(1, i - limit);
            int to = Math.min(n, i + limit);
            current[0] = i <= limit ? i : over;
            if (from > 1) {
                current[from - 1] = over;
            }
            int rowMin = from == 1 ? current[0] : over;
            for (int j = from; j <= to; j++) {
                int cost = left.charAt(i - 1) == right.charAt(j - 1) ? 0 : 1;
                int best = previous[j - 1] + cost;
                best = Math.min(best, current[j - 1] + 1);
                if (j <= i - 1 + limit) {
                    best = Math.min(best, previous[j] + 1);
                }
                if (swapped(left, right, i, j)) {
                    best = Math.min(best, beforePrevious[j - 2] + 1);
                }
                current[j] = Math.min(best, over);
                rowMin = Math.min(rowMin, current[j]);
            }
            if (to < n) {
                current[to + 1] = over;
            }
            if (rowMin > limit) {
                return over;
            }
            int[] recycled = beforePrevious;
            beforePrevious = previous;
            previous = current;
            current = recycled;
        }
        return Math.min(previous[n], over);
    }

    /** True when the last two letters of each prefix are the same pair in swapped order. */
    static boolean swapped(String left, String right, int i, int j) {
        return i > 1 && j > 1
                && left.charAt(i - 1) == right.charAt(j - 2)
                && left.charAt(i - 2) == right.charAt(j - 1);
    }
}
