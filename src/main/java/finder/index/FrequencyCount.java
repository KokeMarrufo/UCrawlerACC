package finder.index;

import finder.rank.BinaryHeap;
import finder.rank.BoyerMoore;
import finder.text.Kmp;
import finder.text.Tokens;
import finder.universities.Corpus;
import finder.universities.SearchDocument;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Frequency count: how many times a word occurs on one program page (one URL), plus the most
 * frequent content words of a page for the "page insights" panel. An unknown page is an error, not
 * a count of zero.
 *
 * <p>Two string searches share the work:
 * <ul>
 *   <li>{@link #count} (the program page's word counter) uses {@link BoyerMoore} (Peng) over the
 *       page's normalized words;</li>
 *   <li>{@link #counts}, {@link #phraseCount} and {@link #match} (the per-word counts shown on the
 *       displayed result cards) use {@link Kmp} (Knuth–Morris–Pratt, Simran), matching whole words
 *       in O(n + m) over a page normalized once, when it is first displayed, and then cached.</li>
 * </ul>
 * Page ranking does not scan pages: it reads its counts from the inverted index, which gives the
 * same numbers (checked on every bundled page in {@code KmpTest}) in microseconds. Without page
 * text the counts here fall back to the index too.
 */
public final class FrequencyCount {
    /**
     * Words every program page uses ("program", "full time", "requirements"). They are not stopwords
     * for search, where "full-time" or "requirements" can matter, but they are never a page's topic.
     */
    static final Set<String> PAGE_STOPWORDS = Set.of(
            "program", "programs", "programme", "graduate", "student", "students", "studies", "study",
            "application", "applications", "apply", "applicant", "applicants", "admission", "admissions",
            "requirement", "requirements", "required", "require", "must", "may", "will", "can", "also",
            "time", "full", "part", "year", "years", "term", "terms", "deadline", "deadlines",
            "information", "page", "webpage", "website", "please", "contact", "see", "more", "click",
            "based", "after", "before", "within", "including", "per", "one", "two", "three", "new", "other",
            "minimum", "average", "equivalent", "final", "available", "offered", "following",
            "faculty", "department", "school", "university", "degree", "degrees", "course", "courses",
            "master", "masters", "academic", "complete", "completed", "completion", "identified", "least", "last",
            "mid", "four", "five", "additional", "level", "direct", "postdoctoral", "gps", "fgps", "sgs",
            "ubc", "mcgill", "toronto", "waterloo", "windsor", "uwindsor", "alberta");
    /** "CHL 398", "COMP 8547": an upper-case code followed by a number that is not a year. */
    private static final Pattern COURSE_CODE = Pattern.compile(
            "\\b([A-Z]{2,4})\\s?(?!(?:19|20)\\d{2}\\b)\\d{2,4}[A-Z]?\\b(?![.,]\\d)");
    /** "2.0 FCEs", "0.5 FCE": an upper-case unit right after an amount. */
    private static final Pattern UNIT_CODE = Pattern.compile("\\b\\d+(?:\\.\\d+)?\\s?([A-Z]{2,4})(s?)\\b");

    /** "FCEs", "TAs": an upper-case code with a plural s, with or without an amount before it. */
    private static final Pattern PLURAL_CODE = Pattern.compile("\\b([A-Z]{2,5})s\\b");
    /** Web addresses written out in the page text; their pieces (https, www, com) are not topics. */
    private static final Pattern WEB_ADDRESS = Pattern.compile("(?i)\\b(?:https?://|www\\.)\\S+");
    static final Set<String> URL_PIECES = Set.of("http", "https", "www", "html", "htm", "php", "aspx");

    private final InvertedIndex index;
    /** Page text by document id, or null to count from the index only. */
    private final Function<String, String> pageText;
    private final Map<String, String> normalizedPages = new java.util.concurrent.ConcurrentHashMap<>();

    /** Counts over the corpus's pages, with the corpus's index as the fallback. */
    public FrequencyCount(Corpus corpus) {
        this(corpus == null ? null : corpus.index(), corpus == null ? null : id -> {
            SearchDocument document = corpus.document(id);
            return document == null ? null : document.text();
        });
    }

    public FrequencyCount(InvertedIndex index) {
        this(index, null);
    }

    public FrequencyCount(InvertedIndex index, Function<String, String> pageText) {
        this.index = index;
        this.pageText = pageText;
    }

    /**
     * Occurrences of one word on one page, found with Boyer–Moore over the page's normalized words
     * (each word padded with spaces, so only whole words match). Without page text the index's
     * count is used.
     */
    public Result count(String word, String docId) {
        String text = docId == null || docId.isBlank() || pageText == null ? null : pageText.apply(docId);
        if (text == null && (docId == null || index == null || !index.knows(docId))) {
            return Result.error("That page is not in the index.");
        }
        if (word == null || word.isBlank()) {
            return Result.error("Enter a word to count.");
        }
        List<String> tokens = Tokens.words(word);
        if (tokens.size() != 1) {
            return Result.error("Count one word at a time (letters only, at least two).");
        }
        String term = tokens.get(0);
        if (text == null) {
            return Result.ok(term, index.frequency(term, docId));
        }
        String page = " " + String.join(" ", Tokens.words(text)) + " ";
        BoyerMoore matcher = new BoyerMoore(" " + term + " ");
        return Result.ok(term, matcher.evaluateFrequency(page));
    }

    /**
     * Per-term counts for a result card: "machine ×12, learning ×9". The page is normalized once
     * and each term is a KMP scan over it.
     */
    public Map<String, Integer> counts(List<String> terms, String docId) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (terms == null || terms.isEmpty()) {
            return out;
        }
        String normalized = normalizedPage(docId);
        for (String term : terms) {
            out.put(term, normalized == null ? (index == null ? 0 : index.frequency(term, docId))
                    : Kmp.countInNormalized(normalized, Kmp.normalize(term)));
        }
        return out;
    }

    /**
     * How many times a whole phrase ("machine learning") occurs on a page, found with KMP. Without
     * page text it falls back to the index's position lists.
     */
    public int phraseCount(List<String> words, String docId) {
        if (words == null || words.isEmpty() || docId == null) {
            return 0;
        }
        String normalized = normalizedPage(docId);
        return normalized == null ? index.phraseCount(words, docId)
                : Kmp.countInNormalized(normalized, Kmp.normalize(String.join(" ", words)));
    }

    /**
     * How often each query word occurs on one page and how often the whole query occurs as a
     * phrase, both found with KMP over the page text.
     */
    public PageMatch match(List<String> terms, List<String> phrase, String docId) {
        Map<String, Integer> termCounts = counts(terms, docId);
        int phraseHits = phrase == null || phrase.size() < 2 ? 0 : phraseCount(phrase, docId);
        return new PageMatch(termCounts, phraseHits);
    }

    /** A page's words, normalized for KMP once and then kept (pages are read-only after loading). */
    private String normalizedPage(String docId) {
        if (pageText == null || docId == null) {
            return null;
        }
        String cached = normalizedPages.get(docId);
        if (cached != null) {
            return cached;
        }
        String text = pageText.apply(docId);
        if (text == null) {
            return null;
        }
        String normalized = Kmp.normalize(text);
        normalizedPages.putIfAbsent(docId, normalized);
        return normalized;
    }

    /** Per-word KMP counts and phrase hits of one page. */
    public record PageMatch(Map<String, Integer> termCounts, int phraseHits) {
        /** Total occurrences of all query words. */
        public int occurrences() {
            int total = 0;
            for (int n : termCounts.values()) {
                total += n;
            }
            return total;
        }

        /** How many distinct query words occur at least once. */
        public int matchedTerms() {
            int matched = 0;
            for (int n : termCounts.values()) {
                if (n > 0) {
                    matched++;
                }
            }
            return matched;
        }
    }

    /**
     * The k most frequent non-stopword words of a text. Counting is one pass with a hash map;
     * the top k come out of a heap built bottom-up from the counts.
     */
    public static List<WordCount> topWords(String text, int k) {
        Map<String, Integer> counts = new HashMap<>();
        String prose = text == null ? "" : WEB_ADDRESS.matcher(text).replaceAll(" ");
        for (String word : Tokens.words(prose)) {
            if (isTopicWord(word)) {
                counts.merge(word, 1, Integer::sum);
            }
        }
        Map<String, Integer> codes = courseCodePrefixes(text);
        List<WordCount> all = new ArrayList<>();
        counts.forEach((word, count) -> {
            // A word used mostly as a course-code prefix ("chl" in "CHL 398") is not a topic.
            if (codes.getOrDefault(word, 0) * 2 < count) {
                all.add(new WordCount(word, count));
            }
        });
        Comparator<WordCount> order = Comparator.comparingInt(WordCount::count)
                .thenComparing(Comparator.comparing(WordCount::word).reversed());
        return BinaryHeap.of(all, order).popTop(k);
    }

    /**
     * True for a word that can say what a page is about: three letters or more, not a stopword, not a
     * word every program page uses ("program", "deadline"), not a piece of a web address.
     */
    public static boolean isTopicWord(String word) {
        return word != null && word.length() > 2 && !Tokens.isStopword(word) && !PAGE_STOPWORDS.contains(word)
                && !URL_PIECES.contains(word);
    }

    /** How often each folded word appears as the letters of a course code. */
    static Map<String, Integer> courseCodePrefixes(String text) {
        Map<String, Integer> codes = new HashMap<>();
        if (text == null) {
            return codes;
        }
        Matcher matcher = COURSE_CODE.matcher(text);
        while (matcher.find()) {
            codes.merge(Tokens.fold(matcher.group(1)), 1, Integer::sum);
        }
        Matcher plural = PLURAL_CODE.matcher(text);
        while (plural.find()) {
            codes.merge(Tokens.fold(plural.group(1)) + "s", 1, Integer::sum);
        }
        Matcher unit = UNIT_CODE.matcher(text);
        while (unit.find()) {
            String code = Tokens.fold(unit.group(1));
            if (!"gpa".equals(code)) {
                codes.merge(code + unit.group(2), 1, Integer::sum);
            }
        }
        return codes;
    }

    public record WordCount(String word, int count) {}

    public record Result(boolean ok, String word, int count, String error) {
        public static Result ok(String word, int count) {
            return new Result(true, word, count, "");
        }

        public static Result error(String error) {
            return new Result(false, "", 0, error);
        }
    }
}
