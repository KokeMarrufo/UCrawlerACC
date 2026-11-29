package finder.text;

/**
 * Levenshtein distance (insert, delete, substitute, each cost 1).
 *
 * <p>{@link #table} fills the full (m+1)×(n+1) dynamic-programming matrix, the textbook version.
 * {@link #distance(String, String, int)} computes the same value with two rows and stops as soon
 * as every cell of a row exceeds the limit; the spell checker uses that one because it compares
 * the query against thousands of vocabulary words and only cares about distances up to 2.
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
                dp[i][j] = Math.min(Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1), dp[i - 1][j - 1] + cost);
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
        if (left == null || right == null) {
            return limit + 1;
        }
        if (left.equals(right)) {
            return 0;
        }
        if (Math.abs(left.length() - right.length()) > limit) {
            return limit + 1;
        }
        int rows = left.length();
        int cols = right.length();
        int[] previous = new int[cols + 1];
        int[] current = new int[cols + 1];
        for (int j = 0; j <= cols; j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= rows; i++) {
            current[0] = i;
            int rowMin = current[0];
            for (int j = 1; j <= cols; j++) {
                int cost = left.charAt(i - 1) == right.charAt(j - 1) ? 0 : 1;
                int insert = current[j - 1] + 1;
                int delete = previous[j] + 1;
                int replace = previous[j - 1] + cost;
                current[j] = Math.min(insert, Math.min(delete, replace));
                if (current[j] < rowMin) {
                    rowMin = current[j];
                }
            }
            if (rowMin > limit) {
                return limit + 1;
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[cols] > limit ? limit + 1 : previous[cols];
    }
}
