package finder.text;

import java.util.ArrayList;
import java.util.List;

/**
 * Knuth–Morris–Pratt matching, the one implementation in the project: it counts how often a
 * searched word or phrase occurs on a program page (over characters), and {@link StatementOverlap}
 * uses the same code over word tokens to highlight copied passages.
 *
 * <p>The prefix table ({@code lps[i]} = length of the longest proper prefix of
 * {@code pattern[0..i]} that is also a suffix of it) is built in O(m). The scan then walks the
 * text once and never moves backwards: on a mismatch it falls back to {@code lps[k - 1]} instead of
 * restarting, so finding every occurrence costs O(n + m) for a text of length n.
 *
 * <p>{@link #countWords} counts whole words only, the same way {@link Tokens#words} splits a page:
 * text is folded (lower case, accents removed), every character other than a–z is a separator,
 * and pieces shorter than two letters are dropped. So the KMP count of "data" never counts the
 * "data" inside "database", and it agrees with the inverted index for single words.
 */
public final class Kmp {
    private Kmp() {}

    /**
     * Equality of two positions, so one implementation serves characters of a string and items of a
     * list (the word tokens {@link StatementOverlap} matches) without boxing every character.
     */
    @FunctionalInterface
    private interface Same {
        boolean at(int a, int b);
    }

    /** The KMP prefix (failure) table of {@code pattern}. */
    public static int[] prefixTable(String pattern) {
        return prefixTable(pattern.length(), (i, k) -> pattern.charAt(i) == pattern.charAt(k));
    }

    /** The KMP prefix (failure) table of a sequence of items, compared with {@code equals}. */
    public static <T> int[] prefixTable(List<T> pattern) {
        return prefixTable(pattern.size(), (i, k) -> pattern.get(i).equals(pattern.get(k)));
    }

    /** Start index of every occurrence of {@code pattern} in {@code text}, overlapping ones included. */
    public static List<Integer> findAll(String text, String pattern) {
        if (text == null || pattern == null) {
            return new ArrayList<>();
        }
        return findAll(text.length(), pattern.length(), (i, k) -> pattern.charAt(i) == pattern.charAt(k),
                (i, k) -> text.charAt(i) == pattern.charAt(k));
    }

    /**
     * Start index of every occurrence of {@code pattern} in {@code text}, for any item type (words,
     * tokens…) compared with {@code equals}; overlapping occurrences included.
     */
    public static <T> List<Integer> findAll(List<T> text, List<T> pattern) {
        if (text == null || pattern == null) {
            return new ArrayList<>();
        }
        return findAll(text.size(), pattern.size(), (i, k) -> pattern.get(i).equals(pattern.get(k)),
                (i, k) -> text.get(i).equals(pattern.get(k)));
    }

    /** {@code lps[i]}: length of the longest proper prefix of {@code pattern[0..i]} that is also its suffix. */
    private static int[] prefixTable(int m, Same pattern) {
        int[] lps = new int[m];
        for (int i = 1, k = 0; i < m; i++) {
            while (k > 0 && !pattern.at(i, k)) {
                k = lps[k - 1];
            }
            if (pattern.at(i, k)) {
                k++;
            }
            lps[i] = k;
        }
        return lps;
    }

    /** The scan: {@code textVsPattern.at(i, k)} says whether text[i] equals pattern[k]. */
    private static List<Integer> findAll(int n, int m, Same pattern, Same textVsPattern) {
        List<Integer> out = new ArrayList<>();
        if (m == 0 || m > n) {
            return out;
        }
        int[] lps = prefixTable(m, pattern);
        for (int i = 0, k = 0; i < n; i++) {
            while (k > 0 && !textVsPattern.at(i, k)) {
                k = lps[k - 1];
            }
            if (textVsPattern.at(i, k)) {
                k++;
            }
            if (k == m) {
                out.add(i - m + 1);
                k = lps[k - 1];
            }
        }
        return out;
    }

    /** Number of occurrences of {@code pattern} in {@code text}, overlapping ones included. */
    public static int count(String text, String pattern) {
        return findAll(text, pattern).size();
    }

    /**
     * How many times a word or phrase ("machine learning") occurs as whole words in {@code text},
     * ignoring case, accents, punctuation and line breaks between the words.
     */
    public static int countWords(String text, String wordOrPhrase) {
        return countInNormalized(normalize(text), normalize(wordOrPhrase));
    }

    /**
     * {@link #countWords} on text already passed through {@link #normalize}, so a page normalized
     * once can be searched for several words.
     */
    public static int countInNormalized(String normalizedText, String normalizedPattern) {
        if (normalizedText == null || normalizedPattern == null || normalizedPattern.isBlank()) {
            return 0;
        }
        // Both are " w1 w2 … wn ", so a match always starts and ends on a word boundary. Matches
        // next to each other share the space between them, which KMP's fallback allows.
        return count(normalizedText, normalizedPattern);
    }

    /**
     * The words of {@code text} as {@link Tokens#words} reads them, joined by single spaces with a
     * space at each end: {@code "Data-Science, MSc!"} becomes {@code " data science msc "}.
     */
    public static String normalize(String text) {
        List<String> words = Tokens.words(text);
        if (words.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder(" ");
        for (String word : words) {
            out.append(word).append(' ');
        }
        return out.toString();
    }
}
