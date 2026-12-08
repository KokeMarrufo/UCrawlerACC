package finder.sources.mcgill;

import finder.crawl.Columns;
import finder.crawl.Program;
import finder.sources.UniversitySource;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Graduate program source adapter for McGill University.
 * Since the program listing is dynamically rendered by JavaScript,
 * this adapter refreshes known program pages and normalizes degree
 * and program type information from combined rows and crawled pages.
 */
public final class McGillSource extends UniversitySource {

    private static final String CERTIFICATE_KEYWORD = "graduate certificate";

    private static final Pattern PROGRAM_LINK_PATTERN = Pattern.compile(
            "^https?://(?:www\\.)?mcgill\\.ca/"
            + "gradapplicants/programs?/"
            + "[a-z0-9-]+/?(?:\\?[^#]*)?(?:#.*)?$"
    );

    @Override
    public String id() {
        return "mcgill";
    }

    @Override
    public String name() {
        return "McGill University";
    }

    @Override
    public String shortName() {
        return "McGill";
    }

    @Override
    public String location() {
        return "Montréal, QC";
    }

    @Override
    public String listingUrl() {
        return "https://www.mcgill.ca/gradapplicants/programs";
    }

    @Override
    public String idPrefix() {
        return "MG";
    }

    @Override
    public boolean listingIsCrawlable() {
        return false;
    }

    @Override
    public String crawlerDescription() {
        return "HTTP refresh of known program pages "
                + "(search results are rendered by JavaScript)";
    }

    @Override
    public Pattern programLinkPattern() {
        return PROGRAM_LINK_PATTERN;
    }

    /**
     * Builds a McGill program object from a combined CSV row
     * while preserving existing catalog fields and stable program IDs.
     */
    @Override
    public Program fromCombinedRow(Map<String, String> row) {
        Program rawRecord = super.fromCombinedRow(row);
        String rawTitle = rawRecord.getName();

        Program entry = new Program(
                withoutParenthetical(rawTitle),
                rawTitle,
                rawRecord.getFaculty(),
                rawRecord.getUrl()
        );

        entry.setUniversityId(id());
        copyStoredColumns(rawRecord, entry);
        populateDegreeAndCategory(entry, rawTitle);

        String compositeKey = rawRecord.getUrl() + "|" + rawTitle;
        entry.setDetail(Columns.PROGRAM_ID, generatedId(compositeKey));

        return entry;
    }

    /**
     * Parses a fetched program detail page and supplements
     * its degree and program type information.
     */
    @Override
    public Program extractProgram(String url, String html) {
        Program parsed = super.extractProgram(url, html);
        if (parsed == null) {
            return null;
        }

        String title = parsed.getName();
        String leadingSegment = extractDegreePrefix(title);
        if (!leadingSegment.isEmpty()) {
            parsed.setDetail(Columns.DEGREE, leadingSegment);
        }

        populateDegreeAndCategory(parsed, title);
        return parsed;
    }

    private static void copyStoredColumns(Program source, Program target) {
        for (String colName : Columns.stored()) {
            target.setDetail(colName, source.getDetail(colName));
        }
    }

    private static String extractDegreePrefix(String title) {
        String enclosed = parenthetical(title);
        int sepIndex = enclosed.indexOf(',');
        return sepIndex > 0 ? enclosed.substring(0, sepIndex).trim() : "";
    }

    /**
     * Fills missing degree and program type fields with inferred
     * values without overwriting existing valid information.
     */
    private static void populateDegreeAndCategory(Program target, String rawTitle) {
        String enclosed = parenthetical(rawTitle);
        int commaPos = enclosed.indexOf(',');

        String inferredDegree = (commaPos > 0)
                ? enclosed.substring(0, commaPos).trim()
                : enclosed;

        String inferredCategory = (commaPos > 0)
                ? enclosed.substring(commaPos + 1).trim()
                : "";

        boolean matchesCertificate = rawTitle
                .toLowerCase(Locale.ROOT)
                .contains(CERTIFICATE_KEYWORD);

        if (matchesCertificate) {
            inferredDegree = "Graduate Certificate";
            inferredCategory = "Graduate Certificate";
        }

        if (target.getDetail(Columns.DEGREE).isBlank() && !inferredDegree.isBlank()) {
            target.setDetail(Columns.DEGREE, inferredDegree);
        }

        if (target.getDetail(Columns.PROGRAM_TYPE).isBlank() && !inferredCategory.isBlank()) {
            target.setDetail(Columns.PROGRAM_TYPE, inferredCategory);
        }
    }
}
