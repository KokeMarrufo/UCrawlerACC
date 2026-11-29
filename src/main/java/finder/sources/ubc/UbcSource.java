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
 * configured (see {@link DriverConfig}); without one it falls back to the shared HTTP crawl of the
 * listing page, which finds the same program URLs but not the dropdown-filtered detail fields.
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
        return DriverConfig.resolve() == null
                ? "Selenium crawler (ChromeDriver not configured: HTTP listing crawl fallback)"
                : "Selenium crawler with faculty and degree filters";
    }

    @Override
    public List<Program> discover(CrawlContext context, CrawlReport report) {
        String driver = DriverConfig.resolve();
        if (driver == null) {
            report.note("ChromeDriver is not configured, so UBC discovery uses the HTTP listing crawl.");
            return super.discover(context, report);
        }
        boolean headless = Boolean.parseBoolean(System.getProperty("finder.headless", "true"));
        return UbcSeleniumCrawler.crawl(driver, headless, context.pagesDir(), report, context.log());
    }
}
