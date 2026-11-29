package finder.crawl;

import finder.text.HtmlParser;

import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Breadth-first web crawler shared by the HTTP university adapters.
 *
 * <p>The frontier is an {@link ArrayDeque} used as a FIFO queue and the visited set is a
 * {@link HashSet} of normalized URLs, so every page is fetched at most once and pages closer
 * to the seed are fetched first. The crawl stays on the seed hosts, follows only links that
 * match {@link Config#follow()}, stops at {@link Config#maxDepth()} and {@link Config#maxPages()},
 * waits {@link Config#delayMillis()} (or the host's longer robots.txt Crawl-delay) between requests,
 * never queues a URL that the host's robots.txt disallows, and can be cancelled.
 * A page that fails is recorded in the {@link CrawlReport} and the crawl continues.
 */
public final class WebCrawler {
    private final PageFetcher fetcher;

    public WebCrawler(PageFetcher fetcher) {
        if (fetcher == null) {
            throw new IllegalArgumentException("A page fetcher is required");
        }
        this.fetcher = fetcher;
    }

    public CrawlReport crawl(Config config, Consumer<CrawledPage> visitor) {
        CrawlReport report = new CrawlReport(config.label());
        Set<String> hosts = new HashSet<>();
        Deque<Frontier> queue = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        for (String seed : config.seeds()) {
            String normalized = normalize(seed);
            if (normalized == null) {
                report.failure(seed, "malformed seed URL");
                continue;
            }
            hosts.add(host(normalized));
            try {
                if (visited.add(normalized) && robotsAllow(normalized, report)) {
                    queue.addLast(new Frontier(normalized, 0));
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                report.note("Interrupted.");
                report.finish(visited.size());
                return report;
            }
        }
        boolean first = true;
        while (!queue.isEmpty()) {
            if (config.cancelled() != null && config.cancelled().get()) {
                report.note("Cancelled.");
                break;
            }
            if (report.fetched() >= config.maxPages()) {
                report.note("Stopped at the page limit of " + config.maxPages() + ".");
                break;
            }
            Frontier next = queue.removeFirst();
            try {
                long delay = Math.max(config.delayMillis(), fetcher.robots(next.url()).crawlDelayMillis());
                if (!first && delay > 0) {
                    Thread.sleep(delay);
                }
                first = false;
                PageFetcher.FetchResult result = fetcher.fetch(next.url());
                if (result == null || !result.ok()) {
                    report.failure(next.url(), result == null ? "no response" : result.error());
                    continue;
                }
                report.fetched(result.attempts());
                List<String> links = HtmlParser.links(result.body(), result.finalUrl());
                CrawledPage page = new CrawledPage(next.url(), result.finalUrl(), next.depth(), result.body(), links);
                try {
                    visitor.accept(page);
                } catch (RuntimeException ex) {
                    report.failure(next.url(), "could not process page: " + ex.getMessage());
                }
                if (next.depth() >= config.maxDepth()) {
                    continue;
                }
                for (String link : links) {
                    String normalized = normalize(link);
                    if (normalized == null || !hosts.contains(host(normalized))) {
                        continue;
                    }
                    if (config.follow() != null && !config.follow().matcher(normalized).find()) {
                        continue;
                    }
                    if (config.skip() != null && config.skip().matcher(normalized).find()) {
                        continue;
                    }
                    if (visited.add(normalized) && robotsAllow(normalized, report)) {
                        queue.addLast(new Frontier(normalized, next.depth() + 1));
                    }
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                report.note("Interrupted.");
                break;
            }
        }
        report.finish(visited.size());
        return report;
    }

    private boolean robotsAllow(String url, CrawlReport report) throws InterruptedException {
        RobotsTxt robots = fetcher.robots(url);
        if (robots.allows(url)) {
            return true;
        }
        report.blockedByRobots(url);
        if (robots.blockedReason() != null && report.robotsBlocked() == 1) {
            report.note(host(url) + ": " + robots.blockedReason() + ", so nothing there is fetched.");
        }
        return false;
    }

    /** Lowercases scheme and host, drops fragments and a trailing slash, so one page has one key. */
    public static String normalize(String url) {
        if (url == null || url.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(url.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) {
                return null;
            }
            String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
            if (path.length() > 1 && path.endsWith("/")) {
                path = path.substring(0, path.length() - 1);
            }
            String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
            String port = uri.getPort() < 0 ? "" : ":" + uri.getPort();
            return scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + port + path + query;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String host(String normalizedUrl) {
        String host = URI.create(normalizedUrl).getHost();
        return host.startsWith("www.") ? host.substring(4) : host;
    }

    private record Frontier(String url, int depth) {}

    public record CrawledPage(String requestedUrl, String finalUrl, int depth, String html, List<String> links) {}

    /**
     * What to crawl. {@code follow} limits which discovered links enter the queue; {@code skip}
     * removes links that match the follow pattern but are not program pages.
     */
    public record Config(
            String label,
            List<String> seeds,
            Pattern follow,
            Pattern skip,
            int maxDepth,
            int maxPages,
            long delayMillis,
            AtomicBoolean cancelled) {

        public Config {
            seeds = seeds == null ? List.of() : List.copyOf(new ArrayList<>(seeds));
            maxDepth = Math.max(0, maxDepth);
            maxPages = Math.max(1, maxPages);
            delayMillis = Math.max(0, delayMillis);
        }
    }
}
