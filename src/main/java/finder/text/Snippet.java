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
    // A run of one to eight words said again straight away ("Civil Engineering Civil Engineering").
    private static final Pattern REPEAT = Pattern.compile(
            "(?iu)(?<![\\p{L}])((?:[\\p{L}\\p{N}'’-]+[\\s,:]+){0,7}[\\p{L}\\p{N}'’-]+)(?:[\\s,:]+\\1(?![\\p{L}]))+");

    private Snippet() {}

    public record Part(String text, boolean hit) {}

    /** Collapses a phrase repeated back to back into one copy, so excerpts do not stutter. */
    static String withoutRepeats(String flat) {
        return REPEAT.matcher(flat).replaceAll("$1");
    }

    public static List<Part> around(String text, Set<String> terms, int width) {
        List<Part> parts = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return parts;
        }
        String whole = text.replaceAll("\\s+", " ").trim();
        int start = bestStart(whole, hits(whole, terms, null), width);
        // Only the stretch around the excerpt is de-duplicated, so the cost does not grow with the page.
        int stop = Math.min(whole.length(), start + 3 * width);
        String flat = withoutRepeats(whole.substring(start, stop));
        List<String> hitWords = new ArrayList<>();
        List<int[]> hits = hits(flat, terms, hitWords);
        int end = Math.min(flat.length(), width);
        while (end < flat.length() && end < width + 20 && flat.charAt(end) != ' ') {
            end++;
        }
        if (start > 0) {
            parts.add(new Part("…", false));
        }
        int cursor = 0;
        for (int[] hit : hits) {
            if (hit[1] > end) {
                break;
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
        if (end < flat.length() || stop < whole.length()) {
            parts.add(new Part("…", false));
        }
        return parts;
    }

    private static List<int[]> hits(String flat, Set<String> terms, List<String> words) {
        List<int[]> hits = new ArrayList<>();
        if (terms == null || terms.isEmpty()) {
            return hits;
        }
        Matcher matcher = WORD.matcher(flat);
        while (matcher.find()) {
            String folded = Tokens.fold(matcher.group());
            if (terms.contains(folded)) {
                hits.add(new int[] {matcher.start(), matcher.end()});
                if (words != null) {
                    words.add(folded);
                }
            }
        }
        return hits;
    }

    /** Start of the window holding the most distinct query words, moved back to a word boundary. */
    private static int bestStart(String flat, List<int[]> hits, int width) {
        if (hits.isEmpty()) {
            return 0;
        }
        List<String> hitWords = new ArrayList<>();
        for (int[] hit : hits) {
            hitWords.add(Tokens.fold(flat.substring(hit[0], hit[1])));
        }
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
        int start = Math.max(0, hits.get(bestIndex)[0] - width / 4);
        while (start > 0 && flat.charAt(start - 1) != ' ') {
            start--;
        }
        return start;
    }
}
