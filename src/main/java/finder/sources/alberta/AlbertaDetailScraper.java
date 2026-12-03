package finder.sources.alberta;

import finder.crawl.Columns;
import finder.crawl.Program;
import finder.sources.ScrapeText;
import finder.sources.UniversitySource;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Reads one University of Alberta program page ({@code /en/graduate-programs/<slug>.html}), which
 * is plain HTML. The scraper fills in what the listing card does not have:
 * <ul>
 *   <li>the banner {@code <h1>} title ("Master of Accounting (Business)");</li>
 *   <li>the "Additional information" box, a list of {@code <dt>Label:</dt> value} pairs: Faculty,
 *       Delivery Mode, Program Type, Degree Level;</li>
 *   <li>the first paragraph under "Why study this program?";</li>
 *   <li>the "Length of Program" section, where the maximum completion time is written out
 *       ("… as set by the Faculty of Graduate and Postdoctoral Studies is six years");</li>
 *   <li>a minimum GPA and English test scores when the page states them.</li>
 * </ul>
 * Values on the page replace the listing's, because the page is the program's own record.
 */
public final class AlbertaDetailScraper {
    private static final Pattern H1 = Pattern.compile("(?is)<h1\\b[^>]*>(.*?)</h1>");
    private static final Pattern WHY = Pattern.compile("(?i)Why study this program\\?\\s*</h3>");
    private static final Pattern NEXT_HEADING = Pattern.compile("(?i)<h[23]\\b|class=\"col side-title\"");
    private static final Pattern LENGTH = Pattern.compile("(?i)Length of Program\\s*</h2>");
    private static final Pattern SECTION_END = Pattern.compile("(?i)<h2\\b|class=\"accordion-item\"");
    private static final Pattern MAX_TIME = Pattern.compile(
            "(?i)maximum time[^.]*?\\bis\\s+((?:\\d+(?:\\.\\d)?|one|two|three|four|five|six|seven|eight|nine|ten)\\s+years?)");
    private static final Pattern GPA = Pattern.compile(
            "(?i)(?:grade point average|GPA)(?:\\s*\\(GPA\\))?\\s+of\\s+(?:at least\\s+)?(\\d\\.\\d{1,2})");

    private AlbertaDetailScraper() {}

    /**
     * Fills {@code program} (the listing card's row, or null) from the program page and returns it.
     * Returns null when neither the listing nor the page names the program.
     */
    public static Program scrape(String url, String html, Program program, UniversitySource source) {
        if (program == null) {
            String title = ScrapeText.text(ScrapeText.first(H1, html));
            if (title.isEmpty() || title.toLowerCase(Locale.ROOT).contains("not found")) {
                return null;
            }
            program = new Program(UniversitySource.withoutParenthetical(title), title, field(html, "Faculty"), url);
            program.setUniversityId(source.id());
            program.setDetail(Columns.PROGRAM_ID, source.generatedId(url + "|" + title));
        }
        if (html == null || html.isEmpty()) {
            return program;
        }
        set(program, Columns.ACADEMIC_UNIT, field(html, "Faculty"));
        set(program, Columns.MODE_OF_DELIVERY, field(html, "Delivery Mode"));
        set(program, Columns.PROGRAM_TYPE,
                AlbertaSource.mergeTypes(program.getDetail(Columns.PROGRAM_TYPE), field(html, "Program Type")));
        if (program.getDetail(Columns.DEGREE).isEmpty()) {
            set(program, Columns.DEGREE, field(html, "Degree Level"));
        }
        set(program, Columns.DESCRIPTION,
                ScrapeText.shorten(ScrapeText.firstParagraph(ScrapeText.between(html, WHY, NEXT_HEADING)), 600));
        String length = ScrapeText.text(ScrapeText.between(html, LENGTH, SECTION_END));
        set(program, Columns.MAX_TIME, ScrapeText.digits(ScrapeText.first(MAX_TIME, length)));
        String text = ScrapeText.text(html);
        String gpa = ScrapeText.first(GPA, text);
        if (!gpa.isEmpty()) {
            set(program, Columns.ADMISSION_AVERAGE, gpa + " GPA");
        }
        set(program, Columns.ENGLISH_REQUIREMENT, ScrapeText.englishTests(text));
        return program;
    }

    /** The value after {@code <dt>Label:</dt>} in the Additional information box, or empty. */
    static String field(String html, String label) {
        Pattern pattern = Pattern.compile("(?is)<dt>\\s*" + Pattern.quote(label) + "\\s*:?\\s*</dt>(.*?)(?=</p>|<dt>|</dd>|</div>)");
        return ScrapeText.text(ScrapeText.first(pattern, html));
    }

    private static void set(Program program, String column, String value) {
        if (value != null && !value.isBlank()) {
            program.setDetail(column, value);
        }
    }
}
