package finder.sources.windsor;

import finder.crawl.Columns;
import finder.crawl.Program;
import finder.sources.UniversitySource;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * University of Windsor, Faculty of Graduate Studies. The program list at
 * {@code /graduate-studies/350/graduate-programs} links each program as
 * {@code /graduate-studies/<node>/<slug>}; the same URL shape is also used for news and term
 * dates, which the skip pattern removes.
 */
public final class WindsorSource extends UniversitySource {
    @Override public String id() { return "windsor"; }
    @Override public String name() { return "University of Windsor"; }
    @Override public String shortName() { return "Windsor"; }
    @Override public String location() { return "Windsor, ON"; }
    @Override public String listingUrl() { return "https://www.uwindsor.ca/graduate-studies/350/graduate-programs"; }
    @Override public String idPrefix() { return "UW"; }

    @Override
    public Pattern programLinkPattern() {
        return Pattern.compile("uwindsor\\.ca/graduate-studies/\\d{3,4}/[a-z0-9-]+$");
    }

    @Override
    public Pattern skipLinkPattern() {
        return Pattern.compile("/(\\d+/)?(graduate-programs|admission-requirements|apply|future-students-faq|scholarships-and-awards"
                + "|last-day[a-z0-9-]*|final-exam[a-z0-9-]*|[a-z0-9-]*fees-are-due[a-z0-9-]*)$");
    }

    /** "Applied Computing (MAC)": the subject is the specialization and the abbreviation is the degree. */
    @Override
    public Program fromCombinedRow(Map<String, String> row) {
        Program base = super.fromCombinedRow(row);
        Program program = new Program(withoutParenthetical(base.getName()), base.getName(), base.getFaculty(), base.getUrl());
        program.setUniversityId(id());
        for (String column : Columns.stored()) {
            program.setDetail(column, base.getDetail(column));
        }
        program.setDetail(Columns.DEGREE, parenthetical(base.getName()));
        // Two Windsor programs can share one page, so the id hashes the URL and the name together.
        program.setDetail(Columns.PROGRAM_ID, generatedId(base.getUrl() + "|" + base.getName()));
        return program;
    }
}
