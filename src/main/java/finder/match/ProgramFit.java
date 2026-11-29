package finder.match;

import finder.AppConfig;
import finder.crawl.Program;
import finder.rank.MergeSort;
import finder.regex.FieldValidator;
import finder.text.SpellChecker;
import finder.text.Tokens;
import finder.universities.Corpus;
import finder.universities.ProgramProfile;
import finder.universities.ProgramProfile.Delivery;
import finder.universities.ProgramProfile.Format;
import finder.universities.ProgramProfile.Level;
import finder.universities.SearchDocument;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "Fits my budget": compares programs across every university against what an alumnus says they
 * need: interests, a tuition budget, residency, delivery mode, course or thesis, level, and
 * whether applications must still be open.
 *
 * <p>Hard requirements remove a program only when the program is <em>known</em> to break them
 * (over budget, online-only when in person was asked, deadline passed). Unknown values never
 * remove a program; they score a neutral 0.5 and are flagged on the card, because catalogs from
 * different universities publish different columns.
 *
 * <pre>
 * fit = 0.45·interest + 0.30·cost + 0.15·deadline + 0.10·admission   (interest weight dropped and
 *                                                                    the rest renormalised when no
 *                                                                    interests are given)
 * interest  = 0.4·(occurrences / best occurrences) + 0.3·(1 if the words appear as a phrase)
 *           + 0.3·(1 if the program name contains the words together, else half the share of
 *             the words found in the name)
 *             (when some programs mention every interest word, only those are kept)
 * cost      = (maxTuition − tuition) / (maxTuition − minTuition) over the candidates
 * deadline  = 1 open, 0.5 not published, 0 passed
 * admission = (rate − minRate) / (maxRate − minRate), rate = offers / applications
 * </pre>
 * The picks are ordered by {@link MergeSort} (stable), and a per-university comparison
 * summarises the best match, cheapest tuition and earliest open deadline at each school. The
 * portal applies these filters and scores to the programs a search matched ({@link #evaluate}),
 * inside the search results; there is no separate page for it.
 */
public final class ProgramFit {
    private static final java.time.format.DateTimeFormatter DAY =
            java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", java.util.Locale.ENGLISH);

    public static final double W_INTEREST = 0.45;
    public static final double W_COST = 0.30;
    public static final double W_DEADLINE = 0.15;
    public static final double W_ADMISSION = 0.10;
    public static final int DEFAULT_LIMIT = 12;

    private ProgramFit() {}

    public record Request(
            String interests,
            Double maxTuition,
            boolean international,
            Delivery delivery,
            Format format,
            Level level,
            boolean openOnly,
            String universityId,
            int limit) {

        public static Request any() {
            return new Request("", null, false, null, null, null, false, "", DEFAULT_LIMIT);
        }

        /** True when at least one hard filter (budget, level, format, delivery, open deadline) is set. */
        public boolean filters() {
            return maxTuition != null || delivery != null || format != null || level != null || openOnly;
        }
    }

    public record Parsed(Request request, Map<String, String> errors) {
        public boolean ok() {
            return errors.isEmpty();
        }
    }

    /** Reads the fit form. Field errors use the same regex validators as the other forms. */
    public static Parsed parse(Map<String, String> form, LocalDate today) {
        Map<String, String> errors = new LinkedHashMap<>();
        String interests = form.getOrDefault("interests", "").trim();
        if (interests.length() > 120) {
            errors.put("interests", "Keep interests under 120 characters.");
        }
        String budget = form.getOrDefault("maxTuition", "").trim();
        String budgetError = FieldValidator.checkField("maxTuition", budget, today);
        if (!budgetError.isEmpty()) {
            errors.put("maxTuition", budgetError);
        }
        Double maxTuition = budget.isEmpty() || !budgetError.isEmpty() ? null : FieldValidator.parseMoneyInput(budget);
        boolean international = "international".equals(form.get("residency"));
        Delivery delivery = switch (form.getOrDefault("delivery", "any")) {
            case "in_person" -> Delivery.IN_PERSON;
            case "online" -> Delivery.ONLINE;
            case "hybrid" -> Delivery.HYBRID;
            default -> null;
        };
        Format format = switch (form.getOrDefault("format", "any")) {
            case "course" -> Format.COURSE;
            case "thesis" -> Format.THESIS;
            default -> null;
        };
        Level level = switch (form.getOrDefault("level", "any")) {
            case "master" -> Level.MASTER;
            case "doctoral" -> Level.DOCTORAL;
            case "certificate" -> Level.CERTIFICATE;
            default -> null;
        };
        boolean openOnly = "on".equals(form.get("openOnly")) || "true".equals(form.get("openOnly"));
        String university = form.getOrDefault("uni", "").trim();
        return new Parsed(new Request(interests, maxTuition, international, delivery, format, level, openOnly,
                university, DEFAULT_LIMIT), errors);
    }

    public record Pick(
            Program program,
            SearchDocument document,
            ProgramProfile profile,
            double score,
            double interest,
            double cost,
            double deadlineScore,
            double admission,
            int interestHits,
            Double tuition,
            ProgramProfile.Deadline deadline,
            List<String> reasons,
            List<String> flags) {}

    public record UniversitySummary(
            String universityId,
            String name,
            int matches,
            Pick best,
            Double lowestTuition,
            LocalDate earliestOpenDeadline,
            boolean partial) {}

    public record Result(
            List<Pick> picks,
            int matched,
            int considered,
            Map<String, Integer> excluded,
            List<UniversitySummary> comparison,
            List<String> interestTerms,
            SpellChecker.Correction correction) {}

    public static Result recommend(Corpus corpus, SpellChecker spellChecker, Request request, LocalDate today) {
        Request req = request == null ? Request.any() : request;
        LocalDate now = today == null ? AppConfig.today() : today;

        List<String> terms = Tokens.queryTerms(req.interests());
        SpellChecker.Correction correction = spellChecker == null ? null : spellChecker.correct(terms);
        if (correction != null) {
            terms = Tokens.queryTerms(correction.query());
        }
        List<String> meaningful = new ArrayList<>();
        for (String term : terms) {
            if (!Tokens.isStopword(term)) {
                meaningful.add(term);
            }
        }
        List<Program> pool = new ArrayList<>();
        for (Program program : corpus.programs()) {
            if (req.universityId().isBlank() || req.universityId().equals(program.getUniversityId())) {
                pool.add(program);
            }
        }
        Evaluation evaluation = evaluate(corpus, pool, meaningful, req, now, true);
        List<Pick> ordered = evaluation.picks();
        List<UniversitySummary> comparison = compare(corpus, ordered);
        int limit = req.limit() <= 0 ? DEFAULT_LIMIT : req.limit();
        List<Pick> shown = ordered.size() > limit ? List.copyOf(ordered.subList(0, limit)) : ordered;
        return new Result(shown, ordered.size(), evaluation.considered(), evaluation.excluded(), comparison, meaningful,
                correction);
    }

    /** Every program that passed the filters, best fit first, and how many were left out and why. */
    public record Evaluation(List<Pick> picks, int considered, Map<String, Integer> excluded) {}

    /**
     * The fit filters and score over a given pool of programs, e.g. the pages a search matched.
     * {@code interestTerms} are the (already corrected, stopword-free) words the alumnus cares about;
     * with {@code requireEveryInterestWord}, when some programs mention every word only those are kept.
     * Cost is O(P·T) index lookups for P programs and T words, plus O(P log P) for the MergeSort.
     */
    public static Evaluation evaluate(Corpus corpus, List<Program> pool, List<String> interestTerms, Request request,
                                      LocalDate today, boolean requireEveryInterestWord) {
        Request req = request == null ? Request.any() : request;
        LocalDate now = today == null ? AppConfig.today() : today;
        List<String> meaningful = interestTerms == null ? List.of() : interestTerms;
        Map<String, Integer> excluded = new LinkedHashMap<>();
        List<Candidate> candidates = new ArrayList<>();
        int considered = 0;
        for (Program program : pool) {
            considered++;
            ProgramProfile profile = corpus.profile(program.getId());
            if (profile == null) {
                continue;
            }
            if (req.level() != null && profile.level() != req.level()) {
                excluded.merge("different level", 1, Integer::sum);
                continue;
            }
            if (req.format() != null && profile.format() != Format.UNKNOWN && !profile.format().satisfies(req.format())) {
                excluded.merge(req.format() == Format.COURSE ? "thesis only" : "course-based only", 1, Integer::sum);
                continue;
            }
            if (req.delivery() != null && !deliveryFits(profile.delivery(), req.delivery())) {
                excluded.merge("different delivery mode", 1, Integer::sum);
                continue;
            }
            Double tuition = profile.tuition(req.international());
            if (req.maxTuition() != null && tuition != null && tuition > req.maxTuition()) {
                excluded.merge("over budget", 1, Integer::sum);
                continue;
            }
            ProgramProfile.Deadline deadline = profile.deadline(req.international(), now);
            if (req.openOnly() && deadline != null && !deadline.open()) {
                excluded.merge("deadline passed", 1, Integer::sum);
                continue;
            }
            int hits = 0;
            int found = 0;
            for (String term : meaningful) {
                int count = corpus.index().frequency(term, program.getId());
                if (count > 0) {
                    found++;
                    hits += count;
                }
            }
            if (!meaningful.isEmpty() && found == 0) {
                excluded.merge("no interest match", 1, Integer::sum);
                continue;
            }
            List<String> nameWords = Tokens.words(program.getName());
            int inName = 0;
            for (String term : meaningful) {
                if (nameWords.contains(term)) {
                    inName++;
                }
            }
            double nameScore = meaningful.isEmpty() ? 0
                    : (" " + String.join(" ", nameWords) + " ").contains(" " + String.join(" ", meaningful) + " ")
                    ? 1.0 : 0.5 * inName / meaningful.size();
            candidates.add(new Candidate(program, profile, tuition, deadline, hits,
                    meaningful.isEmpty() ? 0 : (double) found / meaningful.size(),
                    corpus.index().phraseCount(meaningful, program.getId()) > 0, nameScore));
        }
        if (requireEveryInterestWord && meaningful.size() > 1 && candidates.stream().anyMatch(c -> c.coverage() == 1.0)) {
            int before = candidates.size();
            candidates.removeIf(c -> c.coverage() < 1.0);
            excluded.merge("only some interest words", before - candidates.size(), Integer::sum);
        }

        double minCost = Double.MAX_VALUE;
        double maxCost = -1;
        double minRate = Double.MAX_VALUE;
        double maxRate = -1;
        int maxHits = 0;
        for (Candidate candidate : candidates) {
            if (candidate.tuition() != null) {
                minCost = Math.min(minCost, candidate.tuition());
                maxCost = Math.max(maxCost, candidate.tuition());
            }
            Double rate = candidate.profile().offerRate();
            if (rate != null) {
                minRate = Math.min(minRate, rate);
                maxRate = Math.max(maxRate, rate);
            }
            maxHits = Math.max(maxHits, candidate.hits());
        }

        boolean useInterest = !meaningful.isEmpty();
        double weightSum = (useInterest ? W_INTEREST : 0) + W_COST + W_DEADLINE + W_ADMISSION;
        List<Pick> picks = new ArrayList<>();
        for (Candidate candidate : candidates) {
            List<String> reasons = new ArrayList<>();
            List<String> flags = new ArrayList<>();
            double interest = 0;
            if (useInterest) {
                interest = 0.4 * (maxHits == 0 ? 0 : (double) candidate.hits() / maxHits)
                        + 0.3 * (candidate.phrase() ? 1 : 0) + 0.3 * candidate.inName();
                reasons.add(String.format(Locale.US, "Mentions your interests %d× on its page%s", candidate.hits(),
                        candidate.inName() == 1.0 ? ", and in its name" : candidate.phrase() ? ", including as a phrase" : ""));
            }
            double cost;
            if (candidate.tuition() == null) {
                cost = 0.5;
                flags.add("Tuition not published");
            } else {
                cost = maxCost > minCost ? (maxCost - candidate.tuition()) / (maxCost - minCost) : 1.0;
                reasons.add((req.international() ? "International" : "Domestic") + " tuition "
                        + money(candidate.tuition()) + "/yr"
                        + (req.maxTuition() == null ? "" : " (within " + money(req.maxTuition()) + ")"));
            }
            double deadlineScore;
            if (candidate.deadline() == null) {
                deadlineScore = 0.5;
                flags.add("Deadline not published");
            } else if (candidate.deadline().open()) {
                deadlineScore = 1.0;
                long days = ChronoUnit.DAYS.between(now, candidate.deadline().date());
                reasons.add("Apply by " + DAY.format(candidate.deadline().date()) + " (" + days + " days left, "
                        + candidate.deadline().source() + ")");
            } else {
                deadlineScore = 0;
                flags.add("Deadline " + DAY.format(candidate.deadline().date()) + " has passed");
            }
            Double rate = candidate.profile().offerRate();
            double admission;
            if (rate == null) {
                admission = 0.5;
            } else {
                admission = maxRate > minRate ? (rate - minRate) / (maxRate - minRate) : 1.0;
                reasons.add(String.format(Locale.US, "%.0f%% of applicants received offers", rate * 100));
            }
            if (candidate.profile().delivery() == Delivery.UNKNOWN && req.delivery() != null) {
                flags.add("Delivery mode not published");
            }
            if (candidate.profile().format() == Format.UNKNOWN && req.format() != null) {
                flags.add("Course/thesis format not published");
            }
            double score = ((useInterest ? W_INTEREST * interest : 0) + W_COST * cost
                    + W_DEADLINE * deadlineScore + W_ADMISSION * admission) / weightSum;
            picks.add(new Pick(candidate.program(), corpus.document(candidate.program().getId()), candidate.profile(),
                    score, interest, cost, deadlineScore, admission, candidate.hits(), candidate.tuition(), candidate.deadline(),
                    List.copyOf(reasons), List.copyOf(flags)));
        }

        List<Pick> ordered = MergeSort.sort(picks, Comparator.comparingDouble(Pick::score).reversed()
                .thenComparing(Comparator.comparingInt(Pick::interestHits).reversed())
                .thenComparing(pick -> pick.program().getName()));
        return new Evaluation(ordered, considered, excluded);
    }

    static boolean deliveryFits(Delivery offered, Delivery wanted) {
        if (wanted == null || offered == Delivery.UNKNOWN) {
            return true;
        }
        if (offered == Delivery.HYBRID) {
            return true;
        }
        return offered == wanted;
    }

    /** Per university: how many picks, the best one, the lowest tuition and the earliest open deadline. */
    public static List<UniversitySummary> compare(Corpus corpus, List<Pick> ordered) {
        return compare(corpus, ordered, pick -> true);
    }

    /**
     * As {@link #compare(Corpus, List)}, but only a pick that {@code complete} accepts (one that
     * mentions every search word, or the phrase) can be a university's best fit. When none does, the
     * best partial pick is returned with {@code partial} set, so the page can say so instead of
     * calling a program that never mentions "machine" the best fit for "machine learning".
     */
    public static List<UniversitySummary> compare(Corpus corpus, List<Pick> ordered, java.util.function.Predicate<Pick> complete) {
        Map<String, List<Pick>> byUniversity = new LinkedHashMap<>();
        corpus.universities().forEach(source -> byUniversity.put(source.id(), new ArrayList<>()));
        for (Pick pick : ordered) {
            byUniversity.computeIfAbsent(pick.program().getUniversityId(), key -> new ArrayList<>()).add(pick);
        }
        List<UniversitySummary> out = new ArrayList<>();
        byUniversity.forEach((id, picks) -> {
            Double lowest = null;
            LocalDate earliest = null;
            for (Pick pick : picks) {
                if (pick.tuition() != null && (lowest == null || pick.tuition() < lowest)) {
                    lowest = pick.tuition();
                }
                if (pick.deadline() != null && pick.deadline().open()
                        && (earliest == null || pick.deadline().date().isBefore(earliest))) {
                    earliest = pick.deadline().date();
                }
            }
            Pick best = null;
            for (Pick pick : picks) {
                if (complete.test(pick)) {
                    best = pick;
                    break;
                }
            }
            boolean partial = best == null && !picks.isEmpty();
            out.add(new UniversitySummary(id, corpus.universityName(id), picks.size(),
                    partial ? picks.get(0) : best, lowest, earliest, partial));
        });
        return MergeSort.sort(out, Comparator.comparingInt(UniversitySummary::matches).reversed());
    }

    public static String money(double amount) {
        return String.format(Locale.US, "$%,.0f", amount);
    }

    private record Candidate(Program program, ProgramProfile profile, Double tuition,
                             ProgramProfile.Deadline deadline, int hits, double coverage, boolean phrase,
                             double inName) {}
}
