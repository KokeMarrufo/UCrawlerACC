package finder.universities;

import finder.crawl.Columns;
import finder.crawl.Program;
import finder.rank.WeightModel;
import finder.regex.PatternFinder;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The comparable facts about one program, normalised across universities whose catalogs publish
 * different columns. Anything a catalog does not publish is null / UNKNOWN, never guessed.
 * Deadlines come from the catalog when it has a deadline column, otherwise from the regex
 * deadline extractor run over the saved page.
 */
public record ProgramProfile(
        String docId,
        String universityId,
        Level level,
        Format format,
        Delivery delivery,
        Double tuitionDomestic,
        Double tuitionInternational,
        LocalDate domesticDeadline,
        LocalDate internationalDeadline,
        List<LocalDate> pageDeadlines,
        Double months,
        Double offerRate) {

    public enum Level {
        MASTER("Master's"), DOCTORAL("Doctoral"), CERTIFICATE("Certificate / diploma");

        private final String label;

        Level(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public enum Format {
        COURSE("Course-based"), THESIS("Thesis / research"), BOTH("Course or thesis option"), UNKNOWN("Not published");

        private final String label;

        Format(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** Whether a program in this format satisfies someone who asked for {@code wanted}. */
        public boolean satisfies(Format wanted) {
            return wanted == null || wanted == UNKNOWN || wanted == BOTH || this == wanted || this == BOTH;
        }
    }

    public enum Delivery {
        IN_PERSON("In person"), ONLINE("Online"), HYBRID("Hybrid / flexible"), UNKNOWN("Not published");

        private final String label;

        Delivery(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public static ProgramProfile of(Program program, SearchDocument document) {
        String name = program.getName() + " " + program.getDetail(Columns.DEGREE);
        String text = document == null ? "" : document.text();
        Level level = level(name);
        String catalogFormat = program.getDetail(Columns.PROGRAM_COMPONENTS) + " " + program.getDetail(Columns.PROGRAM_TYPE);
        if (catalogFormat.isBlank()) {
            catalogFormat = program.getName();
        }
        List<LocalDate> fromPage = new ArrayList<>();
        for (PatternFinder.Dated deadline : PatternFinder.deadlines(text)) {
            if (deadline.date() != null) {
                fromPage.add(deadline.date());
            }
        }
        return new ProgramProfile(
                program.getId(),
                program.getUniversityId(),
                level,
                format(catalogFormat, text, level),
                delivery(program.getDetail(Columns.MODE_OF_DELIVERY)),
                tuition(program, false),
                tuition(program, true),
                PatternFinder.parseDate(program.getDetail(Columns.CANADIAN_DEADLINE)),
                PatternFinder.parseDate(program.getDetail(Columns.INTERNATIONAL_DEADLINE)),
                List.copyOf(fromPage),
                WeightModel.parseMonths(program.getDetail(Columns.MIN_TIME)),
                WeightModel.offerRate(program));
    }

    public Double tuition(boolean international) {
        return international ? tuitionInternational : tuitionDomestic;
    }

    /**
     * The application deadline that applies on {@code today}: the catalog date when there is one,
     * otherwise the earliest page deadline still ahead, otherwise the latest one already passed.
     */
    public Deadline deadline(boolean international, LocalDate today) {
        LocalDate fromCatalog = international ? internationalDeadline : domesticDeadline;
        if (fromCatalog == null) {
            fromCatalog = international ? domesticDeadline : internationalDeadline;
        }
        if (fromCatalog != null) {
            return new Deadline(fromCatalog, "catalog", !fromCatalog.isBefore(today));
        }
        LocalDate upcoming = null;
        LocalDate latestPast = null;
        for (LocalDate date : pageDeadlines) {
            if (!date.isBefore(today)) {
                if (upcoming == null || date.isBefore(upcoming)) {
                    upcoming = date;
                }
            } else if (latestPast == null || date.isAfter(latestPast)) {
                latestPast = date;
            }
        }
        if (upcoming != null) {
            return new Deadline(upcoming, "found on the page", true);
        }
        if (latestPast != null) {
            return new Deadline(latestPast, "found on the page", false);
        }
        return null;
    }

    public record Deadline(LocalDate date, String source, boolean open) {}

    /**
     * True when the catalog deadline has passed for domestic and international applicants alike, so
     * the portal refuses new applications. A past date found only in the page text is not enough:
     * pages often still show last year's dates, so that case is a warning, not a block.
     */
    public boolean closed(LocalDate today) {
        Deadline domestic = deadline(false, today);
        Deadline international = deadline(true, today);
        return domestic != null && international != null && "catalog".equals(domestic.source())
                && "catalog".equals(international.source()) && !domestic.open() && !international.open();
    }

    static Level level(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.contains("doctor") || lower.matches(".*\\bph\\.?\\s?d\\b.*") || lower.contains("dphil")
                || lower.matches(".*\\b(edd|ed\\.d|dma|dsc|dnp)\\b.*")) {
            return Level.DOCTORAL;
        }
        if (lower.contains("certificate") || lower.contains("diploma") || lower.contains("microcredential")) {
            return Level.CERTIFICATE;
        }
        return Level.MASTER;
    }

    /**
     * Reads the catalog's components / program-type text: "Coursework + Thesis required" is
     * thesis, "Coursework only", "Non-Thesis" or "Coursework + Major Research Paper" is course,
     * and "Course Based or Thesis Based" or "Coursework + Options" offers both. When the catalog
     * says nothing, "thesis-based" / "course-based" on the page decides; doctoral programs default
     * to research.
     */
    static Format format(String catalog, String pageText, Level level) {
        String lower = catalog == null ? "" : catalog.toLowerCase(Locale.ROOT);
        boolean thesis = lower.matches("(?s).*\\b(thesis|dissertation)\\b.*") && !lower.contains("non-thesis");
        boolean course = lower.contains("course") || lower.contains("non-thesis") || lower.contains("project")
                || lower.contains("practicum") || lower.contains("internship") || lower.contains("co-op")
                || lower.contains("professional") || lower.contains("essay") || lower.contains("research paper")
                || lower.contains("placement");
        boolean either = lower.contains(" or ") || lower.contains("options");
        if (either && (thesis || course)) {
            return Format.BOTH;
        }
        if (thesis) {
            return Format.THESIS;
        }
        if (course) {
            return Format.COURSE;
        }
        String page = pageText == null ? "" : pageText.toLowerCase(Locale.ROOT);
        boolean pageThesis = page.contains("thesis-based") || page.contains("thesis based") || page.contains("thesis option");
        boolean pageCourse = page.contains("course-based") || page.contains("course based");
        if (pageThesis && pageCourse) {
            return Format.BOTH;
        }
        if (pageThesis || pageCourse) {
            return pageThesis ? Format.THESIS : Format.COURSE;
        }
        return level == Level.DOCTORAL ? Format.THESIS : Format.UNKNOWN;
    }

    static Delivery delivery(String mode) {
        String lower = mode == null ? "" : mode.toLowerCase(Locale.ROOT);
        if (lower.isBlank()) {
            return Delivery.UNKNOWN;
        }
        boolean online = lower.contains("online") || lower.contains("distance") || lower.contains("remote");
        boolean campus = lower.contains("person") || lower.contains("campus") || lower.contains("on-site")
                || lower.contains("onsite");
        if (lower.contains("hybrid") || lower.contains("blended") || lower.contains("flexible") || (online && campus)) {
            return Delivery.HYBRID;
        }
        if (online) {
            return Delivery.ONLINE;
        }
        return campus ? Delivery.IN_PERSON : Delivery.UNKNOWN;
    }

    static Double tuition(Program program, boolean international) {
        String perYear = program.getDetail(international ? "Tuition per Year International" : "Tuition per Year Domestic");
        Double value = WeightModel.parseMoney(perYear);
        if (value == null) {
            value = WeightModel.parseMoney(WeightModel.firstYearTuition(program, international));
        }
        return value;
    }
}
