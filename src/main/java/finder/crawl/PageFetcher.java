package finder.crawl;

/**
 * Fetches one page. The live implementation is {@link HttpPageFetcher}; tests pass a
 * map-backed fake so the crawler logic runs without the network.
 */
@FunctionalInterface
public interface PageFetcher {
    FetchResult fetch(String url) throws InterruptedException;

    /**
     * The robots.txt rules for the URL's host. The default allows everything, which suits fetchers
     * that never touch the network; {@link HttpPageFetcher} fetches each host's file once.
     */
    default RobotsTxt robots(String url) throws InterruptedException {
        return RobotsTxt.allowAll();
    }

    /**
     * Outcome of one fetch. A failure is a value, not an exception, so one bad page is
     * recorded in the crawl report and the crawl moves on.
     */
    record FetchResult(String url, String finalUrl, int status, String body, String error, int attempts) {
        public static FetchResult ok(String url, String finalUrl, int status, String body, int attempts) {
            return new FetchResult(url, finalUrl == null ? url : finalUrl, status, body == null ? "" : body, "", attempts);
        }

        public static FetchResult failed(String url, int status, String error, int attempts) {
            return new FetchResult(url, url, status, "", error == null ? "failed" : error, attempts);
        }

        public boolean ok() {
            return error == null || error.isEmpty();
        }
    }
}
