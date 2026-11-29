package finder.sources.alberta;

import finder.crawl.Columns;
import finder.crawl.Program;
import finder.sources.UniversitySource;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * University of Alberta. The graduate program finder is rendered in the browser, so the listing
 * HTML carries no program links; this adapter refreshes the known program pages and normalizes the
 * group's earlier export, where Alberta stores the degree and the subject in separate columns.
 */
public final class AlbertaSource extends UniversitySource {
    @Override public String id() { return "alberta"; }
    @Override public String name() { return "University of Alberta"; }
    @Override public String shortName() { return "Alberta"; }
    @Override public String location() { return "Edmonton, AB"; }
    @Override public String listingUrl() { return "https://www.ualberta.ca/en/graduate-programs/index.html"; }
    @Override public String idPrefix() { return "UA"; }
    @Override public boolean listingIsCrawlable() { return false; }

    @Override
    public String crawlerDescription() {
        return "HTTP refresh of known program pages (listing is rendered by JavaScript)";
    }

    @Override
    public Pattern programLinkPattern() {
        return Pattern.compile("ualberta\\.ca/en/graduate-programs/(?!index)[a-z0-9-]+\\.html$");
    }

    /**
     * "Master of Science" + "Biochemistry" becomes "Master of Science in Biochemistry".
     * When the degree already names the subject ("Master of Accounting" / "Accounting") the degree
     * alone is used, and combined degrees keep the subject first.
     */
    @Override
    public Program fromCombinedRow(Map<String, String> row) {
        String degree = first(row, "Degree");
        // French degree titles carry the English title in parentheses: use the English one in the name.
        String englishDegree = parenthetical(degree).isEmpty() ? degree : parenthetical(degree);
        String subject = first(row, Columns.PROGRAM_NAME);
        String name;
        if (englishDegree.isEmpty()) {
            name = subject;
        } else if (englishDegree.toLowerCase(Locale.ROOT).contains(subject.toLowerCase(Locale.ROOT))) {
            name = englishDegree;
        } else if (englishDegree.contains(",")) {
            name = subject + " (" + englishDegree + ")";
        } else {
            name = englishDegree + " in " + subject;
        }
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
