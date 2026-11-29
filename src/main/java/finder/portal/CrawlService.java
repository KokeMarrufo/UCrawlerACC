package finder.portal;

import finder.crawl.CrawlReport;
import finder.crawl.PageFetcher;
import finder.sources.CrawlContext;
import finder.sources.CrawlPipeline;
import finder.sources.CrawlStatusStore;
import finder.sources.UniversitySource;
import finder.universities.Corpus;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * Runs a crawl from the advisor panel without blocking the web server.
 *
 * <p>Only one crawl runs at a time (a compare-and-set on {@link #running}); a second request is
 * refused rather than queued. The crawl writes new snapshots next to the old ones, then the
 * corpus is rebuilt and swapped into the search service in one step. If anything fails, the
 * portal keeps serving the previous corpus.
 */
public final class CrawlService {
    private static final int LOG_LINES = 40;

    private final Path dataDir;
    private final Path pagesDir;
    private final Supplier<PageFetcher> fetchers;
    private final long delayMillis;
    private final int maxPages;
    private final SearchService search;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final Deque<String> log = new ArrayDeque<>();
    private volatile String current = "";
    private volatile Instant startedAt;
    private volatile Instant finishedAt;
    private volatile String lastResult = "";

    public CrawlService(Path dataDir, Path pagesDir, Supplier<PageFetcher> fetchers, long delayMillis, int maxPages,
                        SearchService search) {
        this.dataDir = dataDir;
        this.pagesDir = pagesDir;
        this.fetchers = fetchers;
        this.delayMillis = delayMillis;
        this.maxPages = maxPages;
        this.search = search;
    }

    /** Starts a crawl in the background. Returns false when one is already running. */
    public boolean start(List<UniversitySource> sources, boolean discover) {
        if (sources == null || sources.isEmpty() || !running.compareAndSet(false, true)) {
            return false;
        }
        cancelled.set(false);
        synchronized (log) {
            log.clear();
        }
        startedAt = Instant.now();
        finishedAt = null;
        lastResult = "";
        Thread worker = new Thread(() -> run(List.copyOf(sources), discover), "portal-crawl");
        worker.setDaemon(true);
        worker.start();
        return true;
    }

    public void cancel() {
        cancelled.set(true);
    }

    public boolean running() {
        return running.get();
    }

    private void run(List<UniversitySource> sources, boolean discover) {
        List<String> summaries = new ArrayList<>();
        try {
            CrawlContext context = new CrawlContext(dataDir, pagesDir, fetchers.get(), discover, maxPages,
                    delayMillis, cancelled, this::append);
            for (UniversitySource source : sources) {
                if (cancelled.get()) {
                    break;
                }
                current = source.name();
                append("Crawling " + source.name() + " (" + source.crawlerDescription() + ")");
                CrawlReport report = CrawlPipeline.run(source, context);
                CrawlStatusStore.record(dataDir, source.id(), report);
                summaries.add(report.summary());
                report.failures().stream().limit(5)
                        .forEach(failure -> append("  failed " + failure.url() + ": " + failure.reason()));
            }
            current = "Rebuilding the index";
            append("Rebuilding the index and dictionaries…");
            Corpus corpus = Corpus.load(dataDir, pagesDir);
            search.swap(corpus);
            append("Index rebuilt: " + corpus.documents().size() + " programs, " + corpus.savedPageCount()
                    + " parsed pages, " + corpus.index().termCount() + " distinct words.");
            lastResult = (cancelled.get() ? "Cancelled. " : "Finished. ") + String.join(" | ", summaries);
        } catch (RuntimeException ex) {
            lastResult = "The crawl stopped with an error; the previous data is still being served.";
            append(lastResult + " (" + ex.getClass().getSimpleName() + ")");
            ex.printStackTrace();
        } finally {
            current = "";
            finishedAt = Instant.now();
            running.set(false);
        }
    }

    private void append(String line) {
        synchronized (log) {
            log.addLast(line);
            while (log.size() > LOG_LINES) {
                log.removeFirst();
            }
        }
    }

    public Status status() {
        List<String> lines;
        synchronized (log) {
            lines = List.copyOf(log);
        }
        return new Status(running.get(), current, startedAt, finishedAt, lastResult, lines);
    }

    public record Status(boolean running, String current, Instant startedAt, Instant finishedAt, String lastResult,
                         List<String> log) {}
}
