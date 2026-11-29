package finder.text;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Letters-only tokens, lowercased, length at least 2. Shared by the index, the vocabulary and
 * the query parser so a word is spelled the same way everywhere. Accents are folded first, so
 * "Montréal" and "Montreal" are the same token.
 */
public final class Tokens {
    /**
     * Function words left out of ranking, recommendations and "top words". They stay in the index,
     * so a frequency count for "the" is still exact.
     */
    public static final Set<String> STOPWORDS = Set.of(
            "an", "and", "are", "as", "at", "be", "by", "can", "for", "from", "has", "have", "in", "into",
            "is", "it", "its", "of", "on", "or", "our", "such", "that", "the", "their", "this", "to",
            "was", "we", "were", "which", "will", "with", "you", "your", "all", "also", "may", "more",
            "other", "these", "those", "who", "within", "not", "but", "if", "than", "they", "them",
            "there", "been", "do", "does", "any", "each", "both", "how", "what", "when", "where");

    private Tokens() {}

    public static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        String lower = fold(text);
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (c >= 'a' && c <= 'z') {
                current.append(c);
            } else {
                keep(out, current);
            }
        }
        keep(out, current);
        return out;
    }

    /** Query words minus stopwords; falls back to every word when the query is only stopwords. */
    public static List<String> queryTerms(String query) {
        List<String> all = words(query);
        List<String> kept = new ArrayList<>();
        for (String word : all) {
            if (!STOPWORDS.contains(word) && !kept.contains(word)) {
                kept.add(word);
            }
        }
        return kept.isEmpty() ? all.stream().distinct().toList() : kept;
    }

    public static boolean isStopword(String word) {
        return word != null && STOPWORDS.contains(word);
    }

    /** Lowercase with accents removed: "Montréal" → "montreal". */
    public static String fold(String text) {
        String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD);
        StringBuilder out = new StringBuilder(decomposed.length());
        for (int i = 0; i < decomposed.length(); i++) {
            char c = decomposed.charAt(i);
            if (Character.getType(c) != Character.NON_SPACING_MARK) {
                out.append(c);
            }
        }
        return out.toString().toLowerCase(Locale.ROOT);
    }

    private static void keep(List<String> out, StringBuilder current) {
        if (current.length() >= 2) {
            out.add(current.toString());
        }
        current.setLength(0);
    }
}
