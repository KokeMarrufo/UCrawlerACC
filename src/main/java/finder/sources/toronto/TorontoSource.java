package finder.sources.toronto;

import finder.crawl.Columns;
import finder.crawl.Program;
import finder.sources.UniversitySource;

import java.util.Map;
import java.util.List;
import java.nio.file.Path;
import java.io.IOException;
import finder.sources.CrawlContext;
import finder.crawl.CrawlReport;
import finder.crawl.CsvWriter;
import java.util.regex.Pattern;

/**
 * University of Toronto, School of Graduate Studies. The program index at
 * {@code sgs.utoronto.ca/programs/} is server-rendered, so the shared HTTP crawler discovers
 * program pages directly from it.
 */
public final class TorontoSource extends UniversitySource {
    @Override
    public int refreshPages(List<Program> programs,CrawlContext context,CrawlReport report) {
        new TorontoCrawler().refresh(programs,context,report);
        return 0; // Toronto's refresh saves snapshots only; the CSV fields are kept as they are
    }

    @Override
    public void saveCatalog(List<Program> programs,Path csv) throws IOException {
        // Keep the original Toronto schema when discovery appends a new program.
        List<String> columns=new java.util.ArrayList<>(Columns.LISTING);
        columns.addAll(Columns.DETAIL);
        CsvWriter.save(programs,csv,columns);
    }

    @Override
    public String crawlerDescription() {
        return "HTTP discovery; Toronto refresh groups shared URLs and parses main content with Jsoup";
    }

    @Override public String id() { return "toronto"; }
    @Override public String name() { return "University of Toronto"; }
    @Override public String shortName() { return "U of T"; }
    @Override public String location() { return "Toronto, ON"; }
    @Override public String listingUrl() { return "https://www.sgs.utoronto.ca/programs/"; }
    @Override public String idPrefix() { return "UT"; }

    @Override
    public Pattern programLinkPattern() {
        return Pattern.compile("sgs\\.utoronto\\.ca/programs/[a-z0-9-]+$");
    }

    @Override
    public Program fromCombinedRow(Map<String, String> row) {
        Program program = super.fromCombinedRow(row);
        program.setDetail(Columns.DEGREE, parenthetical(program.getName()));
        return program;
    }
}
