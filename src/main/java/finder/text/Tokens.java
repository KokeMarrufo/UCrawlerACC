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

    /**
     * Words in nearly every program name ("Master of Science in …"). A query word that is one of
     * these says nothing about which program the user wants, so it does not count as a name match.
     */
    public static final Set<String> GENERIC_NAME_WORDS = Set.of(
            "master", "masters", "doctor", "doctoral", "doctorate", "philosophy", "phd",
            "arts", "art", "msc", "ma", "mba", "meng", "masc", "med", "mfa", "llm", "degree", "program",
            "programs", "graduate", "certificate", "diploma", "applied", "studies", "specialization",
            "thesis", "course", "based", "option", "professional", "advanced");

    /**
     * The distinct words of a query that carry meaning: stopwords removed. A query of only stopwords
     * ("the of and") gives an empty list, which the search reports instead of matching every page.
     * Phrase matching uses {@link #words} on the original text, so "master of education" still
     * needs "of" in the middle.
     */
    public static List<String> queryTerms(String query) {
        List<String> kept = new ArrayList<>();
        for (String word : words(query)) {
            if (!STOPWORDS.contains(word) && !kept.contains(word)) {
                kept.add(word);
            }
        }
        return kept;
    }

    public static boolean isStopword(String word) {
        return word != null && STOPWORDS.contains(word);
    }

    public static boolean isGenericNameWord(String word) {
        return word != null && GENERIC_NAME_WORDS.contains(word);
    }

    /** Characters of markup and code: a word touching one is not a misspelled English word. */
    private static final String MARKUP_SYMBOLS = "<>(){}[]=;`$|\\";

    /**
     * The words of a text that touch a markup or code symbol: "script" and "alert" in
     * {@code <script>alert(1)</script>}. Search never "corrects" these into dictionary words.
     */
    public static Set<String> wordsNextToMarkup(String text) {
        Set<String> out = new java.util.HashSet<>();
        if (text == null) {
            return out;
        }
        int i = 0;
        while (i < text.length()) {
            if (!Character.isLetter(text.charAt(i))) {
                i++;
                continue;
            }
            int start = i;
            while (i < text.length() && (Character.isLetterOrDigit(text.charAt(i)))) {
                i++;
            }
            boolean before = start > 0 && MARKUP_SYMBOLS.indexOf(text.charAt(start - 1)) >= 0;
            boolean after = i < text.length() && MARKUP_SYMBOLS.indexOf(text.charAt(i)) >= 0;
            if (before || after) {
                out.addAll(words(text.substring(start, i)));
            }
        }
        return out;
    }

    /** True when the text contains a markup or code symbol. */
    public static boolean hasMarkup(String text) {
        if (text != null) {
            for (int i = 0; i < text.length(); i++) {
                if (MARKUP_SYMBOLS.indexOf(text.charAt(i)) >= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static final Set<String> DEGREE_HEADS = Set.of("master", "masters", "doctor", "doctorate");

    /**
     * The words of a program name that say what it is about: generic degree words dropped, and
     * "science"/"arts" dropped only as the degree itself, right after "Master of" / "Doctor of"
     * ("Master of Science in Computer Science" keeps the second "science"; "Data Science" keeps it).
     */
    public static List<String> meaningfulNameWords(String name) {
        List<String> words = words(name);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < words.size(); i++) {
            String word = words.get(i);
            if (isGenericNameWord(word)) {
                continue;
            }
            boolean degree = (word.equals("science") || word.equals("sciences") || word.equals("arts"))
                    && i >= 2 && words.get(i - 1).equals("of") && DEGREE_HEADS.contains(words.get(i - 2));
            if (!degree && !STOPWORDS.contains(word)) {
                out.add(word);
            }
        }
        return out;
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
