package finder.sources.mcgill;

import finder.crawl.Columns;
import finder.crawl.Program;
import finder.sources.UniversitySource;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * McGill University, Graduate and Postdoctoral Studies. The program search loads its results
 * with JavaScript, so this adapter refreshes known program pages. McGill redirects older
 * {@code /programs/<slug>} links to {@code /program/<slug>}; the fetcher follows the redirect and
 * the snapshot records the final URL.
 */
public final class McGillSource extends UniversitySource {
    @Override public String id() { return "mcgill"; }
    @Override public String name() { return "McGill University"; }
    @Override public String shortName() { return "McGill"; }
    @Override public String location() { return "Montréal, QC"; }
    @Override public String listingUrl() { return "https://www.mcgill.ca/gradapplicants/programs"; }
    @Override public String idPrefix() { return "MG"; }
    @Override public boolean listingIsCrawlable() { return false; }

    @Override
    public String crawlerDescription() {
        return "HTTP refresh of known program pages (search results are rendered by JavaScript)";
    }

    @Override
    public Pattern programLinkPattern() {
        return Pattern.compile("mcgill\\.ca/gradapplicants/programs?/[a-z0-9-]+$");
    }

    /** "Computer Science (M.Sc., Thesis)": degree is the part before the comma, type the part after. */
    @Override
    public Program fromCombinedRow(Map<String, String> row) {
        Program base = super.fromCombinedRow(row);
        Program program = new Program(withoutParenthetical(base.getName()), base.getName(), base.getFaculty(), base.getUrl());
        program.setUniversityId(id());
        for (String column : Columns.stored()) {
            program.setDetail(column, base.getDetail(column));
        }
        String inside = parenthetical(base.getName());
        int comma = inside.indexOf(',');
        program.setDetail(Columns.DEGREE, comma > 0 ? inside.substring(0, comma).trim() : inside);
        if (program.getDetail(Columns.PROGRAM_TYPE).isEmpty() && comma > 0) {
            program.setDetail(Columns.PROGRAM_TYPE, inside.substring(comma + 1).trim());
        }
        program.setDetail(Columns.PROGRAM_ID, generatedId(base.getUrl() + "|" + base.getName()));
        return program;
    }
}
