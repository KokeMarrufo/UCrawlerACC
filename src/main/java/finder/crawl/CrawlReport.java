package finder.crawl;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Counts and failures from one crawl run. Thread-confined while running; read-only after {@link #finish}. */
public final class CrawlReport {
    private final String label;
    private final Instant started = Instant.now();
    private Instant finished;
    private int fetched;
    private int retries;
    private int seen;
    private int programs;
    private int pagesSaved;
    private int robotsBlocked;
    private final List<Failure> failures = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    /** How the run found and fetched pages: {@link #METHOD_HTTP} unless an adapter says otherwise. */
    private String method = METHOD_HTTP;

    public static final String METHOD_HTTP = "http";
    public static final String METHOD_SELENIUM = "selenium";
    public static final String METHOD_HTTP_FALLBACK = "http-fallback";

    public CrawlReport(String label) {
        this.label = label == null ? "" : label;
    }

    public void fetched(int attempts) {
        fetched++;
        retries += Math.max(0, attempts - 1);
    }

    public void failure(String url, String reason) {
        failures.add(new Failure(url == null ? "" : url, reason == null ? "failed" : reason));
    }

    /** A URL left out because the host's robots.txt disallows it. Not a failure. */
    public void blockedByRobots(String url) {
        robotsBlocked++;
    }

    public void note(String note) {
        if (note != null && !note.isBlank()) {
            notes.add(note);
        }
    }

    public void method(String how) {
        if (how != null && !how.isBlank()) {
            method = how;
        }
    }

    public String method() { return method; }

    /** A method code as words for the advisor desk; empty or unknown codes say "not recorded". */
    public static String describeMethod(String method) {
        return switch (method == null ? "" : method) {
            case METHOD_SELENIUM -> "Selenium (Chrome, faculty and degree filters)";
            case METHOD_HTTP_FALLBACK -> "HTTP listing crawl (Selenium unavailable)";
            case METHOD_HTTP -> "HTTP crawl";
            default -> "not recorded";
        };
    }

    public void programs(int count) {
        programs = count;
    }

    public void pageSaved() {
        pagesSaved++;
    }

    void finish(int seenUrls) {
        seen = seenUrls;
        finished = Instant.now();
    }

    public void finish() {
        if (finished == null) {
            finished = Instant.now();
        }
    }

    /** Folds a sub-crawl (for example the page refresh after discovery) into this report. */
    public void absorb(CrawlReport other) {
        fetched += other.fetched;
        retries += other.retries;
        seen += other.seen;
        robotsBlocked += other.robotsBlocked;
        failures.addAll(other.failures);
        notes.addAll(other.notes);
    }

    public String label() { return label; }
    public int fetched() { return fetched; }
    public int retries() { return retries; }
    public int seen() { return seen; }
    public int programs() { return programs; }
    public int pagesSaved() { return pagesSaved; }
    public int robotsBlocked() { return robotsBlocked; }
    public List<Failure> failures() { return List.copyOf(failures); }
    public List<String> notes() { return List.copyOf(notes); }
    public Instant started() { return started; }

    public Duration elapsed() {
        return Duration.between(started, finished == null ? Instant.now() : finished);
    }

    public String summary() {
        return String.format(java.util.Locale.US, "%s: %s fetched, %d saved, %s, %s, %s, %.1fs%s",
                label, count(fetched, "page", "pages"), pagesSaved, count(programs, "program", "programs"),
                count(failures.size(), "failure", "failures"), count(retries, "retry", "retries"),
                elapsed().toMillis() / 1000.0, robotsBlocked == 0 ? "" : ", " + robotsBlocked + " skipped by robots.txt");
    }

    /** "1 page", "3 pages". */
    public static String count(int n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }

    public record Failure(String url, String reason) {}
}
