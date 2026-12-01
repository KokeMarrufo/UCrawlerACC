package finder.sources;

import finder.crawl.Columns;
import finder.crawl.CrawlReport;
import finder.crawl.Program;
import finder.crawl.WebCrawler;
import finder.text.HtmlParser;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One university's crawler adapter. Each subclass lives in its own package
 * ({@code finder.sources.ubc}, {@code finder.sources.toronto}, ...) so one group member can own
 * it end to end: where the listing is, which links are program pages, how a page becomes a
 * {@link Program}, and how rows from the group's earlier combined export are normalized.
 *
 * <p>Everything after that is shared: {@link CrawlPipeline} merges, saves the CSV safely and
 * snapshots pages; {@code finder.universities.Corpus} parses and indexes them.
 */
public abstract class UniversitySource {
    private static final Pattern PARENTHESES = Pattern.compile("\\(([^()]*)\\)\\s*$");

    /** Short lowercase key used in URLs, folders and CSV names, e.g. {@code ubc}. */
    public abstract String id();

    /** Full name shown to alumni, e.g. University of British Columbia. */
    public abstract String name();

    /** Short label for badges, e.g. UBC. */
    public abstract String shortName();

    /** City and province, shown next to the name. */
    public abstract String location();

    /** Catalog file under the data directory. */
    public String csvFileName() {
        return id() + "_programs.csv";
    }

    /** Public page that lists the graduate programs. */
    public abstract String listingUrl();

    /** Links that are program pages. Matched against normalized absolute URLs. */
    public abstract Pattern programLinkPattern();

    /** Links that look like program pages but are not (news, events, forms). May be null. */
    public Pattern skipLinkPattern() {
        return null;
    }

    /** Two or three capital letters that start generated program ids, e.g. {@code UA}. */
    public abstract String idPrefix();

    /** How this adapter discovers programs, shown on the crawl status panel. */
    public String crawlerDescription() {
        return "HTTP breadth-first crawl of the listing page";
    }

    /**
     * True when the listing page carries program links in its HTML. Alberta and McGill build
     * their listings with JavaScript, so their adapters refresh the known program pages instead.
     */
    public boolean listingIsCrawlable() {
        return true;
    }

    /**
     * Universities can customize page refresh without replacing the shared portal flow. The default
     * downloads each program page again, saves its snapshot and fills the catalog fields left empty.
     * Returns how many catalog fields were filled, so the pipeline knows to save the CSV.
     */
    public int refreshPages(List<Program> programs, CrawlContext context, CrawlReport report) {
        return CrawlPipeline.refreshPages(this, programs, context, report);
    }

    public void saveCatalog(List<Program> programs, java.nio.file.Path csv) throws java.io.IOException {
        finder.crawl.CsvWriter.save(programs, csv);
    }

    /**
     * Finds programs on the live site. The default walks the listing breadth-first with the shared
     * {@link WebCrawler} and turns every program page into a row with {@link #extractProgram}.
     */
    public List<Program> discover(CrawlContext context, CrawlReport report) {
        List<Program> found = new ArrayList<>();
        if (!listingIsCrawlable()) {
            report.note(shortName() + " builds its listing with JavaScript; refreshing known program pages instead.");
            return found;
        }
        crawlPages(context, report, shortName() + " discovery", List.of(listingUrl()), 1, page -> {
            if (page.depth() == 0) {
                return;
            }
            Program program = extractProgram(page.finalUrl(), page.html());
            if (program != null) {
                found.add(program);
            }
        });
        return found;
    }

    /**
     * Reads this university's published tuition (a fee schedule, which is
     * separate from the program pages) and fills the tuition columns that are still empty on
     * {@code programs}. Returns the number of cells filled. The default does nothing; UBC's program
     * pages already carry tuition.
     */
    public int addFees(List<Program> programs, CrawlContext context, CrawlReport report) {
        return 0;
    }

    /**
     * Fetches a fixed list of pages (fee schedules) with the shared crawler: robots.txt, retries,
     * and the delay between them. It first waits the host's Crawl-delay, because it usually runs
     * right after another crawl of the same site. The page limit is the list itself, not
     * {@code --max-pages}, so a short demo run still reads the whole fee schedule. Returns the pages
     * that were fetched, keyed by normalized requested URL.
     */
    protected Map<String, WebCrawler.CrawledPage> fetchPages(CrawlContext context, CrawlReport report, String label,
                                                            List<String> urls) {
        Map<String, WebCrawler.CrawledPage> result = new LinkedHashMap<>();
        if (urls.isEmpty() || !politePause(context, urls.getFirst(), report)) {
            return result;
        }
        WebCrawler.Config config = new WebCrawler.Config(label, urls, null, null, 0, urls.size(),
                context.delayMillis(), context.cancelled());
        report.absorb(new WebCrawler(context.fetcher()).crawl(config,
                page -> result.put(WebCrawler.normalize(page.requestedUrl()), page)));
        return result;
    }

    /** Waits the larger of the configured delay and the host's Crawl-delay; false when interrupted. */
    protected boolean politePause(CrawlContext context, String url, CrawlReport report) {
        try {
            Thread.sleep(Math.max(context.delayMillis(), context.fetcher().robots(url).crawlDelayMillis()));
            return true;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            report.note("Interrupted.");
            return false;
        }
    }

    /**
     * Runs the shared breadth-first {@link WebCrawler} from {@code seeds}, following this
     * university's program links up to {@code maxDepth}, and keeps every page below the seeds in
     * the context so the page refresh does not download it again. With {@code maxDepth} 0 it just
     * fetches the seeds politely (robots.txt, delay, retries), which is how the Selenium
     * crawlers fetch the detail pages they found.
     */
    protected void crawlPages(CrawlContext context, CrawlReport report, String label, List<String> seeds,
                              int maxDepth, Consumer<WebCrawler.CrawledPage> visitor) {
        int budget = maxDepth == 0 ? context.maxPages() : context.maxPages() + seeds.size();
        WebCrawler.Config config = new WebCrawler.Config(
                label,
                seeds,
                programLinkPattern(),
                skipLinkPattern(),
                maxDepth,
                Math.max(1, budget),
                context.delayMillis(),
                context.cancelled());
        CrawlReport crawl = new WebCrawler(context.fetcher()).crawl(config, page -> {
            if (maxDepth == 0 || page.depth() > 0) {
                context.remember(page.requestedUrl(), page.finalUrl(), page.html());
            }
            visitor.accept(page);
        });
        report.absorb(crawl);
    }

    /**
     * Turns one fetched program page into a catalog row. The default uses the page heading,
     * the meta description and the opening text; subclasses can read site-specific fields.
     * Returns null when the page has no usable title.
     */
    public Program extractProgram(String url, String html) {
        HtmlParser.ParsedPage page = HtmlParser.parseHtml(html);
        String title = page.title().trim();
        if (title.isEmpty()) {
            return null;
        }
        Program program = new Program(specializationOf(title), title, "", url);
        program.setUniversityId(id());
        program.setDetail(Columns.PROGRAM_ID, generatedId(url));
        String description = page.description().isBlank() ? opening(page.text(), 320) : page.description();
        program.setDetail(Columns.DESCRIPTION, description);
        program.setDetail(Columns.DEGREE, degreeOf(title));
        return program;
    }

    /**
     * Normalizes one row of the group's earlier combined export (51 columns, one {@code source}
     * column) into the shared schema. Only the columns that university actually published are
     * mapped; everything else stays empty.
     */
    public Program fromCombinedRow(Map<String, String> row) {
        String url = first(row, Columns.URL, "Program Link");
        String name = first(row, Columns.PROGRAM_NAME);
        Program program = new Program(first(row, Columns.SPECIALIZATION), name,
                first(row, Columns.FACULTY, "Faculty / Department"), url);
        program.setUniversityId(id());
        for (String column : Columns.DETAIL) {
            program.setDetail(column, first(row, column));
        }
        program.setDetail(Columns.ACADEMIC_UNIT, first(row, Columns.ACADEMIC_UNIT, "Faculty / Department"));
        program.setDetail(Columns.MODE_OF_DELIVERY, first(row, Columns.MODE_OF_DELIVERY, "Delivery Mode"));
        program.setDetail(Columns.PROGRAM_TYPE, first(row, "Program Type"));
        program.setDetail(Columns.DESCRIPTION, first(row, "Excerpt"));
        program.setDetail(Columns.DEGREE, first(row, "Degree"));
        if (program.getId().isBlank() || program.getId().contains(" ")) {
            program.setDetail(Columns.PROGRAM_ID, generatedId(url.isBlank() ? name : url));
        }
        return program;
    }

    /** Stable id for programs whose site publishes none: prefix plus 10 hex digits of SHA-1(url). */
    public String generatedId(String key) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-1");
            byte[] digest = sha.digest((key == null ? "" : key.trim().toLowerCase()).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(idPrefix());
            for (int i = 0; hex.length() < idPrefix().length() + 10; i++) {
                hex.append(String.format("%02X", digest[i]));
            }
            return hex.substring(0, idPrefix().length() + 10);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-1 is not available", ex);
        }
    }

    protected static String first(Map<String, String> row, String... columns) {
        for (String column : columns) {
            String value = row.get(column);
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }

    /** "Computer Science (M.Sc., Thesis)" → "M.Sc., Thesis". Empty when there is no trailing group. */
    public static String parenthetical(String name) {
        Matcher matcher = PARENTHESES.matcher(name == null ? "" : name.trim());
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    public static String withoutParenthetical(String name) {
        return name == null ? "" : PARENTHESES.matcher(name.trim()).replaceAll("").trim();
    }

    protected static String specializationOf(String title) {
        String base = withoutParenthetical(title);
        Matcher in = Pattern.compile("(?i)^(?:master|doctor|graduate (?:certificate|diploma))[^,]*?\\b(?:in|of)\\s+(.+)$").matcher(base);
        return in.find() ? in.group(1).trim() : base;
    }

    protected static String degreeOf(String title) {
        String inside = parenthetical(title);
        if (!inside.isEmpty()) {
            return inside;
        }
        Matcher degree = Pattern.compile("(?i)^((?:master|doctor|graduate (?:certificate|diploma))(?: of [A-Z][a-z]+)*)").matcher(title.trim());
        return degree.find() ? degree.group(1) : "";
    }

    private static String opening(String text, int limit) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        if (trimmed.length() <= limit) {
            return trimmed;
        }
        int cut = trimmed.lastIndexOf(' ', limit);
        return trimmed.substring(0, cut > 0 ? cut : limit) + "…";
    }
}
