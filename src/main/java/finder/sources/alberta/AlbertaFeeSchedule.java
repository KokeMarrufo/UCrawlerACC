package finder.sources.alberta;

import finder.crawl.Columns;
import finder.crawl.Program;
import finder.sources.ScrapeText;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the Faculty of Graduate and Postdoctoral Studies "Instructional Fees" pages, one for
 * domestic and one for international students, and gives each program its standard rate.
 *
 * <p>Each page has one section per admission cohort ("For international students admitted in
 * Fall 2026 until Summer 2027:"), and each section two tables:
 * <ul>
 *   <li>"(1) Thesis-Based Programs with Standard Fees": a full-time yearly program fee;</li>
 *   <li>"(2) Course-Based Programs with Standard Fees": a cost per credit.</li>
 * </ul>
 * The section for the newest cohort is used (the most recent year after "admitted in"; sections
 * "prior to" a date are older by definition). A thesis-based program gets the yearly fee, a
 * course- or practicum-based program the per-credit rate, and a program offered both ways gets both.
 *
 * <p>Limitation: Alberta keeps its list of programs with non-standard fees (the MBA, for example)
 * in a linked Google Doc that the crawler cannot read, so those programs are given the standard
 * rate too. The report says so on every run.
 */
public final class AlbertaFeeSchedule {
    public static final String DOMESTIC_URL =
            "https://www.ualberta.ca/en/graduate-studies/fees-funding/tuition-fees/instructional-fees-domestic.html";
    public static final String INTERNATIONAL_URL =
            "https://www.ualberta.ca/en/graduate-studies/fees-funding/tuition-fees/instructional-fees-international.html";

    private static final Pattern COHORT = Pattern.compile("(?is)<h3\\b[^>]*>([^<]*admitted[^<]*)</h3>");
    private static final Pattern YEAR = Pattern.compile("\\b(?:19|20)\\d{2}\\b");
    private static final Pattern THESIS_TABLE = Pattern.compile("(?i)Thesis-Based Programs with Standard Fees");
    private static final Pattern COURSE_TABLE = Pattern.compile("(?i)Course-Based Programs with Standard Fees");
    private static final Pattern TABLE_END = Pattern.compile("(?i)</table>");

    private AlbertaFeeSchedule() {}

    /** The standard rates of one cohort; either may be empty. */
    public record Rates(String cohort, String thesisPerYear, String coursePerCredit) {
        public boolean isEmpty() {
            return thesisPerYear.isEmpty() && coursePerCredit.isEmpty();
        }
    }

    /** The newest cohort's standard rates on one Instructional Fees page. */
    public static Rates parse(String html) {
        if (html == null) {
            return new Rates("", "", "");
        }
        Matcher heading = COHORT.matcher(html);
        int bestStart = -1;
        int bestEnd = -1;
        int bestYear = Integer.MIN_VALUE;
        String bestCohort = "";
        int previousStart = -1;
        String previousCohort = "";
        int previousYear = 0;
        while (true) {
            boolean found = heading.find();
            if (previousStart >= 0) {
                int end = found ? heading.start() : html.length();
                if (previousYear > bestYear) {
                    bestYear = previousYear;
                    bestStart = previousStart;
                    bestEnd = end;
                    bestCohort = previousCohort;
                }
            }
            if (!found) {
                break;
            }
            previousStart = heading.end();
            previousCohort = ScrapeText.text(heading.group(1));
            previousYear = cohortYear(previousCohort);
        }
        if (bestStart < 0) {
            return new Rates("", "", "");
        }
        String section = html.substring(bestStart, bestEnd);
        return new Rates(bestCohort,
                rate(ScrapeText.between(section, THESIS_TABLE, TABLE_END), "full-time yearly program fee"),
                rate(ScrapeText.between(section, COURSE_TABLE, TABLE_END), "cost per credit"));
    }

    /** "admitted in Fall 2026 until Summer 2027" → 2026; "prior to Fall 2020" ranks below every dated cohort. */
    static int cohortYear(String heading) {
        String lower = heading.toLowerCase(Locale.ROOT);
        if (lower.contains("prior to")) {
            return -1;
        }
        int at = lower.indexOf("admitted");
        Matcher year = YEAR.matcher(at < 0 ? heading : heading.substring(at));
        return year.find() ? Integer.parseInt(year.group()) : 0;
    }

    private static String rate(String table, String label) {
        for (List<String> row : ScrapeText.rows(table)) {
            if (row.size() >= 2 && row.get(0).toLowerCase(Locale.ROOT).startsWith(label)) {
                return ScrapeText.money(row.get(1));
            }
        }
        return "";
    }

    /**
     * Gives one program the rates for its program type. Only empty cells are filled; returns how many.
     */
    public static int apply(Program program, Rates domestic, Rates international) {
        String type = program.getDetail(Columns.PROGRAM_TYPE).toLowerCase(Locale.ROOT);
        int filled = 0;
        if (type.contains("thesis")) {
            filled += ScrapeText.fill(program, Columns.TUITION_YEAR_DOMESTIC, domestic.thesisPerYear());
            filled += ScrapeText.fill(program, Columns.TUITION_YEAR_INTERNATIONAL, international.thesisPerYear());
        }
        if (type.contains("course") || type.contains("practicum")) {
            filled += ScrapeText.fill(program, Columns.TUITION_CREDIT_DOMESTIC, domestic.coursePerCredit());
            filled += ScrapeText.fill(program, Columns.TUITION_CREDIT_INTERNATIONAL, international.coursePerCredit());
        }
        return filled;
    }
}
