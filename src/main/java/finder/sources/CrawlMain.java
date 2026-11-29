package finder.sources;

import finder.AppConfig;
import finder.crawl.CrawlReport;
import finder.crawl.HttpPageFetcher;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Command-line entry point for crawling and importing.
 *
 * <pre>
 * CrawlMain all                 refresh the page snapshots of every university
 * CrawlMain ubc toronto         refresh only those universities
 * CrawlMain windsor --discover  also look for new programs on the listing page
 * CrawlMain all --max-pages 20  stop after 20 pages per university
 * CrawlMain import data/import/combined-programs.csv alberta windsor mcgill
 * </pre>
 */
public final class CrawlMain {
    private CrawlMain() {}

    public static void main(String[] args) {
        if (args.length == 0 || "--help".equals(args[0]) || "-h".equals(args[0])) {
            usage();
            return;
        }
        try {
            if ("import".equals(args[0])) {
                runImport(args);
            } else {
                runCrawl(args);
            }
        } catch (IllegalArgumentException ex) {
            System.err.println(ex.getMessage());
            usage();
            System.exit(2);
        } catch (IOException ex) {
            System.err.println("Failed: " + ex.getMessage());
            System.exit(1);
        }
    }

    private static void runCrawl(String[] args) {
        Set<UniversitySource> sources = new LinkedHashSet<>();
        boolean discover = false;
        int maxPages = AppConfig.maxPages();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--discover" -> discover = true;
                case "--max-pages" -> {
                    if (i + 1 >= args.length) {
                        throw new IllegalArgumentException("--max-pages needs a number");
                    }
                    try {
                        maxPages = Integer.parseInt(args[++i]);
                    } catch (NumberFormatException ex) {
                        throw new IllegalArgumentException("--max-pages needs a number, not " + args[i]);
                    }
                }
                case "all" -> sources.addAll(SourceRegistry.all());
                default -> {
                    UniversitySource source = SourceRegistry.byId(arg);
                    if (source == null) {
                        throw new IllegalArgumentException("Unknown university or option: " + arg);
                    }
                    sources.add(source);
                }
            }
        }
        if (sources.isEmpty()) {
            throw new IllegalArgumentException("Name at least one university, or all.");
        }
        CrawlContext context = new CrawlContext(
                AppConfig.dataDir(), AppConfig.pagesDir(), new HttpPageFetcher(),
                discover, maxPages, AppConfig.crawlDelayMillis(), null, System.out::println);
        List<CrawlReport> reports = new ArrayList<>();
        for (UniversitySource source : sources) {
            System.out.println("== " + source.name() + " (" + source.crawlerDescription() + ")");
            CrawlReport report = CrawlPipeline.run(source, context);
            reports.add(report);
            CrawlStatusStore.record(AppConfig.dataDir(), source.id(), report);
            for (CrawlReport.Failure failure : report.failures().subList(0, Math.min(10, report.failures().size()))) {
                System.out.println("   failed " + failure.url() + ": " + failure.reason());
            }
        }
        System.out.println();
        reports.forEach(report -> System.out.println(report.summary()));
    }

    private static void runImport(String[] args) throws IOException {
        if (args.length < 2) {
            throw new IllegalArgumentException("import needs the path of the combined CSV");
        }
        Set<String> only = new LinkedHashSet<>();
        for (int i = 2; i < args.length; i++) {
            if (SourceRegistry.byId(args[i]) == null) {
                throw new IllegalArgumentException("Unknown university: " + args[i]);
            }
            only.add(args[i]);
        }
        CombinedCsvImporter.Result result = CombinedCsvImporter.read(Path.of(args[1]));
        System.out.println("Read " + result.total() + " program(s); " + result.unknownSource()
                + " row(s) with an unknown source; " + result.duplicates() + " duplicate(s) skipped.");
        Map<String, Integer> written = CombinedCsvImporter.write(result, AppConfig.dataDir(), only);
        written.forEach((id, count) -> System.out.println("  " + id + ": " + count + " program(s)"));
    }

    private static void usage() {
        System.out.println("""
                Usage:
                  CrawlMain <university...|all> [--discover] [--max-pages N]
                  CrawlMain import <combined.csv> [university...]
                Universities: ubc, toronto, alberta, windsor, mcgill
                Settings: -Dfinder.data, -Dfinder.crawlDelay (ms), -Dfinder.maxPages,
                          -Dwebdriver.chrome.driver or CHROMEDRIVER for the UBC Selenium crawler.""");
    }
}
