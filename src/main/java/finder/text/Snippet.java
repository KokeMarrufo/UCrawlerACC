package finder.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A short excerpt of a page around the query words, split into plain and highlighted parts so the
 * caller can escape the text and mark the hits without parsing HTML. The window is centred on the
 * stretch of text with the most distinct query words.
 */
public final class Snippet {
    private static final Pattern WORD = Pattern.compile("[\\p{L}]+");

    private Snippet() {}

    public record Part(String text, boolean hit) {}

    public static List<Part> around(String text, Set<String> terms, int width) {
        List<Part> parts = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return parts;
        }
        String flat = text.replaceAll("\\s+", " ").trim();
        List<int[]> hits = new ArrayList<>();
        List<String> hitWords = new ArrayList<>();
        if (terms != null && !terms.isEmpty()) {
            Matcher matcher = WORD.matcher(flat);
            while (matcher.find()) {
                String folded = Tokens.fold(matcher.group());
                if (terms.contains(folded)) {
                    hits.add(new int[] {matcher.start(), matcher.end()});
                    hitWords.add(folded);
                }
            }
        }
        int start = 0;
        if (!hits.isEmpty()) {
            int bestIndex = 0;
            int bestDistinct = 0;
            for (int i = 0; i < hits.size(); i++) {
                Set<String> seen = new java.util.HashSet<>();
                for (int j = i; j < hits.size() && hits.get(j)[0] < hits.get(i)[0] + width; j++) {
                    seen.add(hitWords.get(j));
                }
                if (seen.size() > bestDistinct) {
                    bestDistinct = seen.size();
                    bestIndex = i;
                }
            }
            start = Math.max(0, hits.get(bestIndex)[0] - width / 4);
            while (start > 0 && flat.charAt(start - 1) != ' ') {
                start--;
            }
        }
        int end = Math.min(flat.length(), start + width);
        while (end < flat.length() && end - start < width + 20 && flat.charAt(end) != ' ') {
            end++;
        }
        if (start > 0) {
            parts.add(new Part("…", false));
        }
        int cursor = start;
        for (int[] hit : hits) {
            if (hit[0] < start || hit[1] > end) {
                continue;
            }
            if (hit[0] > cursor) {
                parts.add(new Part(flat.substring(cursor, hit[0]), false));
            }
            parts.add(new Part(flat.substring(hit[0], hit[1]), true));
            cursor = hit[1];
        }
        if (cursor < end) {
            parts.add(new Part(flat.substring(cursor, end), false));
        }
        if (end < flat.length()) {
            parts.add(new Part("…", false));
        }
        return parts;
    }
}
