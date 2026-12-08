package finder.rank;

import finder.text.Tokens;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Boyer-Moore pattern matching using the bad-character rule.
 * Supports overlapping matches and normalized whole-word
 * phrase frequency counting.
 */
public final class BoyerMoore {

    private final String needle;
    private final Map<Character, Integer> rightmostIndexByChar;

    public BoyerMoore(String pattern) {
        this.needle = (pattern != null) ? pattern : "";
        this.rightmostIndexByChar = buildBadCharTable(this.needle);
    }

    /**
     * Builds the bad-character table by recording the
     * rightmost position of each character in the pattern.
     */
    private static Map<Character, Integer> buildBadCharTable(String target) {
        Map<Character, Integer> table = new HashMap<>();

        for (int pos = 0; pos < target.length(); pos++) {
            table.put(target.charAt(pos), pos);
        }

        return table;
    }

    /**
     * Counts all occurrences of the pattern in the target text,
     * including overlapping matches.
     */
    public int evaluateFrequency(String text) {

        if (text == null || needle.isEmpty()
                || text.length() < needle.length()) {
            return 0;
        }

        int hayLen = text.length();
        int patLen = needle.length();
        int occurrences = 0;
        int offset = 0;

        while (offset <= hayLen - patLen) {

            int scanIdx = patLen - 1;

            // Compare characters from right to left.
            while (scanIdx >= 0
                    && needle.charAt(scanIdx)
                    == text.charAt(offset + scanIdx)) {
                scanIdx--;
            }

            if (scanIdx < 0) {

                occurrences++;

                // Shift by one to preserve overlapping matches.
                offset += 1;

            } else {

                // Calculate the shift using the bad-character rule.
                char badChar = text.charAt(offset + scanIdx);

                int prevPos = rightmostIndexByChar.getOrDefault(
                        badChar, -1);

                int jumpDistance = scanIdx - prevPos;

                offset += (jumpDistance > 1) ? jumpDistance : 1;
            }
        }

        return occurrences;
    }

    /**
     * Counts complete words or phrases using the same
     * tokenization rules as the inverted index.
     */
    public static int countPhrase(String text, String query) {

        if (text == null || query == null) {
            return 0;
        }

        List<String> docTokens = Tokens.words(text);
        List<String> queryTokens = Tokens.words(query);

        if (docTokens.isEmpty() || queryTokens.isEmpty()) {
            return 0;
        }

        String paddedDoc = wrapWithSpaces(docTokens);
        String paddedQuery = wrapWithSpaces(queryTokens);

        BoyerMoore phraseMatcher = new BoyerMoore(paddedQuery);

        return phraseMatcher.evaluateFrequency(paddedDoc);
    }

    /**
     * Adds spaces around normalized tokens to ensure
     * complete word and phrase matching.
     */
    private static String wrapWithSpaces(List<String> tokens) {
        return " " + String.join(" ", tokens) + " ";
    }
}