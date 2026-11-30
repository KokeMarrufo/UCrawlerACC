package finder.sources;

import finder.crawl.CatalogLoader;
import finder.crawl.CrawlReport;
import finder.crawl.CsvWriter;
import finder.crawl.PageFetcher;
import finder.crawl.PageStore;
import finder.crawl.Program;
import finder.crawl.RobotsTxt;
import finder.crawl.WebCrawler;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The shared half of every crawl: load the cached catalog, optionally discover new programs with
 * the university's adapter, merge, write the CSV safely, then snapshot each program page so the
 * HTML parser and the index work on real page text.
 *
 * <p>Nothing here can lose the cached dataset. Discovery failures leave the cached rows in place,
 * merging only adds programs, the CSV is replaced atomically and never with zero rows, and a page
 * that fails to download keeps its previous snapshot.
 */
public final class CrawlPipeline {
    private CrawlPipeline() {}

    public static CrawlReport run(UniversitySource source, CrawlContext context) {
        CrawlReport report = new CrawlReport(source.shortName());
        Path csv = context.dataDir().resolve(source.csvFileName());
        List<Program> programs = new ArrayList<>();
        try {
            if (Files.isRegularFile(csv)) {
                programs.addAll(CatalogLoader.load(csv));
            }
        } catch (IOException ex) {
            report.failure(csv.toString(), "could not read the cached catalog: " + ex.getMessage());
        }
        for (Program program : programs) {
            program.setUniversityId(source.id());
        }
        context.log().accept(source.shortName() + ": " + finder.crawl.CrawlReport.count(programs.size(), "cached program", "cached programs"));

        if (context.discover() && !context.cancelled().get()) {
            List<Program> discovered;
            try {
                discovered = source.discover(context, report);
            } catch (RuntimeException ex) {
                report.failure(source.listingUrl(), "discovery failed: " + ex.getMessage());
                discovered = List.of();
            }
            int before = programs.size();
            programs = merge(programs, discovered);
            context.log().accept(source.shortName() + ": discovery found "
                    + finder.crawl.CrawlReport.count(discovered.size(), "page", "pages") + ", "
                    + finder.crawl.CrawlReport.count(programs.size() - before, "new program", "new programs"));
            if (programs.size() > before) {
                try {
                    CsvWriter.save(programs, csv);
                } catch (IOException ex) {
                    report.failure(csv.toString(), "could not save the catalog: " + ex.getMessage());
                }
            }
        }

        refreshPages(source, programs, context, report);
        report.programs(programs.size());
        report.finish();
        context.log().accept(report.summary());
        return report;
    }

    /** Cached rows win (they carry the richer detail fields); discovered URLs not yet cached are appended. */
    public static List<Program> merge(List<Program> cached, List<Program> discovered) {
        Map<String, Program> byUrl = new LinkedHashMap<>();
        for (Program program : cached) {
            byUrl.putIfAbsent(key(program), program);
        }
        if (discovered != null) {
            for (Program program : discovered) {
                if (program != null && !program.getUrl().isBlank()) {
                    byUrl.putIfAbsent(key(program), program);
                }
            }
        }
        return new ArrayList<>(byUrl.values());
    }

    private static void refreshPages(UniversitySource source, List<Program> programs, CrawlContext context, CrawlReport report) {
        FileTime runStarted = FileTime.from(report.started());
        int fetched = 0;
        for (Program program : programs) {
            if (context.cancelled().get()) {
                report.note("Cancelled during page refresh.");
                return;
            }
            if (fetched >= context.maxPages()) {
                report.note("Page refresh stopped at the limit of " + context.maxPages() + ".");
                return;
            }
            if (program.getUrl().isBlank() || program.getId().isBlank()) {
                continue;
            }
            Path snapshot = PageStore.pagePath(context.pagesDir(), source.id(), program.getId());
            try {
                if (Files.isRegularFile(snapshot) && Files.getLastModifiedTime(snapshot).compareTo(runStarted) >= 0) {
                    continue;
                }
            } catch (IOException ignored) {
                // Unreadable timestamp: fetch again.
            }
            try {
                RobotsTxt robots = context.fetcher().robots(program.getUrl());
                if (!robots.allows(program.getUrl())) {
                    report.blockedByRobots(program.getUrl());
                    continue;
                }
                long delay = Math.max(context.delayMillis(), robots.crawlDelayMillis());
                if (fetched > 0 && delay > 0) {
                    Thread.sleep(delay);
                }
                fetched++;
                PageFetcher.FetchResult result = context.fetcher().fetch(program.getUrl());
                if (result == null || !result.ok()) {
                    report.failure(program.getUrl(), result == null ? "no response" : result.error());
                    continue;
                }
                report.fetched(result.attempts());
                PageStore.save(context.pagesDir(), source.id(), program.getId(), result.finalUrl(), result.body());
                report.pageSaved();
                if (report.pagesSaved() % 25 == 0) {
                    context.log().accept(source.shortName() + ": " + finder.crawl.CrawlReport.count(report.pagesSaved(), "page", "pages") + " saved");
                }
            } catch (IOException ex) {
                report.failure(program.getUrl(), "could not save snapshot: " + ex.getMessage());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                report.note("Interrupted during page refresh.");
                return;
            }
        }
    }

    private static String key(Program program) {
        String normalized = WebCrawler.normalize(program.getUrl());
        return normalized == null ? program.getUrl() : normalized;
    }
}
