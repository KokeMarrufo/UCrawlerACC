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
 *   <li>Only HTML is accepted, and bodies are capped, so a PDF or a huge file is skipped.</li>
 * </ul>
 */
public final class HttpPageFetcher implements PageFetcher {
    /**
     * Some university sites answer 403 to any agent string that names a crawler, so the default is a
     * plain desktop browser string; override it with {@code -Dfinder.userAgent=...}. Politeness comes
     * from the delay between requests and the page limit, not from the agent string.
     */
    public static final String DEFAULT_USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36";
    private static final int MAX_BYTES = 4_000_000;

    private final HttpClient client;
    private final Duration requestTimeout;
    private final int maxAttempts;
    private final long backoffMillis;

    public HttpPageFetcher() {
        this(Duration.ofSeconds(10), Duration.ofSeconds(25), 3, 800);
    }

    public HttpPageFetcher(Duration connectTimeout, Duration requestTimeout, int maxAttempts, long backoffMillis) {
        this.client = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        this.requestTimeout = requestTimeout;
        this.maxAttempts = Math.max(1, maxAttempts);
        this.backoffMillis = Math.max(0, backoffMillis);
    }

    @Override
    public FetchResult fetch(String url) throws InterruptedException {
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
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            if (attempt > 1) {
                Thread.sleep(backoffMillis * (1L << (attempt - 2)));
            }
            try {
                HttpRequest request = HttpRequest.newBuilder(uri)
                        .timeout(requestTimeout)
                        .header("User-Agent", System.getProperty("finder.userAgent", DEFAULT_USER_AGENT))
                        .header("Accept", "text/html,application/xhtml+xml;q=0.9,*/*;q=0.5")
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
                    if (lastStatus >= 400) {
                        return FetchResult.failed(url, lastStatus, "HTTP " + lastStatus, attempt);
                    }
                    String type = response.headers().firstValue("Content-Type").orElse("text/html").toLowerCase(Locale.ROOT);
                    if (!type.contains("html")) {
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
}
