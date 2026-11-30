package finder.match;

import finder.text.Tokens;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * "You mention 2 of this program's main topics (data, statistics). Not yet: linguistics." The topics
 * are {@link SimilarPrograms#topics}: the page's own word counts weighted by how rare each word is in
 * the inverted index. Matching is by a crude shared stem, so "computing" counts for "computer" and
 * "statistical" for "statistics". Nothing here is a new algorithm: a hash set of the statement's stems
 * and one lookup per topic.
 */
public final class TopicHints {
    private TopicHints() {}

    public record Hint(List<String> mentioned, List<String> missing) {}

    private static final String[] SUFFIXES = {"ational", "ations", "ation", "ically", "ical", "ics", "ing", "ers", "er",
            "ions", "ion", "ists", "ist", "al", "es", "s", "y"};

    /** A rough stem: the word without one common English ending, keeping at least four letters. */
    static String stem(String word) {
        for (String suffix : SUFFIXES) {
            if (word.endsWith(suffix) && word.length() - suffix.length() >= 4) {
                return word.substring(0, word.length() - suffix.length());
            }
        }
        return word;
    }

    /** One topic per stem ("computer", "computing" and "computation" are one topic), first wins. */
    public static List<String> distinct(List<String> topics, int k) {
        Set<String> stems = new HashSet<>();
        List<String> out = new ArrayList<>();
        for (String topic : topics) {
            if (out.size() < k && stems.add(stem(topic))) {
                out.add(topic);
            }
        }
        return out;
    }

    public static Hint hint(List<String> topics, String statement) {
        Set<String> said = new HashSet<>();
        for (String word : Tokens.words(statement == null ? "" : statement)) {
            said.add(word);
            said.add(stem(word));
        }
        List<String> mentioned = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String topic : topics) {
            (said.contains(topic) || said.contains(stem(topic)) ? mentioned : missing).add(topic);
        }
        return new Hint(mentioned, missing);
    }
}
