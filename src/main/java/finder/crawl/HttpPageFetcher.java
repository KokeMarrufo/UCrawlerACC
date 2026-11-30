package finder.crawl;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/**
 * JDK {@link HttpClient} fetcher used by every HTTP crawler adapter.
 *
 * <ul>
 *   <li>Connect and request timeouts, so a hung server cannot stall the crawl.</li>
 *   <li>Retries with exponential backoff on network errors, timeouts, 429 and 5xx.
 *       Other 4xx responses are final: retrying a 404 never helps.</li>
 *   <li>Redirects are followed here, at most five, and only a 2xx answer is a page, so a
 *       "301 Moved Permanently" body is never saved as program text.</li>
 *   <li>Only HTML is accepted, and bodies are capped, so a PDF or a huge file is skipped.</li>
 *   <li>Each host's robots.txt is fetched once ({@link RobotsCache}) and the crawlers ask
 *       {@link #robots} before queueing or fetching a URL.</li>
 * </ul>
 */
public final class HttpPageFetcher implements PageFetcher {
    /**
     * Names the crawler and where to read about it. The "Mozilla/5.0 (compatible; …)" wrapper is the
     * usual bot format; the University of Alberta's firewall answers 403 to agent strings without it.
     * Override with {@code -Dfinder.userAgent=...}.
     */
    public static final String DEFAULT_USER_AGENT = "Mozilla/5.0 (compatible; " + RobotsTxt.PRODUCT_TOKEN
            + "/1.0; +https://github.com/KokeMarrufo/UCrawlerACC)";
    private static final int MAX_BYTES = 4_000_000;
    private static final int MAX_REDIRECTS = 5;

    private final HttpClient client;
    private final Duration requestTimeout;
    private final int maxAttempts;
    private final long backoffMillis;
    private final RobotsCache robots = new RobotsCache(url -> fetch(url, true));

    public HttpPageFetcher() {
        this(Duration.ofSeconds(10), Duration.ofSeconds(25), 3, 800);
    }

    public HttpPageFetcher(Duration connectTimeout, Duration requestTimeout, int maxAttempts, long backoffMillis) {
        this.client = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.requestTimeout = requestTimeout;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.backoffMillis = Math.max(0, backoffMillis);
    }

    @Override
    public FetchResult fetch(String url) throws InterruptedException {
        return fetch(url, false);
    }

    @Override
    public RobotsTxt robots(String url) throws InterruptedException {
        return robots.forUrl(url);
    }

    public static String userAgent() {
        return System.getProperty("finder.userAgent", DEFAULT_USER_AGENT);
    }

    private FetchResult fetch(String url, boolean plainText) throws InterruptedException {
        URI uri;
        try {
            uri = URI.create(url);
            if (uri.getHost() == null) {
                return FetchResult.failed(url, 0, "URL has no host", 0);
            }
        } catch (IllegalArgumentException | NullPointerException ex) {
            return FetchResult.failed(url, 0, "malformed URL", 0);
        }
        String lastError = "failed";
        int lastStatus = 0;
        int redirects = 0;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            if (attempt > 1) {
                Thread.sleep(backoffMillis * (1L << (attempt - 2)));
            }
            try {
                HttpRequest request = HttpRequest.newBuilder(uri)
                        .timeout(requestTimeout)
                        .header("User-Agent", userAgent())
                        .header("Accept", plainText ? "text/plain,*/*;q=0.5"
                                : "text/html,application/xhtml+xml;q=0.9,*/*;q=0.5")
                        .header("Accept-Language", "en-CA,en;q=0.9")
                        .GET()
                        .build();
                HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
                lastStatus = response.statusCode();
                try (InputStream body = response.body()) {
                    if (lastStatus == 429 || lastStatus >= 500) {
                        lastError = "HTTP " + lastStatus;
                        continue;
                    }
                    if (lastStatus >= 300 && lastStatus < 400) {
                        URI next = redirectTarget(uri, response.headers().firstValue("Location").orElse(""));
                        if (next == null) {
                            return FetchResult.failed(url, lastStatus, "HTTP " + lastStatus + " without a usable Location", attempt);
                        }
                        if (++redirects > MAX_REDIRECTS) {
                            return FetchResult.failed(url, lastStatus, "more than " + MAX_REDIRECTS + " redirects", attempt);
                        }
                        uri = next;
                        attempt--;
                        continue;
                    }
                    if (lastStatus < 200 || lastStatus >= 300) {
                        return FetchResult.failed(url, lastStatus, "HTTP " + lastStatus, attempt);
                    }
                    String type = response.headers().firstValue("Content-Type").orElse("text/html").toLowerCase(Locale.ROOT);
                    if (!type.contains("html") && !(plainText && type.startsWith("text/"))) {
                        return FetchResult.failed(url, lastStatus, "not an HTML page (" + type + ")", attempt);
                    }
                    byte[] bytes = body.readNBytes(MAX_BYTES + 1);
                    if (bytes.length > MAX_BYTES) {
                        return FetchResult.failed(url, lastStatus, "page is larger than " + MAX_BYTES + " bytes", attempt);
                    }
                    return FetchResult.ok(url, response.uri().toString(), lastStatus,
                            new String(bytes, StandardCharsets.UTF_8), attempt);
                }
            } catch (HttpTimeoutException ex) {
                lastError = "timed out";
            } catch (IOException ex) {
                lastError = "network error: " + (ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
            } catch (IllegalArgumentException ex) {
                return FetchResult.failed(url, 0, "malformed URL", attempt);
            }
        }
        return FetchResult.failed(url, lastStatus, lastError + " after " + maxAttempts + " attempt(s)", maxAttempts);
    }

    /**
     * The next URL of a redirect, resolved against the current one. A same-host move from https to
     * plain http is kept on https: the JDK client refuses that downgrade, and the sites that send it
     * serve the same page over https.
     */
    static URI redirectTarget(URI current, String location) {
        if (location == null || location.isBlank()) {
            return null;
        }
        try {
            URI next = current.resolve(location.trim());
            String scheme = next.getScheme() == null ? "" : next.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) {
                return null;
            }
            if (scheme.equals("http") && "https".equalsIgnoreCase(current.getScheme())
                    && next.getHost() != null && next.getHost().equalsIgnoreCase(current.getHost())) {
                next = URI.create("https" + next.toString().substring(scheme.length()));
            }
            return next.getHost() == null ? null : next;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
