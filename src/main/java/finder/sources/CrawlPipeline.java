package finder.sources;

import finder.crawl.CatalogLoader;
import finder.crawl.Columns;
import finder.crawl.CrawlReport;
import finder.crawl.PageFetcher;
import finder.crawl.PageStore;
import finder.crawl.Program;
import finder.crawl.RobotsTxt;
import finder.crawl.WebCrawler;
import finder.text.HtmlParser;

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
        context.log().accept(source.shortName() + ": " + CrawlReport.count(programs.size(), "cached program", "cached programs"));

        boolean changed = false;
        if (context.discover() && !context.cancelled().get()) {
            List<Program> discovered;
            try {
                discovered = source.discover(context, report);
            } catch (RuntimeException ex) {
                report.failure(source.listingUrl(), "discovery failed: " + ex.getMessage());
                discovered = List.of();
            }
            int before = programs.size();
            Merge merged = merge(programs, discovered, snapshotUrls(source, programs, context.pagesDir()));
            programs = merged.programs();
            context.log().accept(source.shortName() + ": discovery found "
                    + CrawlReport.count(discovered.size(), "page", "pages") + ", "
                    + CrawlReport.count(programs.size() - before, "new program", "new programs")
                    + (merged.filledFields() > 0
                        ? ", " + CrawlReport.count(merged.filledFields(), "empty field", "empty fields")
                            + " filled in on cached programs"
                        : ""));
            changed = programs.size() > before || merged.filledFields() > 0;
        }

        int scraped = source.refreshPages(programs, context, report);
        if (scraped > 0) {
            context.log().accept(source.shortName() + ": "
                    + CrawlReport.count(scraped, "empty field", "empty fields") + " filled in from the refreshed pages");
            changed = true;
        }
        // Tuition comes from a separate fee schedule, so it is read on every run, not only on discovery.
        // It runs after the page refresh: the rate depends on the program type, which a refreshed
        // page may have just filled in.
        if (!programs.isEmpty() && !context.cancelled().get()) {
            int fees = 0;
            try {
                fees = source.addFees(programs, context, report);
            } catch (RuntimeException ex) {
                report.failure(source.listingUrl(), "tuition: " + ex.getMessage());
            }
            if (fees > 0) {
                context.log().accept(source.shortName() + ": "
                        + CrawlReport.count(fees, "tuition field", "tuition fields") + " filled in from the fee schedule");
                changed = true;
            }
        }

        if (changed) {
            try {
                source.saveCatalog(programs, csv);
            } catch (IOException ex) {
                report.failure(csv.toString(), "could not save the catalog: " + ex.getMessage());
            }
        }
        report.programs(programs.size());
        report.finish();
        context.log().accept(report.summary());
        return report;
    }

    /** Cached rows win (they carry the richer detail fields); discovered URLs not yet cached are appended. */
    public static List<Program> merge(List<Program> cached, List<Program> discovered) {
        return merge(cached, discovered, Map.of()).programs();
    }

    /**
     * Merges discovered programs into the cached catalog.
     * <ul>
     *   <li>A discovered program matches a cached one by normalized URL, or by the URL its saved
     *       snapshot was really fetched from ({@code aliases}: program id → final URL). When an
     *       older link redirects to a new one, the alias keeps the program from being added twice.</li>
     *   <li>On a match the cached row wins, but a field it has left empty is filled from the freshly
     *       scraped row. Nothing already in the catalog is overwritten.</li>
     *   <li>Anything else is appended as a new program.</li>
     * </ul>
     */
    public static Merge merge(List<Program> cached, List<Program> discovered, Map<String, String> aliases) {
        // A shared source URL may represent multiple distinct cached degrees.
        List<Program> programs = new ArrayList<>(cached);
        Map<String, List<Program>> matches = new LinkedHashMap<>();
        for (Program program : cached) {
            String url = key(program.getUrl());
            matches.computeIfAbsent(url, ignored -> new ArrayList<>()).add(program);
            String alias = aliases == null ? null : aliases.get(program.getId());
            if (alias != null && !alias.isBlank() && !key(alias).equals(url)) {
                matches.computeIfAbsent(key(alias), ignored -> new ArrayList<>()).add(program);
            }
        }
        int filled = 0;
        if (discovered != null) {
            for (Program program : discovered) {
                if (program == null || program.getUrl().isBlank()) {
                    continue;
                }
                String key = key(program.getUrl());
                List<Program> candidates = matches.get(key);
                if (candidates == null) {
                    matches.put(key, List.of(program));
                    programs.add(program);
                } else if (candidates.size() == 1) {
                    filled += fillBlanks(candidates.get(0), program);
                } else {
                    // A shared URL alone cannot identify the degree these fields belong to.
                    for (Program candidate : candidates) {
                        if (!program.getId().isBlank() && program.getId().equals(candidate.getId())) {
                            filled += fillBlanks(candidate, program);
                            break;
                        }
                    }
                }
            }
        }
        return new Merge(programs, filled);
    }

    /** Copies each field the cached row has left empty from the scraped row; returns how many. */
    static int fillBlanks(Program cached, Program scraped) {
        int result = 0;
        for (String column : Columns.stored()) {
            if (column.equals(Columns.PROGRAM_ID)) {
                continue;
            }
            String value = scraped.getDetail(column);
            if (cached.getDetail(column).isBlank() && !value.isBlank()) {
                cached.setDetail(column, value);
                result++;
            }
        }
        return result;
    }

    /** Program id → the URL its saved snapshot was fetched from, for programs whose link redirects. */
    static Map<String, String> snapshotUrls(UniversitySource source, List<Program> programs, Path pagesDir) {
        Map<String, String> result = new LinkedHashMap<>();
        if (pagesDir == null) {
            return result;
        }
        for (Program program : programs) {
            if (program.getId().isBlank()) {
                continue;
            }
            Path snapshot = PageStore.pagePath(pagesDir, source.id(), program.getId());
            try {
                if (Files.isRegularFile(snapshot)) {
                    String url = HtmlParser.extractUrl(Files.readString(snapshot));
                    if (url != null && !url.isBlank() && !key(url).equals(key(program.getUrl()))) {
                        result.put(program.getId(), url);
                    }
                }
            } catch (IOException | RuntimeException ignored) {
                // An unreadable snapshot only means this program has no alias.
            }
        }
        return result;
    }

    /** Result of a merge: the catalog to save and how many empty cached fields were filled in. */
    public record Merge(List<Program> programs, int filledFields) {}

    /**
     * Downloads each program page again and saves its snapshot. Each freshly downloaded page is also
     * read by the university's scraper ({@link UniversitySource#extractProgram}), and the fields the
     * catalog row has left empty are filled from it, as on discovery; nothing is overwritten.
     * Pages already read during this run's discovery are only saved. Returns the fields filled.
     */
    static int refreshPages(UniversitySource source, List<Program> programs, CrawlContext context, CrawlReport report) {
        FileTime runStarted = FileTime.from(report.started());
        int fetched = 0;
        int result = 0;
        for (Program program : programs) {
            if (context.cancelled().get()) {
                report.note("Cancelled during page refresh.");
                return result;
            }
            if (fetched >= context.maxPages()) {
                report.note("Page refresh stopped at the limit of " + context.maxPages() + ".");
                return result;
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
            CrawlContext.FetchedPage already = context.fetchedPage(program.getUrl());
            if (already != null) {
                try {
                    PageStore.save(context.pagesDir(), source.id(), program.getId(), already.finalUrl(), already.html());
                    report.pageSaved();
                } catch (IOException ex) {
                    report.failure(program.getUrl(), "could not save snapshot: " + ex.getMessage());
                }
                continue;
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
                PageFetcher.FetchResult fetchResult = context.fetcher().fetch(program.getUrl());
                if (fetchResult == null || !fetchResult.ok()) {
                    report.failure(program.getUrl(), fetchResult == null ? "no response" : fetchResult.error());
                    continue;
                }
                report.fetched(fetchResult.attempts());
                PageStore.save(context.pagesDir(), source.id(), program.getId(), fetchResult.finalUrl(), fetchResult.body());
                report.pageSaved();
                result += fillFromPage(source, program, fetchResult.finalUrl(), fetchResult.body());
                if (report.pagesSaved() % 25 == 0) {
                    context.log().accept(source.shortName() + ": " + CrawlReport.count(report.pagesSaved(), "page", "pages") + " saved");
                }
            } catch (IOException ex) {
                report.failure(program.getUrl(), "could not save snapshot: " + ex.getMessage());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                report.note("Interrupted during page refresh.");
                return result;
            }
        }
        return result;
    }

    /** Runs the scraper on a downloaded page and fills the row's empty fields from it; returns how many. */
    static int fillFromPage(UniversitySource source, Program program, String url, String html) {
        try {
            Program scraped = source.extractProgram(url, html);
            return scraped == null ? 0 : fillBlanks(program, scraped);
        } catch (RuntimeException ex) {
            return 0; // a page the scraper cannot read still has its snapshot saved
        }
    }

    private static String key(String url) {
        String normalized = WebCrawler.normalize(url);
        return normalized == null ? url : normalized;
    }
}
