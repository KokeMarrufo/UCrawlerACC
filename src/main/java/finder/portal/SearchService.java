package finder.portal;

import finder.AppConfig;
import finder.crawl.Program;
import finder.index.FrequencyCount;
import finder.index.SearchFrequency;
import finder.match.ProgramFit;
import finder.rank.BoyerMoore;
import finder.rank.KeywordRanker;
import finder.rank.MergeSort;
import finder.rank.WeightModel;
import finder.text.Snippet;
import finder.text.SpellChecker;
import finder.text.Tokens;
import finder.text.Trie;
import finder.text.WordCompletion;
import finder.universities.Corpus;
import finder.universities.ProgramProfile;
import finder.universities.SearchDocument;

import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The one search bar of the portal, wired through every text feature:
 *
 * <ol>
 *   <li>word completion (trie, ranked by corpus frequency) while typing;</li>
 *   <li>query words → inverted index → occurrence count per program page;</li>
 *   <li>optional university filter, applied to the index scores before ranking;</li>
 *   <li>top results popped from a binary heap, ordered by query words matched, phrase present,
 *       words in the program name, phrase matches and total occurrences (or re-ordered by the weighted mergesort when the
 *       "best value" sort is chosen);</li>
 *   <li>per-result frequency count of each query word on that page;</li>
 *   <li>spell checking: a word that is unknown, or a probable typo of a much more common word,
 *       is replaced by its best suggestion and the corrected query runs automatically when it
 *       matches something (words touching markup or code symbols are never corrected);</li>
 *   <li>search frequency: the query is counted and added to the user's recent searches.</li>
 * </ol>
 *
 * The index and dictionaries live in one immutable {@link Engine}; a finished crawl swaps it
 * atomically, so searches running at that moment finish on the old data.
 */
public final class SearchService {
    public static final int PAGE_SIZE = 10;
    public static final int MAX_QUERY_LENGTH = 200;
    private static final int MAX_FIX_SUGGESTIONS = 4;
    private static final int PHRASE_POOL = 30;
    private static final int FUZZY_MIN_PREFIX = 4;

    private final AtomicReference<Engine> engine = new AtomicReference<>();
    private final SearchFrequency searchFrequency;

    public SearchService(Corpus corpus, SearchFrequency searchFrequency) {
        this.searchFrequency = searchFrequency;
        swap(corpus);
    }

    public void swap(Corpus corpus) {
        engine.set(new Engine(corpus));
    }

    public Corpus corpus() {
        return engine.get().corpus();
    }

    public SpellChecker spellChecker() {
        return engine.get().spell();
    }

    public SearchFrequency searchFrequency() {
        return searchFrequency;
    }

    /**
     * Suggestions while the user types: "machine lea" → "machine learning". The last word is
     * completed from the trie. Finished words that are not in the dictionary are corrected, and
     * when the last word has no completion at all it is corrected by edit distance instead, so
     * "machne lea" offers "machine learning" and "enginering" offers "engineering".
     */
    public List<Completion> complete(String typed, int limit) {
        List<Completion> out = new ArrayList<>();
        if (typed == null || typed.isBlank() || typed.length() > MAX_QUERY_LENGTH || Tokens.hasMarkup(typed)) {
            return out; // markup or code is not a search to complete or correct
        }
        Engine current = engine.get();
        int cut = typed.lastIndexOf(' ');
        String head = cut < 0 ? "" : typed.substring(0, cut + 1);
        String last = WordCompletion.normalize(typed.substring(cut + 1));
        List<String> headWords = Tokens.words(head);
        SpellChecker.Correction headFix = headWords.isEmpty() ? null : current.spell().correct(headWords);
        String fixedHead = headFix == null ? head : headFix.query() + " ";
        if (last.isEmpty()) {
            if (headFix != null) {
                out.add(new Completion(headFix.query(), 0, 0, headFix.query(), true));
            }
            return out;
        }
        List<String> fixedWords = Tokens.words(fixedHead);
        String previous = fixedWords.isEmpty() ? null : fixedWords.get(fixedWords.size() - 1);
        int wanted = headFix != null ? Math.min(limit, MAX_FIX_SUGGESTIONS) : limit;
        int pool = previous == null ? wanted : Math.max(wanted, PHRASE_POOL);
        boolean headChanged = headFix != null;

        SpellChecker spell = current.spell();
        // The typed word itself may be a typo that happens to occur on a page ("compter", once,
        // next to "computer", hundreds of times): offer the likely word first, never the typo.
        for (Trie.Completion completion : current.completion().completeWithCounts(last, pool)) {
            if (!isNoise(spell, completion.word())) {
                out.add(completion(current, previous, fixedHead, completion.word(), completion.count(), headChanged));
            }
        }
        SpellChecker.Suggestion intended = out.isEmpty() ? spell.likelyIntended(last) : null;
        if (intended != null) {
            for (Trie.Completion completion : current.completion().completeWithCounts(intended.word(), pool)) {
                if (!isNoise(spell, completion.word())) {
                    out.add(completion(current, previous, fixedHead, completion.word(), completion.count(), true));
                }
            }
        }
        boolean exactFollows = out.stream().anyMatch(c -> c.together() > 0);
        if (last.length() >= FUZZY_MIN_PREFIX && (out.isEmpty() || (previous != null && !exactFollows))) {
            List<Completion> fuzzy = new ArrayList<>();
            // First choice: completions of whole words one edit away ("lern" -> learn -> learning).
            for (String word : oneEditWords(spell, last)) {
                for (Trie.Completion completion : current.completion().completeWithCounts(word, pool)) {
                    if (!isNoise(spell, completion.word())) {
                        fuzzy.add(completion(current, previous, fixedHead, completion.word(), completion.count(), true));
                    }
                }
            }
            // Only when no whole word is one edit away: prefixes within one edit ("machin" -> machine…).
            if (fuzzy.isEmpty()) {
                for (Trie.Match match : current.corpus().vocabulary().trie().fuzzyCompletions(last, 1, pool)) {
                    if (!isNoise(spell, match.word())) {
                        fuzzy.add(completion(current, previous, fixedHead, match.word(), match.count(),
                                headChanged || match.distance() > 0));
                    }
                }
            }
            if (out.isEmpty() || fuzzy.stream().anyMatch(c -> c.together() > 0)) {
                out = fuzzy;
            }
        }
        if (out.isEmpty() && last.length() >= 3) {
            for (SpellChecker.Suggestion suggestion : current.spell().suggest(last, SpellChecker.MAX_DISTANCE, pool)) {
                out.add(completion(current, previous, fixedHead, suggestion.word(), suggestion.frequency(), true));
            }
        }
        if (out.stream().anyMatch(c -> c.count() > 1)) {
            // A word seen once ("computerfacilities", two words run together on one page) is dropped
            // when real completions exist.
            out.removeIf(c -> c.count() <= 1);
        }
        if (previous != null) {
            if (out.stream().anyMatch(c -> c.together() > 0)) {
                out = new ArrayList<>(out.stream().filter(c -> c.together() > 0).toList());
            }
            out = new ArrayList<>(MergeSort.sort(out, Comparator.comparingInt(Completion::together).reversed()));
        }
        if (out.size() > wanted) {
            out = new ArrayList<>(out.subList(0, wanted));
        }
        return out;
    }

    /** Stopwords ("the" -> their, they) and probable page typos are never offered as completions. */
    private static boolean isNoise(SpellChecker spell, String word) {
        return Tokens.isStopword(word) || spell.likelyIntended(word) != null;
    }

    /**
     * Known words one edit from {@code typed} with the same first letter, most frequent first, at most
     * three: the corrections whose completions are offered for a mistyped prefix.
     */
    private static List<String> oneEditWords(SpellChecker spell, String typed) {
        List<String> out = new ArrayList<>();
        for (SpellChecker.Suggestion suggestion : MergeSort.sort(spell.suggest(typed, 1, 20),
                Comparator.comparingInt(SpellChecker.Suggestion::frequency).reversed())) {
            if (suggestion.word().charAt(0) == typed.charAt(0) && !isNoise(spell, suggestion.word()) && out.size() < 3) {
                out.add(suggestion.word());
            }
        }
        return out;
    }

    private static Completion completion(Engine current, String previous, String head, String word, int count,
                                         boolean fix) {
        int together = previous == null ? 0 : current.corpus().index().phraseTotal(List.of(previous, word));
        return new Completion(word, count, together, head + word, fix);
    }

    /**
     * One suggestion. {@code count} is how often the word occurs in the pages, {@code together} how
     * often it directly follows the previous typed word (completions are ranked by it, then by count),
     * and {@code fix} is true when choosing it also corrects the spelling of what was typed.
     */
    public record Completion(String word, int count, int together, String query, boolean fix) {}

    public FrequencyCount.Result frequency(String word, String docId) {
        return engine.get().counts().count(word, docId);
    }

    public List<FrequencyCount.WordCount> topWords(String docId, int k) {
        SearchDocument document = engine.get().corpus().document(docId);
        return document == null ? List.of() : FrequencyCount.topWords(document.text(), k);
    }

    /** The closest programs at the other universities ("Same program at other universities"). */
    /** Up to six distinct subject words of a program page, for the statement hint; empty if unknown. */
    public List<String> programTopics(String docId) {
        if (docId == null || docId.isBlank()) {
            return List.of();
        }
        return finder.match.TopicHints.distinct(engine.get().corpus().similarPrograms().topics(docId, 12), 6);
    }

    public List<finder.match.SimilarPrograms.Match> similarPrograms(String docId) {
        return engine.get().corpus().similarPrograms().similarTo(docId);
    }

    public List<SearchFrequency.Entry> trending(int k) {
        return searchFrequency.trending(k);
    }

    public List<String> recent(String username) {
        return searchFrequency.recent(username);
    }

    public ProgramFit.Result recommend(ProgramFit.Request request, LocalDate today) {
        Engine current = engine.get();
        return ProgramFit.recommend(current.corpus(), current.spell(), request, today);
    }

    /** Result order: most relevant, best value (tuition, time, offer rate) or best fit for the filters. */
    public enum Sort { RELEVANCE, VALUE, FIT }

    /**
     * One search. {@code fit} carries the "Fits my budget" filters (budget, residency, level, format,
     * delivery, open deadline); null or empty means no filters.
     */
    public record Request(String query, String universityId, String username, Sort sort, boolean international,
                          int page, boolean exact, ProgramFit.Request fit) {
        public Request {
            query = query == null ? "" : query.trim();
            universityId = universityId == null ? "" : universityId.trim();
            sort = sort == null ? Sort.RELEVANCE : sort;
            page = Math.max(1, page);
        }

        public Request(String query, String universityId, String username, Sort sort, boolean international,
                       int page, boolean exact) {
            this(query, universityId, username, sort, international, page, exact, null);
        }

        /** True when the fit filters or the fit order apply to this search. */
        public boolean fitting() {
            return (fit != null && fit.filters()) || sort == Sort.FIT;
        }

        ProgramFit.Request fitOrAny() {
            return fit == null ? ProgramFit.Request.any() : fit;
        }

        public static Request of(String query) {
            return new Request(query, "", null, Sort.RELEVANCE, false, 1, false);
        }
    }

    public record Hit(
            Program program,
            SearchDocument document,
            String universityName,
            int score,
            int nameTerms,
            int phraseHits,
            String phrase,
            Map<String, Integer> termCounts,
            List<Snippet.Part> snippet,
            ProgramProfile profile,
            WeightModel.ScoredProgram value,
            List<String> requirements,
            ProgramFit.Pick fit) {}

    /** What the fit filters did: programs left out by reason, and the per-university comparison. */
    public record Fit(Map<String, Integer> excluded, List<ProgramFit.UniversitySummary> comparison) {}

    public record Facet(String universityId, String name, int matches) {}

    public record Result(
            String query,
            String error,
            List<String> terms,
            List<String> missingTerms,
            SpellChecker.Correction correction,
            boolean autoCorrected,
            Map<String, List<SpellChecker.Suggestion>> alternatives,
            List<Hit> hits,
            int total,
            int page,
            int pages,
            List<Facet> facets,
            long micros,
            Fit fit) {

        public boolean ok() {
            return error == null || error.isEmpty();
        }

        /** True when there were no search words and the results are every program that fits the filters. */
        public boolean browsing() {
            return ok() && terms.isEmpty();
        }

        static Result error(String query, String message) {
            return new Result(query, message, List.of(), List.of(), null, false, Map.of(), List.of(), 0, 1, 0,
                    List.of(), 0, null);
        }
    }

    public Result search(Request request) {
        long started = System.nanoTime();
        Engine current = engine.get();
        String query = request.query();
        if (!request.universityId().isEmpty() && current.corpus().university(request.universityId()) == null) {
            return Result.error(query, "Unknown university filter.");
        }
        if (query.isEmpty()) {
            return request.fitting() ? browse(current, request, started)
                    : Result.error(query, "Type a program, subject or skill to search.");
        }
        if (query.length() > MAX_QUERY_LENGTH) {
            return Result.error(query.substring(0, 40) + "…", "That search is too long. Use a few keywords.");
        }
        List<String> terms = Tokens.queryTerms(query);
        if (terms.isEmpty()) {
            return Result.error(query, Tokens.words(query).isEmpty()
                    ? "Use letters: each search word needs at least two."
                    : "Words like \u201cthe\u201d and \u201cof\u201d are in every page. Add a subject, for example data science.");
        }

        // Words from markup or code ("<script>alert(1)") are not misspelled English: never corrected.
        SpellChecker.Correction correction = request.exact() ? null
                : current.spell().correct(terms, Tokens.wordsNextToMarkup(query));
        Map<String, Integer> all = current.corpus().index().keywordScores(terms);
        boolean autoCorrected = false;
        if (correction != null) {
            List<String> corrected = Tokens.queryTerms(correction.query());
            Map<String, Integer> retry = current.corpus().index().keywordScores(corrected);
            if (!retry.isEmpty()) {
                terms = corrected;
                all = retry;
                autoCorrected = true;
            }
        }
        recordSearch(current, request.username(), autoCorrected ? correction.query() : query, terms, !all.isEmpty());
        List<String> missing = current.corpus().index().missing(terms);

        Map<String, List<SpellChecker.Suggestion>> alternatives = new LinkedHashMap<>();
        if (all.isEmpty()) {
            for (String term : terms) {
                if (!current.spell().known(term)) {
                    alternatives.put(term, current.spell().suggest(term, SpellChecker.MAX_DISTANCE, 5));
                }
            }
        }

        List<String> phrase = Tokens.words(autoCorrected ? correction.query() : query);
        Map<String, ProgramFit.Pick> fitById = new HashMap<>();
        ProgramFit.Evaluation evaluation = null;
        if (request.fitting() && !all.isEmpty()) {
            List<Program> pool = new ArrayList<>();
            for (String id : all.keySet()) {
                Program program = current.corpus().programById(id);
                if (program != null) {
                    pool.add(program);
                }
            }
            evaluation = ProgramFit.evaluate(current.corpus(), pool, terms, request.fitOrAny(), AppConfig.today(), false);
            for (ProgramFit.Pick pick : evaluation.picks()) {
                fitById.put(pick.program().getId(), pick);
            }
        }
        Map<String, Integer> facetsCount = new HashMap<>();
        Map<String, KeywordRanker.Signals> filtered = new HashMap<>();
        java.util.Set<String> complete = new java.util.HashSet<>();
        // Page ranking: the index only picks the candidate pages (those with at least one query
        // word); each query word is counted with KMP over the candidate's page text, and the whole
        // phrase with Boyer-Moore.
        Map<String, FrequencyCount.PageMatch> matches = new HashMap<>();
        for (Map.Entry<String, Integer> entry : all.entrySet()) {
            Program program = current.corpus().programById(entry.getKey());
            if (program == null || (evaluation != null && !fitById.containsKey(entry.getKey()))) {
                continue;
            }
            facetsCount.merge(program.getUniversityId(), 1, Integer::sum);
            // Each query word is counted with KMP (FrequencyCount.match); the whole phrase with
            // Boyer-Moore (rank.BoyerMoore).
            FrequencyCount.PageMatch words = current.counts().match(terms, null, entry.getKey());
            SearchDocument rankingDocument = current.corpus().document(entry.getKey());
            int phraseHits = 0;
            if (phrase.size() > 1 && rankingDocument != null) {
                phraseHits = BoyerMoore.countPhrase(rankingDocument.text(), String.join(" ", phrase));
            }
            FrequencyCount.PageMatch match = new FrequencyCount.PageMatch(words.termCounts(), phraseHits);
            matches.put(entry.getKey(), match);
            int matched = match.matchedTerms();
            if (matched == terms.size() || match.phraseHits() > 0) {
                complete.add(entry.getKey());
            }
            if (request.universityId().isEmpty() || request.universityId().equals(program.getUniversityId())) {
                List<String> nameWords = Tokens.meaningfulNameWords(program.getName());
                int inName = 0;
                for (String term : terms) {
                    if (nameWords.contains(term)) {
                        inName++;
                    }
                }
                filtered.put(entry.getKey(), new KeywordRanker.Signals(match.occurrences(), matched, inName,
                        match.phraseHits()));
            }
        }
        List<Facet> facets = new ArrayList<>();
        current.corpus().universities().forEach(source ->
                facets.add(new Facet(source.id(), source.shortName(), facetsCount.getOrDefault(source.id(), 0))));

        int total = filtered.size();
        int pages = Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.min(request.page(), pages);
        List<KeywordRanker.Hit> ranked;
        Map<String, WeightModel.ScoredProgram> values = new HashMap<>();
        if (request.sort() == Sort.VALUE && total > 0) {
            List<Program> programs = new ArrayList<>();
            for (String id : filtered.keySet()) {
                programs.add(current.corpus().programById(id));
            }
            WeightModel.Weights weights = new WeightModel.Weights(1, 1, 1, request.international());
            for (WeightModel.ScoredProgram scored : WeightModel.score(programs, weights)) {
                values.put(scored.program().getId(), scored);
            }
            boolean multiWord = phrase.size() > 1;
            Comparator<KeywordRanker.Hit> byValue = Comparator.comparingInt(KeywordRanker.Hit::matchedTerms)
                    .thenComparingInt(hit -> multiWord && hit.phraseHits() > 0 ? 1 : 0)
                    .thenComparingDouble(hit -> valueScore(values.get(hit.docId())))
                    .thenComparing(KeywordRanker.ORDER);
            ranked = current.ranker().topBy(filtered, current.corpus().namesById(), page * PAGE_SIZE, byValue);
        } else if (request.sort() == Sort.FIT && total > 0) {
            Comparator<KeywordRanker.Hit> byFit = Comparator.comparingInt(KeywordRanker.Hit::matchedTerms)
                    .thenComparingDouble(hit -> fitById.get(hit.docId()).score())
                    .thenComparing(KeywordRanker.ORDER);
            ranked = current.ranker().topBy(filtered, current.corpus().namesById(), page * PAGE_SIZE, byFit);
        } else {
            ranked = current.ranker().topBySignals(filtered, current.corpus().namesById(), page * PAGE_SIZE);
        }
        int from = Math.min(ranked.size(), (page - 1) * PAGE_SIZE);
        int to = Math.min(ranked.size(), page * PAGE_SIZE);

        LinkedHashSet<String> termSet = new LinkedHashSet<>(terms);
        List<Hit> hits = new ArrayList<>();
        for (KeywordRanker.Hit hit : ranked.subList(from, to)) {
            Program program = current.corpus().programById(hit.docId());
            SearchDocument document = current.corpus().document(hit.docId());
            hits.add(new Hit(program, document, current.corpus().universityName(program.getUniversityId()),
                    hit.score(), hit.nameTerms(), hit.phraseHits(), phrase.size() > 1 ? String.join(" ", phrase) : "",
                    matches.get(hit.docId()).termCounts(),
                    Snippet.around(document.text(), termSet, 240),
                    current.corpus().profile(hit.docId()), values.get(hit.docId()),
                    current.corpus().facts(hit.docId()).requirements(), fitById.get(hit.docId())));
        }
        Fit fit = evaluation == null ? null
                : new Fit(evaluation.excluded(), ProgramFit.compare(current.corpus(), evaluation.picks(),
                        pick -> complete.contains(pick.program().getId())));
        long micros = (System.nanoTime() - started) / 1_000;
        return new Result(query, "", terms, missing, correction, autoCorrected, alternatives, hits, total, page,
                total == 0 ? 0 : pages, facets, micros, fit);
    }

    /**
     * No search words but fit filters: every program that passes them, best fit first (the order
     * comes from ProgramFit's MergeSort), with the same university facets and paging as a search.
     */
    private Result browse(Engine current, Request request, long started) {
        ProgramFit.Evaluation evaluation = ProgramFit.evaluate(current.corpus(), current.corpus().programs(), List.of(),
                request.fitOrAny(), AppConfig.today(), false);
        Map<String, Integer> facetsCount = new HashMap<>();
        List<ProgramFit.Pick> kept = new ArrayList<>();
        for (ProgramFit.Pick pick : evaluation.picks()) {
            String uni = pick.program().getUniversityId();
            facetsCount.merge(uni, 1, Integer::sum);
            if (request.universityId().isEmpty() || request.universityId().equals(uni)) {
                kept.add(pick);
            }
        }
        List<Facet> facets = new ArrayList<>();
        current.corpus().universities().forEach(source ->
                facets.add(new Facet(source.id(), source.shortName(), facetsCount.getOrDefault(source.id(), 0))));
        int total = kept.size();
        int pages = Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
        int page = Math.min(request.page(), pages);
        List<Hit> hits = new ArrayList<>();
        for (ProgramFit.Pick pick : kept.subList(Math.min(total, (page - 1) * PAGE_SIZE), Math.min(total, page * PAGE_SIZE))) {
            String id = pick.program().getId();
            SearchDocument document = current.corpus().document(id);
            hits.add(new Hit(pick.program(), document, current.corpus().universityName(pick.program().getUniversityId()),
                    0, 0, 0, "", Map.of(), Snippet.around(document.text(), java.util.Set.of(), 240),
                    current.corpus().profile(id), null, current.corpus().facts(id).requirements(), pick));
        }
        long micros = (System.nanoTime() - started) / 1_000;
        return new Result("", "", List.of(), List.of(), null, false, Map.of(), hits, total, page, total == 0 ? 0 : pages,
                facets, micros, new Fit(evaluation.excluded(), ProgramFit.compare(current.corpus(), evaluation.picks())));
    }

    private static double valueScore(WeightModel.ScoredProgram scored) {
        return scored == null || !Double.isFinite(scored.score()) ? -1 : scored.score();
    }

    /**
     * Trending and recent searches only learn from clean input: the corrected words, and only words
     * that are in the index, are not stopwords and are not likely typos. Markup-like input is dropped.
     */
    private void recordSearch(Engine current, String username, String effectiveQuery, List<String> terms,
                              boolean found) {
        if (!found || effectiveQuery.indexOf('<') >= 0 || effectiveQuery.indexOf('>') >= 0) {
            return;
        }
        List<String> clean = new ArrayList<>();
        for (String term : terms) {
            if (isTrendable(current, term)) {
                clean.add(term);
            }
        }
        if (clean.isEmpty()) {
            return;
        }
        try {
            searchFrequency.record(username, effectiveQuery, clean);
        } catch (IOException ex) {
            System.err.println("Could not save search frequency: " + ex.getMessage());
        }
    }

    private static boolean isTrendable(Engine current, String term) {
        return !Tokens.isStopword(term)
                && current.corpus().index().totalFrequency(term) > 0
                && current.spell().likelyIntended(term) == null;
    }

    /** Drops saved trending words that the current corpus would no longer record. */
    public int pruneSearchFrequency() {
        Engine current = engine.get();
        try {
            return searchFrequency.prune(word -> !isTrendable(current, word));
        } catch (IOException ex) {
            System.err.println("Could not clean search frequency: " + ex.getMessage());
            return 0;
        }
    }

    /** Everything derived from one corpus. Built once, then only read. */
    private record Engine(Corpus corpus, SpellChecker spell, WordCompletion completion, FrequencyCount counts,
                          KeywordRanker ranker) {
        Engine(Corpus corpus) {
            this(corpus, new SpellChecker(corpus.vocabulary()), new WordCompletion(corpus.vocabulary()),
                    new FrequencyCount(corpus.index(), id -> {
                        SearchDocument document = corpus.document(id);
                        return document == null ? null : document.text();
                    }), new KeywordRanker());
        }
    }
}
