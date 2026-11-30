package finder.sources.toronto;

import finder.crawl.Columns;
import finder.crawl.Program;
import finder.sources.UniversitySource;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * University of Toronto, School of Graduate Studies. The program index at
 * {@code sgs.utoronto.ca/programs/} is server-rendered, so the shared HTTP crawler discovers
 * program pages directly from it.
 */
public final class TorontoSource extends UniversitySource {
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
