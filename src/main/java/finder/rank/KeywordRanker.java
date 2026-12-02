package finder.rank;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Page ranking by keyword occurrence.
 *
 * <p>The occurrence signals (how often each word occurs, how many distinct words occur, how often
 * the query occurs as a phrase) are counted with Knuth–Morris–Pratt over each candidate page's text,
 * see {@code FrequencyCount.match} and {@code finder.text.Kmp}.
 *
 * <p>A page ranks higher when it contains more of the distinct query words; then when it uses the
 * query as an exact phrase at all; then when more query words are in the program's name (generic
 * degree words such as "master" are not counted, nor "science" right after "Master of", see
 * {@code Tokens.meaningfulNameWords});
 * then when the phrase occurs more often; then when the words occur more often in total. Counting
 * distinct words first stops a page that repeats one word ("science" ×60) from beating a page that
 * mentions every word the user typed, and putting the phrase before name words keeps "MSc Computing
 * Science" below a page that says "data science" when the user searched "data science".
 *
 * <p>The ordering structure is the self-implemented {@link BinaryHeap}, not a library sort: the
 * heap is built bottom-up over every matching page in O(n) and only the k results shown are popped,
 * O(k log n). Remaining ties fall back to the program name, so the order is deterministic.
 */
public final class KeywordRanker {
    public static final Comparator<Hit> ORDER = Comparator.comparingInt(Hit::matchedTerms)
            .thenComparingInt((Hit hit) -> hit.phraseHits() > 0 ? 1 : 0)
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
        return topBy(signals, idToName, k, ORDER);
    }

    /**
     * The k best hits under any order (a positive compare means "ranks higher"): the heap is built
     * over all n hits in O(n) and only k are popped, O(n + k log n).
     */
    public List<Hit> topBy(Map<String, Signals> signals, Map<String, String> idToName, int k, Comparator<Hit> order) {
        return BinaryHeap.of(hits(signals, idToName), order).popTop(k);
    }

    /** One unranked hit per page with at least one occurrence. */
    public List<Hit> hits(Map<String, Signals> signals, Map<String, String> idToName) {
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
        return hits;
    }

    public record Hit(String docId, String name, int score, int matchedTerms, int nameTerms, int phraseHits) {}
}
