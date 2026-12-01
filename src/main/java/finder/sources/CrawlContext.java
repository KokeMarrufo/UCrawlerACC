package finder.sources;

import finder.crawl.PageFetcher;
import finder.crawl.WebCrawler;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Everything a crawl run needs, passed in rather than read from globals so tests can point a
 * source at a temporary directory and a fake fetcher.
 *
 * @param dataDir     folder holding the catalog CSVs
 * @param pagesDir    folder holding page snapshots, one subfolder per university
 * @param fetcher     HTTP fetcher (or a fake)
 * @param discover    true to look for new programs on the listing page first
 * @param maxPages    upper bound on pages fetched per phase
 * @param delayMillis politeness delay between requests
 * @param cancelled   set to true to stop a running crawl
 * @param log         progress lines (console for the CLI, the status panel for the portal)
 * @param fetchedPages program pages already downloaded during discovery, keyed by normalized URL,
 *                     so the page refresh saves them instead of downloading them a second time
 */
public record CrawlContext(
        Path dataDir,
        Path pagesDir,
        PageFetcher fetcher,
        boolean discover,
        int maxPages,
        long delayMillis,
        AtomicBoolean cancelled,
        Consumer<String> log,
        Map<String, FetchedPage> fetchedPages) {

    public CrawlContext {
        maxPages = Math.max(1, maxPages);
        delayMillis = Math.max(0, delayMillis);
        cancelled = cancelled == null ? new AtomicBoolean(false) : cancelled;
        log = log == null ? line -> { } : log;
        fetchedPages = fetchedPages == null ? new ConcurrentHashMap<>() : fetchedPages;
    }

    public CrawlContext(Path dataDir, Path pagesDir, PageFetcher fetcher, boolean discover, int maxPages,
                        long delayMillis, AtomicBoolean cancelled, Consumer<String> log) {
        this(dataDir, pagesDir, fetcher, discover, maxPages, delayMillis, cancelled, log, null);
    }

    /** Keeps a page fetched during discovery, under the URL that was requested. */
    public void remember(String requestedUrl, String finalUrl, String html) {
        String key = WebCrawler.normalize(requestedUrl);
        if (key != null && html != null && !html.isEmpty()) {
            fetchedPages.put(key, new FetchedPage(finalUrl == null ? requestedUrl : finalUrl, html));
        }
    }

    /** The page fetched for this URL during this run, or null. */
    public FetchedPage fetchedPage(String url) {
        String key = WebCrawler.normalize(url);
        return key == null ? null : fetchedPages.get(key);
    }

    /** A page downloaded during discovery: where it ended up after redirects, and its HTML. */
    public record FetchedPage(String finalUrl, String html) {}
}
