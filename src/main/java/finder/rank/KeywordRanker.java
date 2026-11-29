package finder.rank;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Page ranking by keyword occurrence.
 *
 * <p>A page ranks higher when it contains more of the distinct query words, then when more of them
 * are in the program's name, then when the words appear together as a phrase more often, then when
 * the words occur more often in total. Counting
 * distinct words first stops a page that repeats one word ("science" ×60) from beating a page that
 * mentions every word the user typed.
 *
 * <p>The ordering structure is the self-implemented {@link BinaryHeap}, not a library sort: the
 * heap is built bottom-up over every matching page in O(n) and only the k results shown are popped,
 * O(k log n). Remaining ties fall back to the program name, so the order is deterministic.
 */
public final class KeywordRanker {
    static final Comparator<Hit> ORDER = Comparator.comparingInt(Hit::matchedTerms)
            .thenComparingInt(Hit::nameTerms)
            .thenComparingInt(Hit::phraseHits)
            .thenComparingInt(Hit::score)
            .thenComparing(Comparator.comparing(Hit::name).reversed())
            .thenComparing(Comparator.comparing(Hit::docId).reversed());

    /** Ranking signals of one page. */
    public record Signals(int occurrences, int matchedTerms, int nameTerms, int phraseHits) {}

    /** Every hit, best first, ranked by occurrences only. */
    public List<Hit> rank(Map<String, Integer> scores, Map<String, String> idToName) {
        return top(scores, idToName, Integer.MAX_VALUE);
    }

    /** The k best hits by occurrences only. */
    public List<Hit> top(Map<String, Integer> scores, Map<String, String> idToName, int k) {
        Map<String, Signals> signals = new HashMap<>();
        if (scores != null) {
            scores.forEach((id, score) -> signals.put(id, new Signals(score == null ? 0 : score, 1, 0, 0)));
        }
        return topBySignals(signals, idToName, k);
    }

    /** The k best hits using all signals, best first. */
    public List<Hit> topBySignals(Map<String, Signals> signals, Map<String, String> idToName, int k) {
        List<Hit> hits = new ArrayList<>();
        if (signals != null) {
            for (Map.Entry<String, Signals> entry : signals.entrySet()) {
                Signals s = entry.getValue();
                if (entry.getKey() == null || s == null || s.occurrences() <= 0) {
                    continue;
                }
                String name = idToName == null ? entry.getKey() : idToName.getOrDefault(entry.getKey(), entry.getKey());
                hits.add(new Hit(entry.getKey(), name, s.occurrences(), s.matchedTerms(), s.nameTerms(), s.phraseHits()));
            }
        }
        return BinaryHeap.of(hits, ORDER).popTop(k);
    }

    public record Hit(String docId, String name, int score, int matchedTerms, int nameTerms, int phraseHits) {}
}
