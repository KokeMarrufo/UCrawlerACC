package finder.match;

import finder.crawl.Columns;
import finder.crawl.Program;
import finder.universities.Corpus;
import finder.universities.ProgramProfile;
import finder.universities.SearchDocument;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Side-by-side comparison of two to four programs the alumnus picked.
 *
 * <p>Each program gets one column. Each detail (university, degree type, department, format,
 * delivery, tuition, minimum time, next deadline, description) is one row, marked
 * <em>same</em> when every program has the same known value and <em>differs</em> otherwise; for
 * tuition and time the cheapest / shortest program is marked best. Keywords are the page topics
 * ({@link SimilarPrograms#topics}) split into the ones every program shares, the ones only some
 * share, and the ones unique to one program. Every pair also gets a similarity score (page and
 * name cosine, the same measure as "Same program at other universities"). Last come plain-language
 * highlights: what they have in common and where they differ.
 */
public final class ProgramComparison {
    public static final int MIN_PROGRAMS = 2;
    public static final int MAX_PROGRAMS = 4;
    static final int KEYWORDS = 8;
    static final int DESCRIPTION_CHARS = 320;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH);

    private ProgramComparison() {}

    /** One program's column. */
    public record Column(Program program, String universityName, String universityShort, ProgramProfile profile,
                         String description, List<String> keywords) {}

    /** One compared detail: a value per program, whether they all agree, and which column is best (or -1). */
    public record Row(String label, List<String> values, boolean same, int best) {
        public boolean known(int column) {
            return !values.get(column).equals(NOT_PUBLISHED);
        }
    }

    /** How alike one pair of programs is. */
    public record Pair(int first, int second, int percent, List<String> sharedTopics) {}

    /** Keywords split by how many programs have them; {@code unique.get(i)} belongs to column i only. */
    public record Keywords(List<String> shared, List<String> some, List<List<String>> unique) {}

    public record Result(List<Column> columns, List<Row> rows, Keywords keywords, List<Pair> pairs,
                         List<String> similarities, List<String> differences, String error) {
        public boolean ok() {
            return error.isEmpty();
        }

        static Result error(String message) {
            return new Result(List.of(), List.of(), new Keywords(List.of(), List.of(), List.of()), List.of(),
                    List.of(), List.of(), message);
        }
    }

    static final String NOT_PUBLISHED = "Not published";

    /** Compares the given program ids (duplicates and blanks ignored, order kept). */
    public static Result compare(Corpus corpus, List<String> ids, boolean international, LocalDate today) {
        LinkedHashSet<String> wanted = new LinkedHashSet<>();
        if (ids != null) {
            for (String id : ids) {
                if (id != null && !id.isBlank()) {
                    wanted.add(id.trim());
                }
            }
        }
        if (wanted.size() < MIN_PROGRAMS) {
            return Result.error("Pick at least two programs to compare.");
        }
        if (wanted.size() > MAX_PROGRAMS) {
            return Result.error("Compare at most " + MAX_PROGRAMS + " programs at a time.");
        }
        List<Column> columns = new ArrayList<>();
        for (String id : wanted) {
            Program program = corpus.programById(id);
            if (program == null) {
                return Result.error("We could not find program " + id + ". It may have been removed in the last crawl.");
            }
            // The same topics the program page shows, so the two pages agree.
            List<String> keywords = TopicHints.distinct(corpus.similarPrograms().topics(id, 12), KEYWORDS);
            var source = corpus.university(program.getUniversityId());
            columns.add(new Column(program, corpus.universityName(program.getUniversityId()),
                    source == null ? program.getUniversityId() : source.shortName(), corpus.profile(id),
                    description(program, corpus.document(id)), keywords));
        }

        List<Row> rows = new ArrayList<>();
        rows.add(row("University", columns, c -> c.universityName()));
        rows.add(row("Degree type", columns, ProgramComparison::degreeType));
        rows.add(row("Department / faculty", columns, ProgramComparison::department));
        rows.add(row("Format", columns, c -> c.profile() == null ? "" : known(c.profile().format().label())));
        rows.add(row("Delivery", columns, c -> c.profile() == null ? "" : known(c.profile().delivery().label())));
        rows.add(numberRow(international ? "Tuition, first year (international)" : "Tuition, first year (domestic)",
                columns, c -> c.profile() == null ? null : c.profile().tuition(international), true));
        rows.add(numberRow("Minimum time", columns, c -> c.profile() == null ? null : c.profile().months(), false));
        rows.add(row("Next deadline", columns, c -> deadline(c, international, today)));

        Keywords keywords = keywords(columns);
        List<Pair> pairs = new ArrayList<>();
        for (int i = 0; i < columns.size(); i++) {
            for (int j = i + 1; j < columns.size(); j++) {
                SimilarPrograms.Match match = corpus.similarPrograms()
                        .compare(columns.get(i).program().getId(), columns.get(j).program().getId());
                pairs.add(new Pair(i, j, match == null ? 0 : match.percent(),
                        match == null ? List.of() : match.sharedTopics()));
            }
        }
        List<String> similarities = new ArrayList<>();
        List<String> differences = new ArrayList<>();
        highlights(columns, rows, keywords, similarities, differences);
        // A shortened name ends in "…": no full stop after it.
        similarities.replaceAll(line -> line.replace("….", "…"));
        differences.replaceAll(line -> line.replace("….", "…"));
        return new Result(List.copyOf(columns), List.copyOf(rows), keywords, List.copyOf(pairs),
                List.copyOf(similarities), List.copyOf(differences), "");
    }

    // ---------------------------------------------------------------- rows

    private static Row row(String label, List<Column> columns, java.util.function.Function<Column, String> value) {
        List<String> values = new ArrayList<>();
        for (Column column : columns) {
            String v = value.apply(column);
            values.add(v == null || v.isBlank() ? NOT_PUBLISHED : v.trim());
        }
        return new Row(label, values, allSameAndKnown(values), -1);
    }

    /** A money or months row: shown formatted, compared by number, lowest marked best when they differ. */
    private static Row numberRow(String label, List<Column> columns,
                                 java.util.function.Function<Column, Double> value, boolean money) {
        List<String> values = new ArrayList<>();
        int best = -1;
        Double lowest = null;
        Set<Double> distinct = new HashSet<>();
        int knownCount = 0;
        for (int i = 0; i < columns.size(); i++) {
            Double v = value.apply(columns.get(i));
            if (v == null) {
                values.add(NOT_PUBLISHED);
                continue;
            }
            knownCount++;
            distinct.add(v);
            values.add(money ? String.format(Locale.US, "$%,.0f", v) : months(v));
            if (lowest == null || v < lowest) {
                lowest = v;
                best = i;
            }
        }
        boolean same = knownCount == columns.size() && distinct.size() == 1;
        return new Row(label, values, same, same || knownCount < 2 ? -1 : best);
    }

    private static boolean allSameAndKnown(List<String> values) {
        String first = values.get(0);
        if (first.equals(NOT_PUBLISHED)) {
            return false;
        }
        for (String value : values) {
            if (!value.equalsIgnoreCase(first)) {
                return false;
            }
        }
        return true;
    }

    private static String known(String label) {
        return NOT_PUBLISHED.equals(label) ? "" : label;
    }

    static String degreeType(Column c) {
        String level = c.profile() == null ? "" : c.profile().level().label();
        String degree = c.program().getDetail(Columns.DEGREE).trim();
        if (degree.isEmpty() || degree.equalsIgnoreCase(level)) {
            return level;
        }
        return level.isEmpty() ? degree : level + " (" + degree + ")";
    }

    static String department(Column c) {
        String unit = c.program().getDetail(Columns.ACADEMIC_UNIT).trim();
        String faculty = c.program().getFaculty().trim();
        if (unit.isEmpty()) {
            return faculty;
        }
        if (faculty.isEmpty() || unit.toLowerCase(Locale.ROOT).contains(faculty.toLowerCase(Locale.ROOT))) {
            // McGill's unit already names the faculty: "School of Computer Science, Faculty of Science".
            return unit;
        }
        return unit + ", " + faculty;
    }

    private static String deadline(Column c, boolean international, LocalDate today) {
        if (c.profile() == null) {
            return "";
        }
        ProgramProfile.Deadline deadline = c.profile().deadline(international, today);
        if (deadline == null) {
            return "";
        }
        return DAY.format(deadline.date()) + (deadline.open() ? "" : " (passed)");
    }

    static String months(double months) {
        if (months >= 12 && months % 12 == 0) {
            int years = (int) (months / 12);
            return years + (years == 1 ? " year" : " years");
        }
        return (months == Math.floor(months) ? String.valueOf((int) months) : String.format(Locale.US, "%.1f", months))
                + " months";
    }

    /** The catalog description, else the page's meta description, else its opening text; cut at a word. */
    static String description(Program program, SearchDocument document) {
        String text = program.getDetail(Columns.DESCRIPTION).trim();
        if (text.isEmpty() && document != null && document.text() != null) {
            String[] lines = document.text().split("\n", 3);
            if (lines.length > 1 && lines[1].trim().length() >= 40) {
                text = lines[1].trim();
            } else {
                text = (lines.length > 1 ? document.text().substring(lines[0].length()) : document.text()).trim();
            }
        }
        text = text.replaceAll("\\s+", " ");
        if (text.length() <= DESCRIPTION_CHARS) {
            return text;
        }
        int cut = text.lastIndexOf(' ', DESCRIPTION_CHARS);
        return text.substring(0, cut > DESCRIPTION_CHARS / 2 ? cut : DESCRIPTION_CHARS) + "…";
    }

    // ---------------------------------------------------------------- keywords

    static Keywords keywords(List<Column> columns) {
        List<String> shared = new ArrayList<>();
        List<String> some = new ArrayList<>();
        List<List<String>> unique = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Column column : columns) {
            for (String word : column.keywords()) {
                if (!seen.add(word)) {
                    continue;
                }
                int having = 0;
                for (Column other : columns) {
                    having += other.keywords().contains(word) ? 1 : 0;
                }
                if (having == columns.size()) {
                    shared.add(word);
                } else if (having > 1) {
                    some.add(word);
                }
            }
        }
        for (Column column : columns) {
            List<String> mine = new ArrayList<>();
            for (String word : column.keywords()) {
                if (!shared.contains(word) && !some.contains(word)) {
                    mine.add(word);
                }
            }
            unique.add(List.copyOf(mine));
        }
        return new Keywords(List.copyOf(shared), List.copyOf(some), List.copyOf(unique));
    }

    // ---------------------------------------------------------------- highlights

    private static void highlights(List<Column> columns, List<Row> rows, Keywords keywords,
                                   List<String> similarities, List<String> differences) {
        String all = columns.size() == 2 ? "Both" : "All " + columns.size();
        for (Row row : rows) {
            String label = row.label().toLowerCase(Locale.ROOT);
            if (row.same()) {
                similarities.add(all + " have the same " + label + ": " + row.values().get(0) + ".");
                continue;
            }
            if (row.label().equals("Degree type") && sameLevel(columns) != null) {
                similarities.add(all + " are " + sameLevel(columns) + " programs.");
            }
            long known = row.values().stream().filter(v -> !v.equals(NOT_PUBLISHED)).count();
            if (known < 2) {
                continue;
            }
            if (row.label().equals("University")) {
                List<String> schools = new ArrayList<>();
                for (Column column : columns) {
                    if (!schools.contains(column.universityShort())) {
                        schools.add(column.universityShort());
                    }
                }
                differences.add("Offered at different universities: " + String.join(", ", schools) + ".");
            } else if (row.best() >= 0) {
                String verb = label.startsWith("tuition") ? "is the cheapest" : "is the shortest";
                differences.add(capitalize(label) + " differs: " + shortName(columns.get(row.best())) + " " + verb
                        + " at " + row.values().get(row.best()) + ".");
            } else {
                differences.add(capitalize(label) + " differs: " + grouped(columns, row) + ".");
            }
        }
        if (!keywords.shared().isEmpty()) {
            similarities.add(all + " pages focus on " + String.join(", ", keywords.shared()) + ".");
        } else {
            differences.add("Their pages share none of their main topics.");
        }
        for (int i = 0; i < columns.size(); i++) {
            List<String> mine = keywords.unique().get(i);
            if (!mine.isEmpty()) {
                differences.add("Only " + shortName(columns.get(i)) + " focuses on "
                        + String.join(", ", mine.subList(0, Math.min(4, mine.size()))) + ".");
            }
        }
    }

    /** "Course-based for UBC MEng…; Thesis / research for McGill …, Windsor …": programs grouped by value. */
    private static String grouped(List<Column> columns, Row row) {
        java.util.Map<String, List<String>> byValue = new java.util.LinkedHashMap<>();
        for (int i = 0; i < columns.size(); i++) {
            String value = row.known(i) ? row.values().get(i) : "not published";
            byValue.computeIfAbsent(value, key -> new ArrayList<>()).add(shortName(columns.get(i)));
        }
        // Unknown values last.
        List<String> unknown = byValue.remove("not published");
        if (unknown != null) {
            byValue.put("not published", unknown);
        }
        List<String> parts = new ArrayList<>();
        byValue.forEach((value, names) -> parts.add(value + " for " + String.join(", ", names)));
        return String.join("; ", parts);
    }

    /** Levels agree although the degree names differ ("Master's" and "Master's (M.Sc.)"). */
    private static String sameLevel(List<Column> columns) {
        String level = null;
        for (Column column : columns) {
            if (column.profile() == null) {
                return null;
            }
            String mine = column.profile().level().label();
            if (level != null && !level.equals(mine)) {
                return null;
            }
            level = mine;
        }
        return level;
    }

    /** "UBC Master of Engineering in Civil Engineering": university short name and program name. */
    static String shortName(Column column) {
        String name = column.program().getName();
        if (name.length() > 40) {
            int cut = name.lastIndexOf(' ', 38);
            name = name.substring(0, cut > 15 ? cut : 38) + "…";
        }
        return column.universityShort() + " " + name;
    }

    private static String capitalize(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
