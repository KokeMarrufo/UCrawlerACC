package finder.text;

import java.util.ArrayList;
import java.util.List;

/**
 * Knuth–Morris–Pratt string matching, used to count how often a searched word or phrase occurs on
 * a program page.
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

    /** The KMP prefix (failure) table of {@code pattern}. */
    public static int[] prefixTable(String pattern) {
        int m = pattern.length();
        int[] lps = new int[m];
        for (int i = 1, k = 0; i < m; i++) {
            while (k > 0 && pattern.charAt(i) != pattern.charAt(k)) {
                k = lps[k - 1];
            }
            if (pattern.charAt(i) == pattern.charAt(k)) {
                k++;
            }
            lps[i] = k;
        }
        return lps;
    }

    /** Start index of every occurrence of {@code pattern} in {@code text}, overlapping ones included. */
    public static List<Integer> findAll(String text, String pattern) {
        List<Integer> out = new ArrayList<>();
        if (text == null || pattern == null || pattern.isEmpty() || pattern.length() > text.length()) {
            return out;
        }
        int[] lps = prefixTable(pattern);
        int m = pattern.length();
        for (int i = 0, k = 0; i < text.length(); i++) {
            while (k > 0 && text.charAt(i) != pattern.charAt(k)) {
                k = lps[k - 1];
            }
            if (text.charAt(i) == pattern.charAt(k)) {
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
