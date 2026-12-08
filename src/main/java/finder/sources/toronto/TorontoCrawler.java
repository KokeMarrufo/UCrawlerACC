package finder.sources.toronto;

import finder.crawl.*;
import finder.sources.CrawlContext;
import java.io.IOException;
import java.util.*;

// Peng Guo: refresh each source page once, keeping every degree and its CSV fields.
public final class TorontoCrawler {
    private final TorontoParser parser = new TorontoParser();

    public void refresh(List<Program> programs, CrawlContext context, CrawlReport report) {
        Map<String, List<Program>> pages = new LinkedHashMap<>();
        for (Program program : programs) {
            if (program.getUrl().isBlank() || program.getId().isBlank()) {
                continue;
            }
            String url = pageUrl(program.getUrl());
            if (!pages.containsKey(url)) {
                pages.put(url, new ArrayList<>());
            }
            pages.get(url).add(program);
        }
        int visited = 0, saved = 0;
        for (String url : pages.keySet()) {
            if (context.cancelled().get()) {
                report.note("Toronto refresh cancelled.");
                break;
            }
            if (visited >= context.maxPages()) {
                report.note("Toronto refresh stopped at " + context.maxPages() + " source pages.");
                break;
            }
            try {
                RobotsTxt robots = context.fetcher().robots(url);
                if (!robots.allows(url)) {
                    report.blockedByRobots(url);
                    continue;
                }
                long delay = Math.max(context.delayMillis(), robots.crawlDelayMillis());
                if (visited > 0 && delay > 0) {
                    Thread.sleep(delay);
                }
                if (context.cancelled().get()) {
                    break;
                }
                visited++;
                PageFetcher.FetchResult result = context.fetcher().fetch(url);
                if (result == null || !result.ok() || result.status() < 200 || result.status() >= 300) {
                    report.failure(url,
                            result == null ? "No response" : result.error() + " (HTTP " + result.status() + ")");
                    continue;
                }
                report.fetched(result.attempts());
                TorontoParser.ParsedPage page = parser.parse(result.body(), result.finalUrl());
                boolean pageSaved = false;
                for (Program degree : pages.get(url)) {
                    try {
                        PageStore.save(context.pagesDir(), "toronto", degree.getId(), result.finalUrl(), page.html());
                        pageSaved = true;
                        saved++;
                    } catch (IOException ex) {
                        report.failure(degree.getId(), "Could not save snapshot: " + ex.getMessage());
                    }
                }
                if (pageSaved) {
                    report.pageSaved();
                }
                context.log().accept("Toronto: " + report.pagesSaved() + " source pages saved, " + saved
                        + " degree snapshots updated.");
            } catch (IllegalArgumentException ex) {
                report.failure(url, ex.getMessage());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                report.note("Toronto refresh interrupted.");
                break;
            }
        }
        report.note("Toronto saved " + saved + " degree snapshots from " + report.pagesSaved()
                + " source pages; CSV fields kept.");
    }

    public static String pageUrl(String url) {
        int position = url.indexOf('#');
        String page = position < 0 ? url : url.substring(0, position);
        String normalized = WebCrawler.normalize(page);
        return normalized == null ? page : normalized;
    }
}
