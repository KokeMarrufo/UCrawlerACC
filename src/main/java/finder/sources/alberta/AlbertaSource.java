package finder.sources.alberta;

import finder.crawl.Columns;
import finder.crawl.CrawlReport;
import finder.crawl.DriverConfig;
import finder.crawl.HttpPageFetcher;
import finder.crawl.Program;
import finder.crawl.WebCrawler;
import finder.sources.CrawlContext;
import finder.sources.UniversitySource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * University of Alberta. The graduate program finder is a Coveo search page rendered in the
 * browser, so discovery has two phases:
 * <ol>
 *   <li>{@link AlbertaSeleniumCrawler} drives Chrome through the listing, filtered by program type
 *       and paged, and reads each result card;</li>
 *   <li>the program pages are plain HTML, so the shared crawler fetches them over HTTP (robots.txt,
 *       delay, retries) and {@link AlbertaDetailScraper} reads the fields the cards lack.</li>
 * </ol>
 * Without Chrome or a ChromeDriver the listing cannot be read; the known program pages are still
 * refreshed. Rows from the group's earlier export store the degree and the subject in separate
 * columns, which {@link #programName} joins the same way the listing cards are named.
 */
public final class AlbertaSource extends UniversitySource {
    @Override public String id() { return "alberta"; }
    @Override public String name() { return "University of Alberta"; }
    @Override public String shortName() { return "Alberta"; }
    @Override public String location() { return "Edmonton, AB"; }
    @Override public String listingUrl() { return AlbertaSeleniumCrawler.LISTING_URL; }
    @Override public String idPrefix() { return "UA"; }
    @Override public boolean listingIsCrawlable() { return false; }

    @Override
    public String crawlerDescription() {
        String driver = DriverConfig.resolve();
        if (driver == null) {
            return "Selenium crawler (no ChromeDriver and no Chrome: refreshes known program pages only)";
        }
        return "Selenium crawler with program-type filters and paging, then an HTTP detail scraper"
                + (DriverConfig.usesSeleniumManager(driver) ? " (driver from Selenium Manager)" : "");
    }

    @Override
    public Pattern programLinkPattern() {
        return Pattern.compile("ualberta\\.ca/en/graduate-programs/(?!index)[a-z0-9-]+\\.html$");
    }

    @Override
    public List<Program> discover(CrawlContext context, CrawlReport report) {
        String driver = DriverConfig.resolve();
        if (driver == null) {
            report.note("Alberta needs Chrome to read its listing and no ChromeDriver or Chrome is available, "
                    + "so only the known program pages are refreshed.");
            report.method(CrawlReport.METHOD_HTTP_FALLBACK);
            return List.of();
        }
        try {
            if (!context.fetcher().robots(listingUrl()).allows(listingUrl())) {
                report.blockedByRobots(listingUrl());
                return List.of();
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return List.of();
        }
        report.method(CrawlReport.METHOD_SELENIUM);
        boolean headless = Boolean.parseBoolean(System.getProperty("finder.headless", "true"));
        List<Program> listed = AlbertaSeleniumCrawler.crawl(driver, headless, HttpPageFetcher.userAgent(),
                context.maxPages(), context.cancelled(), report, context.log());
        return readDetailPages(listed, context, report);
    }

    /**
     * Phase two: fetches each listed program's page with the shared crawler and lets
     * {@link AlbertaDetailScraper} complete the row. A page that fails keeps the listing's fields.
     */
    List<Program> readDetailPages(List<Program> programs, CrawlContext context, CrawlReport report) {
        Map<String, Program> byUrl = new LinkedHashMap<>();
        for (Program program : programs) {
            // Listing rows arrive without an id; it hashes the URL and the name, as for the imported rows
            if (program.getId().isBlank()) {
                program.setDetail(Columns.PROGRAM_ID, generatedId(program.getUrl() + "|" + program.getName()));
            }
            String key = WebCrawler.normalize(program.getUrl());
            if (key != null) {
                byUrl.putIfAbsent(key, program);
            }
        }
        if (byUrl.isEmpty()) {
            return new ArrayList<>(programs);
        }
        crawlPages(context, report, shortName() + " program pages", new ArrayList<>(byUrl.keySet()), 0,
                page -> AlbertaDetailScraper.scrape(page.finalUrl(), page.html(),
                        byUrl.get(WebCrawler.normalize(page.requestedUrl())), this));
        return new ArrayList<>(byUrl.values());
    }

    /**
     * Tuition from the two Instructional Fees pages ({@link AlbertaFeeSchedule}): thesis-based
     * programs get the yearly program fee, course-based programs the rate per credit.
     */
    @Override
    public int addFees(List<Program> programs, CrawlContext context, CrawlReport report) {
        Map<String, WebCrawler.CrawledPage> pages = fetchPages(context, report, shortName() + " tuition",
                List.of(AlbertaFeeSchedule.DOMESTIC_URL, AlbertaFeeSchedule.INTERNATIONAL_URL));
        WebCrawler.CrawledPage domesticPage = pages.get(WebCrawler.normalize(AlbertaFeeSchedule.DOMESTIC_URL));
        WebCrawler.CrawledPage internationalPage = pages.get(WebCrawler.normalize(AlbertaFeeSchedule.INTERNATIONAL_URL));
        AlbertaFeeSchedule.Rates domestic = AlbertaFeeSchedule.parse(domesticPage == null ? null : domesticPage.html());
        AlbertaFeeSchedule.Rates international = AlbertaFeeSchedule.parse(internationalPage == null ? null : internationalPage.html());
        if (domestic.isEmpty() && international.isEmpty()) {
            report.failure(AlbertaFeeSchedule.DOMESTIC_URL, "no standard tuition rates found on the Instructional Fees pages");
            return 0;
        }
        context.log().accept(shortName() + ": standard tuition, domestic (" + domestic.cohort() + ") thesis "
                + orNone(domestic.thesisPerYear()) + "/year, course " + orNone(domestic.coursePerCredit()) + "/credit; "
                + "international (" + international.cohort() + ") thesis " + orNone(international.thesisPerYear())
                + "/year, course " + orNone(international.coursePerCredit()) + "/credit");
        report.note("Alberta tuition is the standard rate for each program type. Programs on Alberta's non-standard "
                + "fee list (kept in a Google Doc the crawler cannot read) may be charged differently.");
        int result = 0;
        for (Program program : programs) {
            result += AlbertaFeeSchedule.apply(program, domestic, international);
        }
        return result;
    }

    private static String orNone(String value) {
        return value.isEmpty() ? "none" : value;
    }

    @Override
    public Program extractProgram(String url, String html) {
        return AlbertaDetailScraper.scrape(url, html, null, this);
    }

    /**
     * Joins two program-type values into one, e.g. "Thesis Based" + "Course Based" →
     * "Course Based or Thesis Based" (the bundled catalog's form). Either side may already hold
     * several types joined by "or", "and" or commas; each type is kept once, in alphabetical order.
     * {@link AlbertaFeeSchedule#apply} then gives a merged program both the yearly and per-credit rates.
     */
    static String mergeTypes(String first, String second) {
        // At most three types, so each one is inserted at its alphabetical place in a plain list
        List<String> types = new ArrayList<>();
        for (String side : new String[] {first, second}) {
            if (side == null) {
                continue;
            }
            for (String part : side.split("(?i)\\s*(?:,|/|\\bor\\b|\\band\\b)\\s*")) {
                String type = part.trim();
                if (type.isEmpty()) {
                    continue;
                }
                int at = 0;
                while (at < types.size() && types.get(at).compareToIgnoreCase(type) < 0) {
                    at++;
                }
                if (at == types.size() || !types.get(at).equalsIgnoreCase(type)) {
                    types.add(at, type);
                }
            }
        }
        return String.join(" or ", types);
    }

    /**
     * "Master of Science" + "Biochemistry" becomes "Master of Science in Biochemistry".
     * When the degree already names the subject ("Master of Accounting" / "Accounting") the degree
     * alone is used, and combined degrees keep the subject first. French degree titles carry the
     * English title in parentheses; the English one is used in the name.
     */
    static String programName(String degree, String subject) {
        String englishDegree = parenthetical(degree).isEmpty() ? degree : parenthetical(degree);
        if (englishDegree.isEmpty()) {
            return subject;
        }
        if (subject.isEmpty() || englishDegree.toLowerCase(Locale.ROOT).contains(subject.toLowerCase(Locale.ROOT))) {
            return englishDegree;
        }
        if (englishDegree.contains(",")) {
            return subject + " (" + englishDegree + ")";
        }
        return englishDegree + " in " + subject;
    }

    @Override
    public Program fromCombinedRow(Map<String, String> row) {
        String degree = first(row, "Degree");
        String subject = first(row, Columns.PROGRAM_NAME);
        String name = programName(degree, subject);
        String url = first(row, "Program Link", Columns.URL);
        String faculty = first(row, "Faculty / Department");
        Program program = new Program(subject, name, faculty, url);
        program.setUniversityId(id());
        program.setDetail(Columns.PROGRAM_ID, generatedId(url + "|" + name));
        program.setDetail(Columns.ACADEMIC_UNIT, faculty);
        program.setDetail(Columns.MODE_OF_DELIVERY, first(row, "Delivery Mode"));
        program.setDetail(Columns.PROGRAM_TYPE, first(row, "Program Type"));
        program.setDetail(Columns.DEGREE, degree);
        program.setDetail(Columns.DESCRIPTION, first(row, "Excerpt"));
        return program;
    }
}
