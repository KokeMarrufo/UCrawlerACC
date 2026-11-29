package finder.portal;

import finder.crawl.AtomicFiles;
import finder.crawl.CsvRows;
import finder.rank.MergeSort;
import finder.regex.FieldValidator;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Program applications, stored as CSV.
 *
 * <p>Rules enforced here (not only in the UI):
 * <ul>
 *   <li>Every field is validated with the regex validators before anything is stored.</li>
 *   <li>One application per alumnus and program: a second one is refused unless the earlier one
 *       was withdrawn. The check and the insert happen under one lock, so two simultaneous
 *       submissions cannot both get in.</li>
 *   <li>Status changes follow a fixed workflow: submitted → under review → accepted / rejected,
 *       and the applicant may withdraw while it is submitted or under review.</li>
 *   <li>The file is replaced atomically; if writing fails, the in-memory change is rolled back.</li>
 * </ul>
 * Files written by the previous version (programId, student, details, status, time) still load.
 */
public final class ApplicationStore {
    public static final String SUBMITTED = "submitted";
    public static final String UNDER_REVIEW = "under review";
    public static final String ACCEPTED = "accepted";
    public static final String REJECTED = "rejected";
    public static final String WITHDRAWN = "withdrawn";
    public static final List<String> STATUSES = List.of(SUBMITTED, UNDER_REVIEW, ACCEPTED, REJECTED, WITHDRAWN);

    /** Error key for a problem with the whole application rather than one field. */
    public static final String FORM_ERROR = "form";

    private static final Comparator<Application> NEWEST_FIRST =
            Comparator.comparing(Application::createdAt).reversed();
    private static final Map<String, Set<String>> ADVISOR_MOVES = Map.of(
            SUBMITTED, Set.of(UNDER_REVIEW, ACCEPTED, REJECTED),
            UNDER_REVIEW, Set.of(ACCEPTED, REJECTED));
    private static final List<String> HEADER = List.of("id", "programId", "universityId", "programName", "username",
            "fullName", "email", "phone", "gpa", "startTerm", "website", "statement", "status", "createdAt", "updatedAt",
            "note");

    private final Path file;
    private final Clock clock;
    private final List<Application> applications = new ArrayList<>();
    private int nextNumber = 1;

    public ApplicationStore(Path file) {
        this(file, Clock.systemUTC());
    }

    public ApplicationStore(Path file, Clock clock) {
        this.file = file;
        this.clock = clock;
    }

    public synchronized void load() throws IOException {
        applications.clear();
        nextNumber = 1;
        if (file == null || Files.notExists(file)) {
            return;
        }
        List<List<String>> rows = CsvRows.read(file);
        boolean legacy = !rows.isEmpty() && !rows.get(0).isEmpty() && "programId".equals(rows.get(0).get(0));
        for (int i = 1; i < rows.size(); i++) {
            List<String> row = rows.get(i);
            Application application = legacy ? fromLegacy(row) : fromRow(row);
            if (application == null) {
                System.err.println("Skipping malformed application row " + (i + 1) + " in " + file.getFileName());
                continue;
            }
            applications.add(application);
            nextNumber = Math.max(nextNumber, number(application.id()) + 1);
        }
        if (legacy) {
            save();
        }
    }

    /**
     * Validates and stores a new application. The form must contain fullName, email, phone, gpa,
     * startTerm, statement and optionally website.
     */
    public synchronized Outcome submit(String username, String programId, String universityId, String programName,
                                       Map<String, String> form) throws IOException {
        if (username == null || username.isBlank() || programId == null || programId.isBlank()) {
            return Outcome.failed(Map.of(FORM_ERROR, "Choose a program before applying."));
        }
        // The duplicate check comes first: the program page hides the form once an application exists,
        // so field errors on a second submission would have nowhere to appear.
        Application existing = active(username, programId);
        if (existing != null) {
            return Outcome.failed(Map.of(FORM_ERROR, "You already applied to this program (" + existing.id() + ", "
                    + existing.status() + "). Withdraw it first if you want to apply again."));
        }
        Map<String, String> errors = FieldValidator.validateApplication(form, LocalDate.now(clock));
        if (!errors.isEmpty()) {
            return Outcome.failed(errors);
        }
        String now = now();
        Application application = new Application(
                "APP-" + String.format("%05d", nextNumber),
                programId, clean(universityId), clean(programName), username,
                clean(form.get("fullName")), clean(form.get("email")),
                FieldValidator.normalizePhone(form.get("phone")),
                clean(form.get("gpa")), clean(form.get("startTerm")), clean(form.getOrDefault("website", "")),
                form.getOrDefault("statement", "").trim().replace("\r\n", "\n"),
                SUBMITTED, now, now, "");
        applications.add(application);
        try {
            save();
        } catch (IOException ex) {
            applications.remove(application);
            throw ex;
        }
        nextNumber++;
        return new Outcome(application, Map.of());
    }

    /** Advisor decision. Returns an error message, or "" on success. */
    public synchronized String decide(String id, String status, String note) throws IOException {
        Application current = byId(id);
        if (current == null) {
            return "That application does not exist.";
        }
        Set<String> allowed = ADVISOR_MOVES.getOrDefault(current.status(), Set.of());
        if (!allowed.contains(status)) {
            return "An application that is " + current.status() + " cannot be marked " + status + ".";
        }
        return replace(current, current.withStatus(status, now(), clean(note == null ? current.note() : note)));
    }

    /** The applicant withdraws. Returns an error message, or "" on success. */
    public synchronized String withdraw(String id, String username) throws IOException {
        Application current = byId(id);
        if (current == null || !current.username().equals(username)) {
            return "That application does not exist.";
        }
        if (!SUBMITTED.equals(current.status()) && !UNDER_REVIEW.equals(current.status())) {
            return "Only a submitted or under-review application can be withdrawn.";
        }
        return replace(current, current.withStatus(WITHDRAWN, now(), current.note()));
    }

    private String replace(Application current, Application updated) throws IOException {
        int index = applications.indexOf(current);
        applications.set(index, updated);
        try {
            save();
        } catch (IOException ex) {
            applications.set(index, current);
            throw ex;
        }
        return "";
    }

    /** The user's application to a program that still counts (anything but withdrawn), or null. */
    public synchronized Application active(String username, String programId) {
        for (Application application : applications) {
            if (application.username().equals(username) && application.programId().equals(programId)
                    && !WITHDRAWN.equals(application.status())) {
                return application;
            }
        }
        return null;
    }

    public synchronized Application byId(String id) {
        for (Application application : applications) {
            if (application.id().equals(id)) {
                return application;
            }
        }
        return null;
    }

    /** A user's applications, newest first. */
    public synchronized List<Application> forUser(String username) {
        List<Application> mine = new ArrayList<>();
        for (Application application : applications) {
            if (application.username().equals(username)) {
                mine.add(application);
            }
        }
        return MergeSort.sort(mine, NEWEST_FIRST);
    }

    /** Every application, newest first. */
    public synchronized List<Application> all() {
        return MergeSort.sort(applications, NEWEST_FIRST);
    }

    public synchronized Map<String, Integer> countsByStatus() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        STATUSES.forEach(status -> counts.put(status, 0));
        for (Application application : applications) {
            counts.merge(application.status(), 1, Integer::sum);
        }
        return counts;
    }

    private void save() throws IOException {
        if (file == null) {
            return;
        }
        StringBuilder body = new StringBuilder(String.join(",", HEADER)).append('\n');
        for (Application a : applications) {
            List<String> cells = List.of(a.id(), a.programId(), a.universityId(), a.programName(), a.username(),
                    a.fullName(), a.email(), a.phone(), a.gpa(), a.startTerm(), a.website(), a.statement(), a.status(),
                    a.createdAt(), a.updatedAt(), a.note());
            for (int i = 0; i < cells.size(); i++) {
                if (i > 0) {
                    body.append(',');
                }
                body.append(CsvRows.quote(cells.get(i)));
            }
            body.append('\n');
        }
        AtomicFiles.write(file, body.toString());
    }

    private static Application fromRow(List<String> row) {
        if (row.size() < HEADER.size() || !STATUSES.contains(row.get(12)) || row.get(0).isBlank()) {
            return null;
        }
        return new Application(row.get(0), row.get(1), row.get(2), row.get(3), row.get(4), row.get(5), row.get(6),
                row.get(7), row.get(8), row.get(9), row.get(10), row.get(11), row.get(12), row.get(13), row.get(14),
                row.get(15));
    }

    private Application fromLegacy(List<String> row) {
        if (row.size() < 5) {
            return null;
        }
        String status = switch (row.get(3)) {
            case "pending" -> SUBMITTED;
            case "accepted" -> ACCEPTED;
            case "rejected" -> REJECTED;
            default -> null;
        };
        if (status == null) {
            return null;
        }
        String id = "APP-" + String.format("%05d", nextNumber++);
        return new Application(id, row.get(0), "", "", row.get(1), "", "", "", "", "", "", row.get(2), status,
                row.get(4), row.get(4), "Imported from the previous application file.");
    }

    private static int number(String id) {
        try {
            return Integer.parseInt(id.replaceAll("\\D", ""));
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private String now() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).withNano(0).toString() + "Z";
    }

    private static String clean(String value) {
        return value == null ? "" : value.replace('\r', ' ').replace('\n', ' ').trim();
    }

    public record Application(
            String id,
            String programId,
            String universityId,
            String programName,
            String username,
            String fullName,
            String email,
            String phone,
            String gpa,
            String startTerm,
            String website,
            String statement,
            String status,
            String createdAt,
            String updatedAt,
            String note) {

        Application withStatus(String newStatus, String time, String newNote) {
            return new Application(id, programId, universityId, programName, username, fullName, email, phone, gpa,
                    startTerm, website, statement, newStatus, createdAt, time, newNote);
        }

        public boolean withdrawable() {
            return SUBMITTED.equals(status) || UNDER_REVIEW.equals(status);
        }

        public String formattedPhone() {
            if (phone == null || phone.length() != 10) {
                return phone == null ? "" : phone;
            }
            return "(" + phone.substring(0, 3) + ") " + phone.substring(3, 6) + "-" + phone.substring(6);
        }
    }

    public record Outcome(Application application, Map<String, String> errors) {
        static Outcome failed(Map<String, String> errors) {
            return new Outcome(null, errors);
        }

        public boolean ok() {
            return application != null;
        }
    }
}
