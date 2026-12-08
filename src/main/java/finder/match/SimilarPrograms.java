package finder.match;

import finder.index.FrequencyCount;
import finder.index.InvertedIndex;
import finder.index.Posting;
import finder.rank.BinaryHeap;
import finder.text.Tokens;
import finder.universities.SearchDocument;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "Same program at other universities": for one program page, the closest pages at the other
 * universities by cosine similarity of their weighted word-frequency vectors.
 *
 * <p>Each page becomes a hash map word → weight, with weight = (1 + ln tf) · ln(N / df): tf is how
 * often the word occurs on the page (a frequency count) and df how many pages use it (from the
 * inverted index), so words every page uses weigh almost nothing. Two more filters keep templates
 * out: the page-stopword list of the topic panel ("program", "deadline"), and words that appear on
 * more than half of one university's pages ("enrolment", "funding" on UBC's template) are dropped from
 * that university's vectors. The program name counts as well, as a second, smaller vector, so
 * "Civil Engineering" at two schools is recognised even when their pages are written differently.
 *
 * <p>Candidates come from the inverted index: only pages at other universities that share one of
 * the source page's {@value #SEED_TERMS} heaviest words are scored, instead of all N. Scores are
 * popped from the self-implemented {@link BinaryHeap}; the best one or two per university are kept,
 * {@value #MAX_RESULTS} at most. Vectors are built once per corpus (O(total words)); one lookup costs
 * O(candidates · vector size) and is cached.
 */
public final class SimilarPrograms {
    public static final int MAX_RESULTS = 5;
    public static final int PER_UNIVERSITY = 2;
    /** Below this a match is not shown: the pages share only generic words. */
    public static final double MIN_SCORE = 0.12;
    static final int SEED_TERMS = 25;
    static final double NAME_WEIGHT = 0.35;
    /** A word on more than this share of one university's pages is that university's template. */
    static final double TEMPLATE_SHARE = 0.5;
    static final int TEMPLATE_MIN_PAGES = 10;

    private final InvertedIndex index;
    private final Map<String, SearchDocument> documents = new LinkedHashMap<>();
    private final Map<String, Map<String, Double>> vectors = new HashMap<>();
    private final Map<String, Double> norms = new HashMap<>();
    private final Map<String, Map<String, Integer>> counts = new HashMap<>();
    private final Map<String, Map<String, Double>> nameVectors = new HashMap<>();
    private final Map<String, Double> nameNorms = new HashMap<>();
    private final Map<String, List<String>> seeds = new HashMap<>();
    private final Map<String, List<Match>> cache = new ConcurrentHashMap<>();
    private final Map<String, List<String>> topicCache = new ConcurrentHashMap<>();
    private final long buildNanos;

    public SimilarPrograms(List<SearchDocument> docs, InvertedIndex index) {
        long started = System.nanoTime();
        this.index = index;
        for (SearchDocument doc : docs) {
            documents.put(doc.docId(), doc);
        }
        Map<String, Set<String>> templates = templateWords(docs);
        Set<String> abbreviations = degreeAbbreviations(docs);
        int n = Math.max(1, index.documentCount());
        Comparator<Map.Entry<String, Double>> heavier = Comparator.comparingDouble(Map.Entry::getValue);
        for (SearchDocument doc : docs) {
            Set<String> template = templates.getOrDefault(doc.universityId(), Set.of());
            Map<String, Integer> counts = new HashMap<>();
            for (String word : Tokens.words(doc.text())) {
                if (FrequencyCount.isTopicWord(word) && !Tokens.isGenericNameWord(word) && !template.contains(word)
                        && !abbreviations.contains(word)) {
                    counts.merge(word, 1, Integer::sum);
                }
            }
            Map<String, Double> vector = new HashMap<>();
            counts.forEach((word, tf) -> {
                double idf = Math.log((double) n / Math.max(1, index.documentFrequency(word)));
                if (idf > 0) {
                    vector.put(word, (1 + Math.log(tf)) * idf);
                }
            });
            vectors.put(doc.docId(), vector);
            this.counts.put(doc.docId(), counts);
            norms.put(doc.docId(), norm(vector));
            Map<String, Double> name = new HashMap<>();
            for (String word : Tokens.meaningfulNameWords(withoutBrackets(doc.name()))) {
                if (word.length() > 2) {
                    double idf = Math.log((double) n / Math.max(1, index.documentFrequency(word)));
                    name.put(word, Math.max(idf, 0.1));
                }
            }
            nameVectors.put(doc.docId(), name);
            nameNorms.put(doc.docId(), norm(name));

            List<String> top = new ArrayList<>();
            for (Map.Entry<String, Double> entry : BinaryHeap.of(vector.entrySet(), heavier).popTop(SEED_TERMS)) {
                top.add(entry.getKey());
            }
            for (String word : name.keySet()) {
                if (!top.contains(word)) {
                    top.add(word);
                }
            }
            seeds.put(doc.docId(), top);
        }
        buildNanos = System.nanoTime() - started;
    }

    /** Time spent building the vectors, for the report. */
    public long buildNanos() {
        return buildNanos;
    }

    /**
     * How alike two given programs are, scored the same way as {@link #similarTo} (page and name
     * cosines combined) but for any pair, same university included; null when either is unknown.
     */
    public Match compare(String a, String b) {
        if (a == null || b == null || !documents.containsKey(a) || !documents.containsKey(b)) {
            return null;
        }
        double page = cosine(vectors.get(a), norms.get(a), vectors.get(b), norms.get(b));
        double name = cosine(nameVectors.get(a), nameNorms.get(a), nameVectors.get(b), nameNorms.get(b));
        SearchDocument other = documents.get(b);
        return new Match(b, other.universityId(), other.name(), (1 - NAME_WEIGHT) * page + NAME_WEIGHT * name,
                page, name, sharedTopics(a, b, 5));
    }

    /** The closest programs at the other universities, best first; empty for an unknown page. */
    public List<Match> similarTo(String docId) {
        if (docId == null || !documents.containsKey(docId)) {
            return List.of();
        }
        return cache.computeIfAbsent(docId, this::compute);
    }

    private List<Match> compute(String docId) {
        SearchDocument source = documents.get(docId);
        Set<String> candidates = new HashSet<>();
        for (String word : seeds.get(docId)) {
            for (Posting posting : index.postings(word)) {
                SearchDocument other = documents.get(posting.docId());
                if (other != null && !other.universityId().equals(source.universityId())) {
                    candidates.add(posting.docId());
                }
            }
        }
        List<Match> scored = new ArrayList<>();
        for (String id : candidates) {
            double page = cosine(vectors.get(docId), norms.get(docId), vectors.get(id), norms.get(id));
            double name = cosine(nameVectors.get(docId), nameNorms.get(docId), nameVectors.get(id), nameNorms.get(id));
            double score = (1 - NAME_WEIGHT) * page + NAME_WEIGHT * name;
            if (score >= MIN_SCORE) {
                SearchDocument other = documents.get(id);
                scored.add(new Match(id, other.universityId(), other.name(), score, page, name, sharedTopics(docId, id, 3)));
            }
        }
        BinaryHeap<Match> heap = BinaryHeap.of(scored, Comparator.comparingDouble(Match::score)
                .thenComparing(Comparator.comparing(Match::docId).reversed()));
        // First the best page of each other university, then second-best ones, so one school
        // cannot fill the whole list.
        Map<String, Integer> perUniversity = new HashMap<>();
        List<Match> firsts = new ArrayList<>();
        List<Match> seconds = new ArrayList<>();
        while (!heap.isEmpty()) {
            Match match = heap.pop();
            int seen = perUniversity.merge(match.universityId(), 1, Integer::sum);
            if (seen == 1) {
                firsts.add(match);
            } else if (seen <= PER_UNIVERSITY) {
                seconds.add(match);
            }
        }
        List<Match> picked = new ArrayList<>(firsts);
        for (Match match : seconds) {
            if (picked.size() >= MAX_RESULTS) {
                break;
            }
            picked.add(match);
        }
        if (picked.size() > MAX_RESULTS) {
            picked = new ArrayList<>(picked.subList(0, MAX_RESULTS));
        }
        // Back into one best-first list (at most five items) with the same heap.
        return BinaryHeap.of(picked, Comparator.comparingDouble(Match::score)
                .thenComparing(Comparator.comparing(Match::docId).reversed())).popTop(MAX_RESULTS);
    }

    /**
     * Words about the subject, not the paperwork: fees, funding, tests and deadlines are on every
     * page in some form and say nothing about what the program teaches.
     */
    static final Set<String> ADMIN_WORDS = Set.of("tuition", "fees", "fee", "funding", "loans", "loan", "deposit",
            "installment", "installments", "scholarship", "scholarships", "awards", "award", "financial", "ielts",
            "toefl", "pearson", "band", "score", "gpa", "average", "deadline", "deadlines", "enrolment", "enrollment",
            "admission", "admissions", "admitted", "admitting", "applicant", "applicants", "acceptance", "offer",
            "offers", "calendar", "campus", "international", "canadian", "domestic", "residents", "resident", "visa",
            "permit", "payment", "payments", "cost", "costs", "living", "housing", "income", "minus", "yes", "unit",
            "units", "credit", "credits", "term", "terms", "transcripts", "transcript", "references", "reference",
            "english", "proficiency", "test", "tests", "minimum", "requirements", "required", "eligible", "support",
            // Words that describe the page rather than the subject.
            "why", "below", "above", "number", "grad", "discipline", "disciplines", "relevant", "none", "reach", "out",
            "months", "month", "pass", "designed", "focuses", "focus", "fields", "field", "graded", "comprehensive",
            "technical", "alumni", "january", "february", "march", "april", "may", "june", "july", "august",
            "september", "october", "november", "december", "solid", "extract", "findings", "able", "access", "plan",
            "should", "including", "include", "includes", "various", "variety", "areas", "area", "opportunities",
            "median", "standing", "already", "second", "expect", "jan", "take", "single", "undergraduate", "topics",
            "committee", "examination", "exam", "exams", "candidacy", "demonstrated", "alternative", "fellows");

    /**
     * The program's main topics: its page words with the highest weight (count × rarity, the same
     * vector the similarity uses) that the page repeats at least twice, leaving out paperwork words.
     */
    public List<String> topics(String docId, int k) {
        if (docId == null || !vectors.containsKey(docId)) {
            return List.of();
        }
        return topicCache.computeIfAbsent(docId + "|" + k, key -> computeTopics(docId, k));
    }

    private List<String> computeTopics(String docId, int k) {
        Map<String, Double> vector = vectors.get(docId);
        if (vector == null) {
            return List.of();
        }
        Map<String, Integer> tf = counts.get(docId);
        String text = documents.get(docId).text();
        int n = Math.max(1, index.documentCount());
        Map<String, Double> repeated = new HashMap<>();
        Map<String, Double> once = new HashMap<>();
        vector.forEach((word, weight) -> {
            int count = tf.getOrDefault(word, 0);
            if (!ADMIN_WORDS.contains(word) && !word.chars().allMatch(Character::isDigit)) {
                // Repetition matters more here than rarity: a topic is what the page keeps talking about.
                double score = count * Math.sqrt(Math.log((double) n / Math.max(1, index.documentFrequency(word))));
                (count > 1 ? repeated : once).put(word, score);
            }
        });
        List<String> out = new ArrayList<>();
        Comparator<Map.Entry<String, Double>> heavier = Comparator.<Map.Entry<String, Double>>comparingDouble(Map.Entry::getValue)
                .thenComparing(Map.Entry::getKey, Comparator.reverseOrder());
        // Words the page repeats first; a short page is topped up with words it names once.
        for (Map<String, Double> pool : List.of(repeated, once)) {
            BinaryHeap<Map.Entry<String, Double>> heap = BinaryHeap.of(pool.entrySet(), heavier);
            int limit = pool == repeated ? k : Math.min(k, 3);
            while (!heap.isEmpty() && out.size() < limit) {
                String word = heap.pop().getKey();
                // A word named once must at least be a full word ("geo" in "Geo-Environmental" is not).
                if ((pool == repeated || word.length() >= 5) && readsAsWord(word, text)) {
                    out.add(word);
                }
            }
        }
        return out;
    }

    /**
     * True when the page writes the word as ordinary prose at least once: not only in capitals
     * ("CIV" in "CIV1001", a course code) and not only inside a web or e-mail address.
     */
    static boolean readsAsWord(String word, String text) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?<![\\p{L}\\p{N}])" + java.util.regex.Pattern.quote(word)
                + "(?![\\p{L}\\p{N}])", java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE).matcher(text);
        while (m.find()) {
            char before = m.start() > 0 ? text.charAt(m.start() - 1) : ' ';
            char after = m.end() < text.length() ? text.charAt(m.end()) : ' ';
            boolean address = "@/._-".indexOf(before) >= 0 || after == '@' || after == '/'
                    || (after == '.' && m.end() + 1 < text.length() && Character.isLetterOrDigit(text.charAt(m.end() + 1)));
            boolean capitals = word.length() <= 4 && m.group().equals(m.group().toUpperCase(java.util.Locale.ROOT));
            if (!address && !capitals) {
                return true;
            }
        }
        return false;
    }

    /** The words that contribute most to the similarity of two pages: highest weight product first. */
    List<String> sharedTopics(String a, String b, int k) {
        Map<String, Double> va = vectors.get(a);
        Map<String, Double> vb = vectors.get(b);
        Map<String, Double> shared = new HashMap<>();
        Map<String, Double> smaller = va.size() <= vb.size() ? va : vb;
        Map<String, Double> larger = smaller == va ? vb : va;
        Map<String, Integer> ca = counts.get(a);
        Map<String, Integer> cb = counts.get(b);
        smaller.forEach((word, weight) -> {
            Double other = larger.get(word);
            // A topic is a word both pages come back to, not one that each happens to use once.
            if (other != null && ca.getOrDefault(word, 0) > 1 && cb.getOrDefault(word, 0) > 1) {
                shared.put(word, weight * other);
            }
        });
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, Double> entry : BinaryHeap.of(shared.entrySet(),
                Comparator.<Map.Entry<String, Double>>comparingDouble(Map.Entry::getValue)
                        .thenComparing(Map.Entry::getKey, Comparator.reverseOrder())).popTop(k)) {
            out.add(entry.getKey());
        }
        return out;
    }

    /** Words on more than half of one university's pages, per university with at least ten pages. */
    static Map<String, Set<String>> templateWords(List<SearchDocument> docs) {
        Map<String, Integer> pages = new HashMap<>();
        Map<String, Map<String, Integer>> df = new HashMap<>();
        for (SearchDocument doc : docs) {
            pages.merge(doc.universityId(), 1, Integer::sum);
            Map<String, Integer> counts = df.computeIfAbsent(doc.universityId(), key -> new HashMap<>());
            for (String word : new HashSet<>(Tokens.words(doc.text()))) {
                counts.merge(word, 1, Integer::sum);
            }
        }
        Map<String, Set<String>> out = new HashMap<>();
        df.forEach((university, counts) -> {
            int total = pages.get(university);
            Set<String> words = new HashSet<>();
            if (total >= TEMPLATE_MIN_PAGES) {
                counts.forEach((word, count) -> {
                    if (count > TEMPLATE_SHARE * total) {
                        words.add(word);
                    }
                });
            }
            out.put(university, words);
        });
        return out;
    }

    private static final java.util.regex.Pattern BRACKETS = java.util.regex.Pattern.compile("\\(([^)]*)\\)");
    private static final java.util.regex.Pattern ACRONYM = java.util.regex.Pattern.compile("[A-Z][a-z.]*[A-Z][A-Za-z.]*");

    /** Degree abbreviations written in brackets after program names ("MEng", "MPH", "MScAC"): not topics. */
    static Set<String> degreeAbbreviations(List<SearchDocument> docs) {
        Set<String> out = new HashSet<>();
        for (SearchDocument doc : docs) {
            java.util.regex.Matcher brackets = BRACKETS.matcher(doc.name() == null ? "" : doc.name());
            while (brackets.find()) {
                for (String piece : brackets.group(1).split("[\\s,/()]+")) {
                    if (piece.length() <= 8 && ACRONYM.matcher(piece).matches()) {
                        out.add(Tokens.fold(piece.replace(".", "")));
                    }
                }
            }
        }
        return out;
    }

    /** "Civil Engineering (MEng)" → "Civil Engineering": degree abbreviations in brackets are not the subject. */
    static String withoutBrackets(String name) {
        return name == null ? "" : name.replaceAll("\\([^)]*\\)", " ");
    }

    static double cosine(Map<String, Double> a, double normA, Map<String, Double> b, double normB) {
        if (a == null || b == null || normA == 0 || normB == 0) {
            return 0;
        }
        Map<String, Double> smaller = a.size() <= b.size() ? a : b;
        Map<String, Double> larger = smaller == a ? b : a;
        double dot = 0;
        for (Map.Entry<String, Double> entry : smaller.entrySet()) {
            Double other = larger.get(entry.getKey());
            if (other != null) {
                dot += entry.getValue() * other;
            }
        }
        return dot / (normA * normB);
    }

    private static double norm(Map<String, Double> vector) {
        double sum = 0;
        for (double value : vector.values()) {
            sum += value * value;
        }
        return Math.sqrt(sum);
    }

    /**
     * One similar program: its overall score (page and name cosines combined), the two parts, and
     * the shared words that explain it.
     */
    public record Match(String docId, String universityId, String name, double score, double pageScore,
                        double nameScore, List<String> sharedTopics) {
        public int percent() {
            return (int) Math.round(score * 100);
        }
    }
}
