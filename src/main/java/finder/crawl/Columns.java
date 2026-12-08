package finder.crawl;

import java.util.ArrayList;
import java.util.List;

/**
 * The shared catalog schema. Every university source writes and reads these columns,
 * so the loader, the index and the portal never depend on a particular crawler
 * (and never pull Selenium onto the classpath just to know a column name).
 */
public final class Columns {
    private Columns() {}

    public static final String SPECIALIZATION = "Specialization";
    public static final String PROGRAM_NAME = "Program Name";
    public static final String FACULTY = "Faculty";
    public static final String URL = "URL";

    public static final String PROGRAM_ID = "Program ID";
    public static final String ACADEMIC_UNIT = "Academic Unit";
    public static final String MODE_OF_DELIVERY = "Mode of Delivery";
    public static final String PROGRAM_COMPONENTS = "Program Components";
    public static final String TUITION_DOMESTIC = "Tuition Domestic (First Year)";
    public static final String TUITION_INTERNATIONAL = "Tuition International (First Year)";
    public static final String INTAKE = "Intake";
    public static final String CANADIAN_DEADLINE = "Canadian Application Deadline";
    public static final String INTERNATIONAL_DEADLINE = "International Application Deadline";
    public static final String APPLICATIONS = "Applications";
    public static final String OFFERS = "Offers";
    public static final String MIN_TIME = "Min Time to Completion";
    public static final String MAX_TIME = "Max Time to Completion";
    public static final String APPLICATION_OPEN_DATE = "Application Open Date";

    public static final String DEGREE = "Degree";
    public static final String PROGRAM_TYPE = "Program Type";
    public static final String DESCRIPTION = "Description";
    public static final String TUITION_YEAR_DOMESTIC = "Tuition per Year Domestic";
    public static final String TUITION_YEAR_INTERNATIONAL = "Tuition per Year International";
    public static final String TUITION_CREDIT_DOMESTIC = "Tuition per Credit Domestic";
    public static final String TUITION_CREDIT_INTERNATIONAL = "Tuition per Credit International";
    public static final String ADMISSION_AVERAGE = "Minimum Admission Average";
    public static final String ENGLISH_REQUIREMENT = "English Requirement";

    /** Listing-table columns, in CSV order. */
    public static final List<String> LISTING = List.of(SPECIALIZATION, PROGRAM_NAME, FACULTY, URL);

    /** Detail-page columns, in CSV order. These are the 34 columns the UBC crawler extracts. */
    public static final List<String> DETAIL = List.of(
            ACADEMIC_UNIT, MODE_OF_DELIVERY, PROGRAM_COMPONENTS, PROGRAM_ID,
            TUITION_DOMESTIC, TUITION_INTERNATIONAL, "Median Funding",
            "Minimum Funding per Year", "Enrolled Students", "Graduation Rate", "Avg Years to Completion",
            INTAKE, APPLICATION_OPEN_DATE,
            CANADIAN_DEADLINE, "Canadian Transcript Deadline", "Canadian Referee Deadline",
            INTERNATIONAL_DEADLINE, "International Transcript Deadline", "International Referee Deadline",
            "Application Fee Domestic", "Application Fee International", "Installments per Year",
            "Tuition per Year Domestic", "Tuition per Year International",
            "Tuition per Credit Domestic", "Tuition per Credit International", "Student Fees (Yearly)",
            "Enrolment Year", APPLICATIONS, OFFERS, "New Registrations", "Total Enrolment",
            MIN_TIME, MAX_TIME);

    /**
     * Columns added when the group's sources were merged, plus the admission facts the Alberta
     * detail scraper reads. Universities whose pages do not publish a field leave the cell empty;
     * nothing is filled in by guesswork. Catalogs written before a column existed still load,
     * because the loader matches columns by header name.
     */
    public static final List<String> EXTRA = List.of(DEGREE, PROGRAM_TYPE, DESCRIPTION,
            ADMISSION_AVERAGE, ENGLISH_REQUIREMENT);

    /** Every column, in the order a catalog CSV is written. */
    public static List<String> all() {
        List<String> columns = new ArrayList<>(LISTING);
        columns.addAll(DETAIL);
        columns.addAll(EXTRA);
        return List.copyOf(columns);
    }

    /** Detail plus extra columns: everything stored in {@link Program#getDetail(String)}. */
    public static List<String> stored() {
        List<String> columns = new ArrayList<>(DETAIL);
        columns.addAll(EXTRA);
        return List.copyOf(columns);
    }
}
