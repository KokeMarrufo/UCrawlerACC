package finder.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Copy detection for application statements on the advisor desk.
 *
 * <ul>
 *   <li><b>How much of statement A also appears in B, in order:</b> the longest common subsequence
 *       (LCS) of their word sequences, by dynamic programming with two rows: O(n·m) time, O(m)
 *       space. Overlap % = LCS / words in A. LCS tolerates the small edits a copier makes (a changed
 *       name, an inserted adjective), which a plain exact match would not.</li>
 *   <li><b>Which passages were copied:</b> the longest common word-runs (contiguous), by the
 *       same two-row DP; runs shorter than {@link #MIN_RUN} words are ignored, so shared phrases
 *       such as "the Master of Data Science" are never reported.</li>
 *   <li><b>Where to highlight:</b> each copied run is a word pattern searched in the statement with
 *       Knuth–Morris–Pratt, O(n + p) per run, so every occurrence is marked, with its character
 *       offsets in the original text.</li>
 * </ul>
 *
 * Statements are capped at 2,000 characters (about 350 words), so one pair costs about 0.1 M cells.
 */
public final class StatementOverlap {
    /** A copied passage must be at least this many words in a row. */
    public static final int MIN_RUN = 8;
    /** Flag another applicant's statement when this share of the words is shared in order... */
    public static final int FLAG_PERCENT = 50;
    /** ...or when one copied passage is at least this long, whatever the share. */
    public static final int LONG_RUN = 20;
    /** Flag the program page when this many words of the statement are copied passages from it. */
    public static final int PAGE_COPIED_WORDS = 15;

    /** A web or e-mail address is one word, so a pasted link cannot fake a long copied passage. */
    private static final Pattern WORD = Pattern.compile(
            "(?:https?://|www\\.)[^\\s<>\"]+|[\\p{L}\\p{N}._%+-]+@[\\p{L}\\p{N}.-]+|[\\p{L}\\p{N}]+(?:'[\\p{L}]+)?");

    private StatementOverlap() {}

    /** A word of the original text, folded for comparison, with its character offsets. */
    public record Token(String word, int start, int end) {}

    /** A copied passage: where it starts in A (word index), how many words, and where it is in B. */
    public record Run(int startA, int startB, int length) {}

    /** The comparison of statement A with one source B. */
    public record Result(int wordsA, int lcs, List<Run> runs) {
        /** LCS as a share of A's words. */
        public int percent() {
            return wordsA == 0 ? 0 : (int) Math.round(100.0 * lcs / wordsA);
        }

        /** Words of A that sit inside copied passages. */
        public int copiedWords() {
            int total = 0;
            for (Run run : runs) {
                total += run.length();
            }
            return total;
        }

        public int longestRun() {
            int longest = 0;
            for (Run run : runs) {
                longest = Math.max(longest, run.length());
            }
            return longest;
        }

        /** Another applicant: much of A in order and at least one real passage, or one long passage. */
        public boolean flagsStatement() {
            return longestRun() >= LONG_RUN || (percent() >= FLAG_PERCENT && longestRun() >= MIN_RUN);
        }

        /** The program page is long, so LCS alone would be high for any text: copied passages decide. */
        public boolean flagsPage() {
            return copiedWords() >= PAGE_COPIED_WORDS;
        }
    }

    public static List<Token> tokens(String text) {
        List<Token> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        Matcher matcher = WORD.matcher(text);
        while (matcher.find()) {
            out.add(new Token(Tokens.fold(matcher.group()).toLowerCase(Locale.ROOT), matcher.start(), matcher.end()));
        }
        return out;
    }

    public static List<String> words(List<Token> tokens) {
        List<String> out = new ArrayList<>(tokens.size());
        for (Token token : tokens) {
            out.add(token.word());
        }
        return out;
    }

    public static Result compare(List<String> a, List<String> b) {
        return new Result(a.size(), lcsLength(a, b), copiedRuns(a, b, MIN_RUN));
    }

    /** Length of the longest common subsequence of two word lists; two DP rows of |b| + 1 ints. */
    public static int lcsLength(List<String> a, List<String> b) {
        int[] previous = new int[b.size() + 1];
        int[] current = new int[b.size() + 1];
        for (int i = 1; i <= a.size(); i++) {
            String word = a.get(i - 1);
            for (int j = 1; j <= b.size(); j++) {
                current[j] = word.equals(b.get(j - 1)) ? previous[j - 1] + 1 : Math.max(previous[j], current[j - 1]);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.size()];
    }

    /**
     * Maximal common word-runs of at least {@code minRun} words (longest common substring DP with
     * two rows). A run is reported where it ends: the next words differ or a list ends. Runs that
     * overlap in A keep the longer one; the result is in A's order.
     */
    public static List<Run> copiedRuns(List<String> a, List<String> b, int minRun) {
        List<Run> found = new ArrayList<>();
        int[] previous = new int[b.size() + 1];
        int[] current = new int[b.size() + 1];
        for (int i = 1; i <= a.size(); i++) {
            String word = a.get(i - 1);
            for (int j = 1; j <= b.size(); j++) {
                current[j] = word.equals(b.get(j - 1)) ? previous[j - 1] + 1 : 0;
                int length = current[j];
                boolean ends = i == a.size() || j == b.size() || !a.get(i).equals(b.get(j));
                if (length >= minRun && ends) {
                    found.add(new Run(i - length, j - length, length));
                }
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        // Longest first (stable merge sort), keep a run only if it covers new words of A, then A's order.
        List<Run> kept = new ArrayList<>();
        for (Run run : finder.rank.MergeSort.sort(found, java.util.Comparator.comparingInt(Run::length).reversed())) {
            boolean overlaps = false;
            for (Run other : kept) {
                overlaps |= run.startA() < other.startA() + other.length() && other.startA() < run.startA() + run.length();
            }
            if (!overlaps) {
                kept.add(run);
            }
        }
        return finder.rank.MergeSort.sort(kept, java.util.Comparator.comparingInt(Run::startA));
    }

    /** Knuth–Morris–Pratt over words: every start index of {@code pattern} in {@code text}. */
    public static List<Integer> findAll(List<String> text, List<String> pattern) {
        List<Integer> out = new ArrayList<>();
        int p = pattern.size();
        if (p == 0 || p > text.size()) {
            return out;
        }
        int[] failure = new int[p];
        for (int i = 1, k = 0; i < p; i++) {
            while (k > 0 && !pattern.get(i).equals(pattern.get(k))) {
                k = failure[k - 1];
            }
            if (pattern.get(i).equals(pattern.get(k))) {
                k++;
            }
            failure[i] = k;
        }
        for (int i = 0, k = 0; i < text.size(); i++) {
            while (k > 0 && !text.get(i).equals(pattern.get(k))) {
                k = failure[k - 1];
            }
            if (text.get(i).equals(pattern.get(k))) {
                k++;
            }
            if (k == p) {
                out.add(i - p + 1);
                k = failure[k - 1];
            }
        }
        return out;
    }

    /**
     * Character ranges of A to highlight: every occurrence (found with KMP) of every copied passage,
     * merged and in order. Each range is {start, end} in the original text.
     */
    public static List<int[]> highlights(List<Token> tokensA, List<Run> runs) {
        List<String> wordsA = words(tokensA);
        boolean[] marked = new boolean[tokensA.size()];
        for (Run run : runs) {
            List<String> passage = wordsA.subList(run.startA(), run.startA() + run.length());
            for (int start : findAll(wordsA, passage)) {
                for (int i = start; i < start + passage.size(); i++) {
                    marked[i] = true;
                }
            }
        }
        List<int[]> ranges = new ArrayList<>();
        for (int i = 0; i < marked.length; i++) {
            if (!marked[i]) {
                continue;
            }
            int j = i;
            while (j + 1 < marked.length && marked[j + 1]) {
                j++;
            }
            ranges.add(new int[] {tokensA.get(i).start(), tokensA.get(j).end()});
            i = j;
        }
        return ranges;
    }
}
