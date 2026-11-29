package finder.text;

import finder.rank.MergeSort;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Spelling suggestions from the corpus vocabulary, by edit distance (with adjacent swaps).
 *
 * <ul>
 *   <li><b>Is the word known?</b> One O(log V) lookup in the AVL tree ({@link Vocabulary#contains}).</li>
 *   <li><b>Which words are close?</b> {@link Trie#withinDistance}: a depth-first walk of the trie that
 *       carries one edit-distance row per node and abandons a branch once every cell of its row is
 *       over the limit. Candidates are within distance 2, or 1 for words of four letters or fewer,
 *       where two edits change the word completely.</li>
 *   <li><b>Order.</b> Closer words first; among equally close words the more frequent one, so
 *       "scince" suggests "science" before "since".</li>
 *   <li><b>Typos inside the corpus.</b> The vocabulary is built from real pages, so their typos are
 *       "known" words too ("busiess" occurs once). A word seen at most {@value #SUSPECT_MAX_COUNT}
 *       times is suspect when a non-stopword within the same distance is at least
 *       {@value #SUSPECT_RATIO}× more frequent; that word is offered as the fix.</li>
 * </ul>
 */
public final class SpellChecker {
    public static final int MAX_DISTANCE = 2;
    public static final int SUSPECT_MAX_COUNT = 2;
    public static final int SUSPECT_RATIO = 20;
    private static final Comparator<Suggestion> ORDER = Comparator.comparingInt(Suggestion::distance)
            .thenComparing(Comparator.comparingInt(Suggestion::frequency).reversed())
            .thenComparing(Suggestion::word);

    /** A suggestion for free text two edits away must occur at least this often in the pages. */
    public static final int MIN_TEXT_SUGGESTION_COUNT = 5;
    /** A suggestion one edit away needs less evidence: "pasionate" → "passionate" (seen twice). */
    public static final int MIN_TEXT_SUGGESTION_COUNT_ONE_EDIT = 2;
    /** Short words have many real neighbours ("love"/"live"), so the lower bar is for 6+ letters only. */
    public static final int MIN_ONE_EDIT_WORD_LENGTH = 6;
    private static final java.util.regex.Pattern SENTENCE_BREAK = java.util.regex.Pattern.compile("[.!?:\\n]");
    private static final java.util.regex.Pattern TEXT_WORD = java.util.regex.Pattern.compile("[A-Za-z][A-Za-z']*");

    private static final String[][] INFLECTIONS = {
            {"ies", "y"}, {"ied", "y"}, {"ing", ""}, {"ing", "e"}, {"ed", ""}, {"ed", "e"}, {"es", ""}, {"s", ""},
            {"ers", ""}, {"er", ""}, {"er", "e"}, {"ly", ""}, {"ment", ""}, {"ments", ""}};

    private final Vocabulary vocabulary;

    public SpellChecker(Vocabulary vocabulary) {
        this.vocabulary = vocabulary;
    }

    public List<Suggestion> suggest(String word) {
        return suggest(word, MAX_DISTANCE, 8);
    }

    public List<Suggestion> suggest(String word, int maxDistance, int limit) {
        List<Suggestion> found = new ArrayList<>();
        String needle = normalize(word);
        if (needle == null || vocabulary == null || limit <= 0) {
            return found;
        }
        for (Trie.Match match : vocabulary.trie().withinDistance(needle, allowedDistance(needle, maxDistance))) {
            if (!match.word().equals(needle)) {
                found.add(new Suggestion(match.word(), match.distance(), match.count()));
            }
        }
        return first(MergeSort.sort(found, ORDER), limit);
    }

    /**
     * The same answer as {@link #suggest(String, int, int)} by brute force: every vocabulary word, in
     * AVL order, against the banded distance. O(V·m·k) for V words; kept to check the trie walk.
     */
    public List<Suggestion> suggestByScanning(String word, int maxDistance, int limit) {
        List<Suggestion> found = new ArrayList<>();
        String needle = normalize(word);
        if (needle == null || vocabulary == null || limit <= 0) {
            return found;
        }
        int allowed = allowedDistance(needle, maxDistance);
        vocabulary.tree().forEachInOrder(candidate -> {
            if (!candidate.equals(needle)) {
                int distance = EditDistance.distance(needle, candidate, allowed);
                if (distance <= allowed) {
                    found.add(new Suggestion(candidate, distance, vocabulary.count(candidate)));
                }
            }
        });
        return first(MergeSort.sort(found, ORDER), limit);
    }

    /** True when the word is in the dictionary (AVL lookup). */
    public boolean known(String word) {
        return vocabulary != null && word != null && vocabulary.contains(word.toLowerCase(Locale.ROOT));
    }

    /**
     * For a rare corpus word, the much more frequent word it is probably a typo of ("busiess" →
     * "business"); null when the word is unknown, common, or has no such neighbour.
     */
    public Suggestion likelyIntended(String word) {
        String needle = normalize(word);
        if (needle == null || vocabulary == null || Tokens.isStopword(needle)) {
            return null;
        }
        int count = vocabulary.count(needle);
        if (count == 0 || count > SUSPECT_MAX_COUNT || isInflectionOfKnownWord(needle)) {
            return null;
        }
        for (Suggestion option : suggest(needle, MAX_DISTANCE, 20)) {
            if (!Tokens.isStopword(option.word()) && option.frequency() >= SUSPECT_RATIO * count) {
                return option;
            }
        }
        return null;
    }

    /** The best replacement for one word, or null when it looks right. */
    public Suggestion fix(String word) {
        if (word == null || Tokens.isStopword(word)) {
            return null;
        }
        if (known(word)) {
            return likelyIntended(word);
        }
        List<Suggestion> options = suggest(word, MAX_DISTANCE, 1);
        return options.isEmpty() ? null : options.get(0);
    }

    /**
     * "Did you mean": replaces each unknown or suspect query word with its best suggestion. Returns
     * null when every word looks right or no doubtful word has a suggestion.
     */
    public Correction correct(List<String> queryWords) {
        return correct(queryWords, java.util.Set.of());
    }

    /** As {@link #correct(List)}, but the words in {@code keep} (from markup or code) are never changed. */
    public Correction correct(List<String> queryWords, java.util.Set<String> keep) {
        if (queryWords == null || queryWords.isEmpty()) {
            return null;
        }
        List<String> corrected = new ArrayList<>();
        List<String> changed = new ArrayList<>();
        for (String word : queryWords) {
            Suggestion fix = keep.contains(word) ? null : fix(word);
            if (fix == null) {
                corrected.add(word);
            } else {
                corrected.add(fix.word());
                changed.add(word);
            }
        }
        return changed.isEmpty() ? null : new Correction(String.join(" ", corrected), changed);
    }

    /**
     * Checks free text as the user types it (the "Why this program?" statement). Each word of three
     * or more letters is looked up in the AVL tree; an unknown word is reported only when the trie
     * walk finds a close, common word, so names and rare terms the corpus never uses are left
     * alone. A rare corpus word that is probably a typo of a much more frequent one is reported too.
     * Capitalised words after the first word of a sentence and words with inner capitals (names,
     * acronyms) are skipped. Cost: O(W log V) lookups plus one bounded trie walk per unknown word.
     */
    public List<Issue> checkText(String text, int maxIssues) {
        List<Issue> issues = new ArrayList<>();
        if (text == null || vocabulary == null || maxIssues <= 0) {
            return issues;
        }
        java.util.regex.Matcher matcher = TEXT_WORD.matcher(text);
        int previousEnd = -1;
        while (matcher.find() && issues.size() < maxIssues) {
            String raw = matcher.group();
            // Only the gap since the previous word is looked at, so the whole text is read once: O(n).
            boolean startsSentence = previousEnd < 0 || SENTENCE_BREAK.matcher(text.substring(previousEnd, matcher.start())).find();
            previousEnd = matcher.end();
            if (raw.length() < 3 || raw.contains("'") || hasInnerCapital(raw)
                    || (!startsSentence && Character.isUpperCase(raw.charAt(0)))) {
                continue;
            }
            String word = raw.toLowerCase(Locale.ROOT);
            if (Tokens.isStopword(word)) {
                continue;
            }
            List<Suggestion> options;
            if (isInflectionOfKnownWord(word) || isBaseOfKnownWord(word)) {
                continue;
            }
            if (known(word)) {
                Suggestion intended = likelyIntended(word);
                options = intended == null ? List.of() : List.of(intended);
            } else {
                options = new ArrayList<>();
                int allowed = word.length() >= 8 ? MAX_DISTANCE : 1;
                for (Suggestion option : suggest(word, allowed, 3)) {
                    int needed = option.distance() <= 1 && word.length() >= MIN_ONE_EDIT_WORD_LENGTH
                            ? MIN_TEXT_SUGGESTION_COUNT_ONE_EDIT : MIN_TEXT_SUGGESTION_COUNT;
                    if (option.frequency() >= needed && !Tokens.isStopword(option.word())
                            && option.word().charAt(0) == word.charAt(0)) {
                        options.add(option);
                    }
                }
            }
            if (!options.isEmpty()) {
                issues.add(new Issue(raw, matcher.start(), matcher.end(), matchCase(raw, options)));
            }
        }
        return issues;
    }

    /**
     * True for "worked", "volunteered", "studies" when "work", "volunteer", "study" are known: the
     * pages are a small dictionary, so a regular ending on a known stem is accepted, not flagged.
     */
    private boolean isInflectionOfKnownWord(String word) {
        for (String[] rule : INFLECTIONS) {
            if (word.length() > rule[0].length() + 2 && word.endsWith(rule[0])) {
                String stem = word.substring(0, word.length() - rule[0].length()) + rule[1];
                if (known(stem) || (stem.length() > 3 && stem.charAt(stem.length() - 1) == stem.charAt(stem.length() - 2)
                        && known(stem.substring(0, stem.length() - 1)))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** "thank" is fine when the pages only say "thanks": a known word is this word plus an ending. */
    private boolean isBaseOfKnownWord(String word) {
        for (String ending : BASE_ENDINGS) {
            if (known(word + ending)) {
                return true;
            }
        }
        return false;
    }

    private static final String[] BASE_ENDINGS = {"s", "es", "ed", "ing", "d"};

    private static boolean hasInnerCapital(String word) {
        for (int i = 1; i < word.length(); i++) {
            if (Character.isUpperCase(word.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static List<String> matchCase(String raw, List<Suggestion> options) {
        List<String> out = new ArrayList<>();
        for (Suggestion option : options) {
            String word = option.word();
            out.add(Character.isUpperCase(raw.charAt(0)) ? Character.toUpperCase(word.charAt(0)) + word.substring(1) : word);
        }
        return out;
    }

    /** A doubtful word in free text: where it is and what to replace it with, best first. */
    public record Issue(String word, int start, int end, List<String> suggestions) {}

    private static int allowedDistance(String needle, int maxDistance) {
        return needle.length() <= 4 ? Math.min(1, maxDistance) : maxDistance;
    }

    private static String normalize(String word) {
        if (word == null || word.isBlank()) {
            return null;
        }
        String needle = Tokens.fold(word.trim()).replaceAll("[^a-z]", "");
        return needle.length() < 2 ? null : needle;
    }

    private static <T> List<T> first(List<T> items, int limit) {
        return items.size() > limit ? new ArrayList<>(items.subList(0, limit)) : items;
    }

    public record Suggestion(String word, int distance, int frequency) {}

    /** A corrected query and the original words that were replaced. */
    public record Correction(String query, List<String> replaced) {}
}
