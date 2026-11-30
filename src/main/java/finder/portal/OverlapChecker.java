package finder.portal;

import finder.text.StatementOverlap;
import finder.universities.Corpus;
import finder.universities.SearchDocument;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Statement overlap on the advisor desk: each application's "Why this program?" compared with the
 * other applicants' statements (LCS share and copied passages) and with the program's own page
 * (copied passages). Both flags need a copied run of at least {@link StatementOverlap#MIN_RUN} words,
 * so a hash map of every statement's 8-word shingles first picks the pairs that share one; only those
 * pairs pay for the O(n·m) LCS rows. Statements never change after submission, so every pair result
 * is cached and the desk then costs a map lookup per pair.
 */
final class OverlapChecker {
    /** Compare with at most this many other statements (the newest), so the desk stays fast. */
    static final int MAX_OTHERS = 200;

    private final Map<String, StatementOverlap.Result> cache = new ConcurrentHashMap<>();
    private final Map<String, PageWords> pages = new ConcurrentHashMap<>();

    /** A program page's words and its set of 8-word shingles, built once per page version. */
    private record PageWords(List<String> words, java.util.Set<String> shingles) {}

    /** One reason to look closer at an application. {@code otherId} is empty for the program page. */
    record Finding(String otherId, String otherName, boolean otherEarlier, int percent, int copiedWords, int longestRun) {
        boolean page() {
            return otherId.isEmpty();
        }
    }

    record Report(List<Finding> findings, List<int[]> highlights) {
        static final Report NONE = new Report(List.of(), List.of());
    }

    /** Findings for every application that has one, keyed by application id. */
    Map<String, Report> check(List<ApplicationStore.Application> applications, Corpus corpus) {
        Map<String, Report> out = new LinkedHashMap<>();
        List<ApplicationStore.Application> others = applications.size() > MAX_OTHERS
                ? applications.subList(0, MAX_OTHERS) : applications;
        Map<String, List<StatementOverlap.Token>> tokensById = new HashMap<>();
        Map<String, List<Integer>> shingleOwners = new HashMap<>();
        for (int i = 0; i < others.size(); i++) {
            List<StatementOverlap.Token> tokens = StatementOverlap.tokens(others.get(i).statement());
            tokensById.put(others.get(i).id(), tokens);
            for (String shingle : shingles(StatementOverlap.words(tokens))) {
                List<Integer> owners = shingleOwners.computeIfAbsent(shingle, k -> new ArrayList<>());
                if (owners.isEmpty() || owners.get(owners.size() - 1) != i) {
                    owners.add(i);
                }
            }
        }
        for (ApplicationStore.Application a : applications) {
            List<StatementOverlap.Token> tokens = tokensById.computeIfAbsent(a.id(), id -> StatementOverlap.tokens(a.statement()));
            if (tokens.size() < StatementOverlap.MIN_RUN) {
                continue;
            }
            List<String> words = StatementOverlap.words(tokens);
            List<String> own = shingles(words);
            boolean[] candidate = new boolean[others.size()];
            for (String shingle : own) {
                for (int owner : shingleOwners.getOrDefault(shingle, List.of())) {
                    candidate[owner] = true;
                }
            }
            List<Finding> findings = new ArrayList<>();
            List<StatementOverlap.Run> runs = new ArrayList<>();
            for (int i = 0; i < others.size(); i++) {
                ApplicationStore.Application b = others.get(i);
                if (!candidate[i] || b.id().equals(a.id())) {
                    continue;
                }
                StatementOverlap.Result result = cache.computeIfAbsent(a.id() + "|" + b.id(), key ->
                        StatementOverlap.compare(words, StatementOverlap.words(tokensById.get(b.id()))));
                if (result.flagsStatement()) {
                    findings.add(new Finding(b.id(), b.fullName().isBlank() ? b.username() : b.fullName(),
                            b.createdAt().compareTo(a.createdAt()) < 0 || (b.createdAt().equals(a.createdAt())
                                    && b.id().compareTo(a.id()) < 0),
                            result.percent(), result.copiedWords(), result.longestRun()));
                    runs.addAll(result.runs());
                }
            }
            SearchDocument page = corpus.document(a.programId());
            if (page != null) {
                String pageKey = a.programId() + "|" + page.text().length();
                PageWords pageWords = pages.computeIfAbsent(pageKey, k -> {
                    List<String> all = StatementOverlap.words(StatementOverlap.tokens(page.text()));
                    return new PageWords(all, new java.util.HashSet<>(shingles(all)));
                });
                if (sharesAny(own, pageWords.shingles())) {
                    StatementOverlap.Result result = cache.computeIfAbsent(a.id() + "|page|" + pageKey, k ->
                            StatementOverlap.compare(words, pageWords.words()));
                    if (result.flagsPage()) {
                        findings.add(new Finding("", "the program page", true,
                                (int) Math.round(100.0 * result.copiedWords() / words.size()), result.copiedWords(),
                                result.longestRun()));
                        runs.addAll(result.runs());
                    }
                }
            }
            if (!findings.isEmpty()) {
                out.put(a.id(), new Report(findings, StatementOverlap.highlights(tokens, runs)));
            }
        }
        return out;
    }

    /** Every run of {@link StatementOverlap#MIN_RUN} consecutive words, joined by spaces. */
    static List<String> shingles(List<String> words) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i + StatementOverlap.MIN_RUN <= words.size(); i++) {
            out.add(String.join(" ", words.subList(i, i + StatementOverlap.MIN_RUN)));
        }
        return out;
    }

    private static boolean sharesAny(List<String> mine, java.util.Set<String> theirs) {
        for (String shingle : mine) {
            if (theirs.contains(shingle)) {
                return true;
            }
        }
        return false;
    }
}
