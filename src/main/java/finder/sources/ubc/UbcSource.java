package finder.sources.ubc;

import finder.crawl.CrawlReport;
import finder.crawl.DriverConfig;
import finder.crawl.Program;
import finder.sources.CrawlContext;
import finder.sources.UniversitySource;

import java.util.List;
import java.util.regex.Pattern;

/**
 * University of British Columbia. Discovery uses the Selenium crawler when a ChromeDriver is
 * configured or Chrome is installed so Selenium Manager can supply one (see {@link DriverConfig});
 * without either it falls back to the shared HTTP crawl of the listing page, which finds the same
 * program URLs but not the dropdown-filtered detail fields.
 */
public final class UbcSource extends UniversitySource {
    @Override public String id() { return "ubc"; }
    @Override public String name() { return "University of British Columbia"; }
    @Override public String shortName() { return "UBC"; }
    @Override public String location() { return "Vancouver, BC"; }
    @Override public String listingUrl() { return UbcSeleniumCrawler.LISTING_URL; }
    @Override public String idPrefix() { return "UB"; }

    @Override
    public Pattern programLinkPattern() {
        return Pattern.compile("grad\\.ubc\\.ca/prospective-students/graduate-degree-programs/(master|doctor|graduate-certificate)[a-z0-9-]+$");
    }

    @Override
    public String crawlerDescription() {
        String driver = DriverConfig.resolve();
        if (driver == null) {
            return "Selenium crawler (no ChromeDriver and no Chrome: HTTP listing crawl fallback)";
        }
        return DriverConfig.usesSeleniumManager(driver)
                ? "Selenium crawler with faculty and degree filters (driver from Selenium Manager)"
                : "Selenium crawler with faculty and degree filters";
    }

    @Override
    public List<Program> discover(CrawlContext context, CrawlReport report) {
        String driver = DriverConfig.resolve();
        if (driver == null) {
            report.note("No ChromeDriver is configured and Chrome is not installed, so UBC discovery uses the HTTP listing crawl.");
            report.method(CrawlReport.METHOD_HTTP_FALLBACK);
            return super.discover(context, report);
        }
        report.method(CrawlReport.METHOD_SELENIUM);
        boolean headless = Boolean.parseBoolean(System.getProperty("finder.headless", "true"));
        return UbcSeleniumCrawler.crawl(driver, headless, context.pagesDir(), context.maxPages(), context.cancelled(),
                report, context.log());
    }
}
