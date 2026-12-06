package finder.index;

import finder.text.Tokens;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Inverted index: a hash map from each token to its posting list, and each posting list a map
 * from document id to the positions where the token occurs in that document.
 *
 * <pre>
 *   "machine" → { UBxxxx: [12, 87], UT70F8: [4] }
 *   "learning" → { UBxxxx: [13, 88, 140] }
 * </pre>
 *
 * A query reads only the posting lists of its own words, so its cost follows the number of hits,
 * not the size of the corpus. The occurrence count of a word in one document is the length of one
 * position list, O(1) after the hash lookups. The index is built once when the corpus loads and is
 * read-only afterwards, so concurrent portal requests can share it without locking.
 */
public final class InvertedIndex {
    private final Map<String, Map<String, Posting>> postings = new HashMap<>();
    private final Map<String, Integer> documentLengths = new LinkedHashMap<>();

    private final Map<String, String> normalizedPages = new HashMap<>();

    String normalizedPage(String docId) {
        return normalizedPages.get(docId);
    }

    /** Indexes one document. Re-adding the same id is rejected so counts are never doubled. */
    public void addDocument(String docId, String text) {
        if (docId == null || docId.isBlank()) {
            return;
        }
        if (documentLengths.containsKey(docId)) {
            throw new IllegalArgumentException("Document " + docId + " is already indexed");
        }
        List<String> tokens = Tokens.words(text);
        documentLengths.put(docId, tokens.size());
        normalizedPages.put(docId, " " + String.join(" ", tokens) + " ");
        for (int position = 0; position < tokens.size(); position++) {
            postings.computeIfAbsent(tokens.get(position), key -> new LinkedHashMap<>())
                    .computeIfAbsent(docId, Posting::new)
                    .add(position);
        }
    }

    public boolean knows(String docId) {
        return docId != null && documentLengths.containsKey(docId);
    }

    public Set<String> documents() {
        return Collections.unmodifiableSet(documentLengths.keySet());
    }

    public int documentCount() {
        return documentLengths.size();
    }

    public int termCount() {
        return postings.size();
    }

    /** Number of tokens in a document, 0 when unknown. */
    public int length(String docId) {
        return documentLengths.getOrDefault(docId, 0);
    }

    /** Posting list of one word, in indexing order. Empty when the word never occurs. */
    public List<Posting> postings(String word) {
        Map<String, Posting> found = postings.get(normalize(word));
        return found == null ? List.of() : List.copyOf(found.values());
    }

    /** Occurrences of {@code word} in document {@code docId}. */
    public int frequency(String word, String docId) {
        if (word == null || docId == null) {
            return 0;
        }
        Map<String, Posting> found = postings.get(normalize(word));
        if (found == null) {
            return 0;
        }
        Posting posting = found.get(docId);
        return posting == null ? 0 : posting.count();
    }

    /** Number of documents that contain the word. */
    public int documentFrequency(String word) {
        Map<String, Posting> found = postings.get(normalize(word));
        return found == null ? 0 : found.size();
    }

    /** Total occurrences of one word across every document. */
    public int totalFrequency(String word) {
        Map<String, Posting> found = postings.get(normalize(word));
        if (found == null) {
            return 0;
        }
        int total = 0;
        for (Posting posting : found.values()) {
            total += posting.count();
        }
        return total;
    }

    /**
     * Sum of occurrences of the query words in each document; documents containing none of the
     * words are absent. This is the "page ranking by occurrences" score the heap orders.
     */
    public Map<String, Integer> keywordScores(List<String> queryTokens) {
        Map<String, Integer> scores = new HashMap<>();
        if (queryTokens == null) {
            return scores;
        }
        for (String token : queryTokens) {
            Map<String, Posting> found = postings.get(normalize(token));
            if (found == null) {
                continue;
            }
            for (Posting posting : found.values()) {
                scores.merge(posting.docId(), posting.count(), Integer::sum);
            }
        }
        return scores;
    }

    /**
     * How many times the words occur next to each other, in order, in one document ("data science"
     * as a phrase). Uses the stored positions: for every position p of the first word, the i-th
     * word must be at p + i, checked by binary search in its position array.
     */
    public int phraseCount(List<String> words, String docId) {
        if (words == null || words.size() < 2 || docId == null) {
            return 0;
        }
        Posting[] lists = new Posting[words.size()];
        for (int i = 0; i < words.size(); i++) {
            Map<String, Posting> found = postings.get(normalize(words.get(i)));
            lists[i] = found == null ? null : found.get(docId);
            if (lists[i] == null) {
                return 0;
            }
        }
        int count = 0;
        for (int start : lists[0].positions()) {
            boolean all = true;
            for (int i = 1; i < lists.length && all; i++) {
                all = lists[i].contains(start + i);
            }
            if (all) {
                count++;
            }
        }
        return count;
    }

    /** {@link #phraseCount} summed over every document that contains the first word. */
    public int phraseTotal(List<String> words) {
        if (words == null || words.size() < 2) {
            return 0;
        }
        Map<String, Posting> first = postings.get(normalize(words.get(0)));
        if (first == null) {
            return 0;
        }
        int total = 0;
        for (String docId : first.keySet()) {
            total += phraseCount(words, docId);
        }
        return total;
    }

    /** Words of the query that occur nowhere in the index. */
    public List<String> missing(List<String> queryTokens) {
        List<String> out = new ArrayList<>();
        if (queryTokens != null) {
            for (String token : queryTokens) {
                if (!postings.containsKey(normalize(token))) {
                    out.add(token);
                }
            }
        }
        return out;
    }

    private static String normalize(String word) {
        return word == null ? "" : Tokens.fold(word.trim());
    }
}
