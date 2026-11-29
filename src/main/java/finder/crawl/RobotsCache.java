package finder.crawl;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fetches each host's robots.txt once and keeps the parsed rules for the rest of the run. What a
 * fetch result means follows RFC 9309: a 2xx body is parsed; any other 4xx (no robots.txt) allows
 * everything; a 5xx or network failure disallows the whole host, since its wishes are unknown.
 */
public final class RobotsCache {
    /** Loads {@code https://host/robots.txt}; may block on the network. */
    @FunctionalInterface
    public interface Loader {
        PageFetcher.FetchResult load(String robotsUrl) throws InterruptedException;
    }

    private final Loader loader;
    private final Map<String, RobotsTxt> byOrigin = new ConcurrentHashMap<>();

    public RobotsCache(Loader loader) {
        this.loader = loader;
    }

    public RobotsTxt forUrl(String url) throws InterruptedException {
        String origin = origin(url);
        if (origin == null) {
            return RobotsTxt.disallowAll("malformed URL");
        }
        RobotsTxt known = byOrigin.get(origin);
        if (known != null) {
            return known;
        }
        RobotsTxt loaded = interpret(loader.load(origin + "/robots.txt"));
        RobotsTxt raced = byOrigin.putIfAbsent(origin, loaded);
        return raced == null ? loaded : raced;
    }

    public int hostsFetched() {
        return byOrigin.size();
    }

    static RobotsTxt interpret(PageFetcher.FetchResult result) {
        if (result == null) {
            return RobotsTxt.disallowAll("robots.txt unreachable");
        }
        if (result.ok() && result.status() >= 200 && result.status() < 300) {
            return RobotsTxt.parse(result.body());
        }
        if (result.status() >= 400 && result.status() < 500) {
            return RobotsTxt.allowAll();
        }
        return RobotsTxt.disallowAll("robots.txt unreachable (" + result.error() + ")");
    }

    static String origin(String url) {
        try {
            URI uri = URI.create(url.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            String port = uri.getPort() < 0 ? "" : ":" + uri.getPort();
            return uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getHost().toLowerCase(Locale.ROOT) + port;
        } catch (IllegalArgumentException | NullPointerException ex) {
            return null;
        }
    }
}
