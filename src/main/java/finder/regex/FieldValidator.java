package finder.regex;

import finder.crawl.Columns;
import finder.crawl.Program;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Data validation with regular expressions, used in two places of the alumni flow:
 *
 * <ol>
 *   <li>User input: the sign-up form and the application form. Every field has one pattern and one
 *       message, the server is the authority, and the same check backs the live inline hints.</li>
 *   <li>Crawled data: the advisor's data-quality panel checks the shape of tuition, date and
 *       program-id cells in every catalog.</li>
 * </ol>
 */
public final class FieldValidator {
    // ---- user input ----
    /** Name part of an email: letters, digits and . _ % + - (RFC 5321 allows 64 characters). */
    public static final String EMAIL_LOCAL = "[A-Za-z0-9._%+-]{1,64}";
    /** One domain label: letters, digits and inner hyphens, at most 63 characters. */
    public static final String EMAIL_LABEL = "[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?";
    /** Top-level domain: letters only. */
    public static final String EMAIL_TLD = "[A-Za-z]{2,24}";
    /** A whole email address. {@link EmailExtractor} finds addresses in page text with the same pieces. */
    public static final String EMAIL = "^" + EMAIL_LOCAL + "@" + EMAIL_LABEL + "(?:\\." + EMAIL_LABEL + ")*\\." + EMAIL_TLD + "$";
    /** North American number with a Canadian-style area code: 519-253-3000, (519) 253 3000, +1 519.253.3000. */
    public static final String PHONE = "^(?:\\+?1[ .-]?)?\\(?([2-9]\\d{2})\\)?[ .-]?([2-9]\\d{2})[ .-]?(\\d{4})$";
    public static final String USERNAME = "^[A-Za-z][A-Za-z0-9._-]{2,31}$";
    /** 8–64 characters, at least one letter and one digit, no spaces. */
    public static final String PASSWORD = "^(?=.*[A-Za-z])(?=.*\\d)\\S{8,64}$";
    public static final String FULL_NAME = "^\\p{L}[\\p{L}'’ .-]{1,79}$";
    /** Year and month a degree was completed, e.g. 2024-04. */
    public static final String GRADUATION = "^(19[5-9]\\d|20\\d{2})-(0[1-9]|1[0-2])$";
    /** 0.00 to 4.33 (the scale used by most Canadian universities), up to two decimals. */
    public static final String GPA = "^(?:[0-3](?:\\.\\d{1,2})?|4(?:\\.(?:[0-2]\\d?|3[0-3]?))?)$";
    public static final String START_TERM = "^(Fall|Winter|Spring|Summer) (20\\d{2})$";
    public static final String WEB_URL = "^https?://[A-Za-z0-9.-]+\\.[A-Za-z]{2,}(?:[/?#][^\\s<>\"]*)?$";
    public static final String ISO_DATE = "^(\\d{4})-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])$";
    public static final String MONEY_INPUT = "^\\$?\\s?(\\d{1,3}(?:,\\d{3})*|\\d+)(?:\\.\\d{1,2})?$";

    // ---- crawled catalog cells ----
    public static final String TUITION = "^\\$?\\d{1,3}(,\\d{3})*(\\.\\d{2})?$";
    public static final String DATE =
            "^(?:(?:0?[1-9]|[12]\\d|3[01]) )?(January|February|March|April|May|June|July|August|September|October|November|December) \\d{4}$";
    public static final String PROGRAM_ID = "^[A-Z][A-Z0-9]{3,11}(-[A-Z0-9]{1,4})?$";

    public static final List<String> TUITION_COLUMNS = List.of(
            Columns.TUITION_DOMESTIC, Columns.TUITION_INTERNATIONAL,
            "Tuition per Year Domestic", "Tuition per Year International",
            "Tuition per Credit Domestic", "Tuition per Credit International");

    public static final List<String> DATE_COLUMNS = List.of(
            Columns.INTAKE, "Application Open Date",
            Columns.CANADIAN_DEADLINE, "Canadian Transcript Deadline", "Canadian Referee Deadline",
            Columns.INTERNATIONAL_DEADLINE, "International Transcript Deadline", "International Referee Deadline");

    private static final Pattern EMAIL_PATTERN = Pattern.compile(EMAIL);
    private static final Pattern PHONE_PATTERN = Pattern.compile(PHONE);
    private static final Pattern USERNAME_PATTERN = Pattern.compile(USERNAME);
    private static final Pattern PASSWORD_PATTERN = Pattern.compile(PASSWORD);
    private static final Pattern FULL_NAME_PATTERN = Pattern.compile(FULL_NAME);
    private static final Pattern GRADUATION_PATTERN = Pattern.compile(GRADUATION);
    private static final Pattern GPA_PATTERN = Pattern.compile(GPA);
    private static final Pattern START_TERM_PATTERN = Pattern.compile(START_TERM);
    private static final Pattern WEB_URL_PATTERN = Pattern.compile(WEB_URL);
    private static final Pattern ISO_DATE_PATTERN = Pattern.compile(ISO_DATE);
    private static final Pattern MONEY_INPUT_PATTERN = Pattern.compile(MONEY_INPUT);
    private static final Pattern TUITION_PATTERN = Pattern.compile(TUITION);
    private static final Pattern DATE_PATTERN = Pattern.compile(DATE);
    private static final Pattern PROGRAM_ID_PATTERN = Pattern.compile(PROGRAM_ID);
    private static final Pattern MARKUP = Pattern.compile("<\\s*/?\\s*[A-Za-z][^>]*>");

    private FieldValidator() {}

    // ---------------------------------------------------------------- single fields

    public static boolean validEmail(String value) {
        return value != null && value.length() <= 254 && EMAIL_PATTERN.matcher(value.trim()).matches();
    }

    public static boolean validPhone(String value) {
        return value != null && PHONE_PATTERN.matcher(value.trim()).matches();
    }

    /** Digits only, e.g. "5192533000", or empty when the number does not match. */
    public static String normalizePhone(String value) {
        if (value == null) {
            return "";
        }
        Matcher matcher = PHONE_PATTERN.matcher(value.trim());
        return matcher.matches() ? matcher.group(1) + matcher.group(2) + matcher.group(3) : "";
    }

    public static boolean validUsername(String value) {
        return value != null && USERNAME_PATTERN.matcher(value).matches();
    }

    public static boolean validPassword(String value) {
        return value != null && PASSWORD_PATTERN.matcher(value).matches();
    }

    public static boolean validFullName(String value) {
        return value != null && FULL_NAME_PATTERN.matcher(value.trim()).matches();
    }

    public static boolean validGpa(String value) {
        return value != null && GPA_PATTERN.matcher(value.trim()).matches();
    }

    public static boolean validTuition(String value) {
        return value != null && (value.isEmpty() || TUITION_PATTERN.matcher(value).matches());
    }

    public static boolean validDate(String value) {
        return value != null && (value.isEmpty() || DATE_PATTERN.matcher(value).matches());
    }

    public static boolean validProgramId(String value) {
        return value != null && PROGRAM_ID_PATTERN.matcher(value).matches();
    }

    public static boolean validWebUrl(String value) {
        return value != null && value.length() <= 300 && WEB_URL_PATTERN.matcher(value.trim()).matches();
    }

    /** Parses "12000", "12,000" or "$12,000.50"; null when the text is not an amount. */
    public static Double parseMoneyInput(String value) {
        if (value == null || !MONEY_INPUT_PATTERN.matcher(value.trim()).matches()) {
            return null;
        }
        try {
            return Double.parseDouble(value.trim().replace("$", "").replace(",", "").replace(" ", ""));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** Parses an ISO date (2027-01-15); null for a malformed or impossible date such as 2027-02-30. */
    public static LocalDate parseIsoDate(String value) {
        if (value == null || !ISO_DATE_PATTERN.matcher(value.trim()).matches()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    // ---------------------------------------------------------------- forms

    /**
     * Checks one named field and returns an error message, or "" when it is valid. This is the
     * single source of truth used by the forms and by {@code /api/validate} for inline hints.
     */
    public static String checkField(String field, String rawValue, LocalDate today) {
        String value = rawValue == null ? "" : rawValue.trim();
        LocalDate now = today == null ? finder.AppConfig.today() : today;
        return switch (field == null ? "" : field) {
            case "username" -> validUsername(value) ? ""
                    : "3–32 characters: start with a letter, then letters, digits, dot, underscore or hyphen.";
            case "password" -> validPassword(rawValue == null ? "" : rawValue) ? ""
                    : "At least 8 characters with a letter and a digit, and no spaces.";
            case "fullName" -> validFullName(value) ? "" : "Enter your name as letters (accents, hyphens and apostrophes are fine).";
            case "email" -> validEmail(value) ? "" : "Enter an email like name@example.com.";
            case "phone" -> validPhone(value) ? "" : "Enter a 10-digit Canadian number like 519-253-3000 or (519) 253-3000.";
            case "phoneOptional" -> value.isEmpty() || validPhone(value) ? ""
                    : "Enter a 10-digit Canadian number like 519-253-3000, or leave it empty.";
            case "graduation" -> graduationError(value, now);
            case "gpa" -> validGpa(value) ? "" : "Enter a GPA from 0.00 to 4.33, for example 3.70.";
            case "startTerm" -> startTermError(value, now);
            case "website" -> value.isEmpty() || validWebUrl(value) ? ""
                    : "Enter a full link starting with http:// or https://, or leave it empty.";
            case "statement" -> statementError(rawValue == null ? "" : rawValue);
            case "maxTuition" -> value.isEmpty() || (parseMoneyInput(value) != null && parseMoneyInput(value) > 0) ? ""
                    : "Enter an amount such as 15000 or $15,000, or leave it empty.";
            case "deadlineAfter" -> value.isEmpty() || parseIsoDate(value) != null ? ""
                    : "Use the date picker or type a date as YYYY-MM-DD.";
            default -> "Unknown field.";
        };
    }

    /** Validates the sign-up form. Keys of the returned map are field names; empty map means valid. */
    public static Map<String, String> validateSignup(Map<String, String> form, LocalDate today) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (String field : List.of("fullName", "username", "email", "phoneOptional", "graduation", "password")) {
            String formKey = field.equals("phoneOptional") ? "phone" : field;
            put(errors, formKey, checkField(field, form.get(formKey), today));
        }
        String password = form.getOrDefault("password", "");
        if (!errors.containsKey("password") && !password.equals(form.getOrDefault("confirm", ""))) {
            errors.put("confirm", "The two passwords do not match.");
        }
        return errors;
    }

    /** Validates the application form. */
    public static Map<String, String> validateApplication(Map<String, String> form, LocalDate today) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (String field : List.of("fullName", "email", "phone", "gpa", "startTerm", "website", "statement")) {
            put(errors, field, checkField(field, form.get(field), today));
        }
        return errors;
    }

    private static void put(Map<String, String> errors, String field, String message) {
        if (message != null && !message.isEmpty()) {
            errors.put(field, message);
        }
    }

    private static String graduationError(String value, LocalDate today) {
        Matcher matcher = GRADUATION_PATTERN.matcher(value);
        if (!matcher.matches()) {
            return "Enter the year and month you graduated as YYYY-MM, for example 2024-04.";
        }
        YearMonth month = YearMonth.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2)));
        if (month.isAfter(YearMonth.from(today))) {
            return "Alumni accounts need a graduation date that is not in the future.";
        }
        return "";
    }

    private static String startTermError(String value, LocalDate today) {
        Matcher matcher = START_TERM_PATTERN.matcher(value);
        if (!matcher.matches()) {
            return "Choose a term such as Fall 2027.";
        }
        int year = Integer.parseInt(matcher.group(2));
        int startMonth = switch (matcher.group(1)) {
            case "Winter" -> 1;
            case "Spring" -> 5;
            case "Summer" -> 7;
            default -> 9;
        };
        LocalDate start = LocalDate.of(year, startMonth, 1);
        if (start.isBefore(today)) {
            return "That term has already started. Pick a future term.";
        }
        if (start.isAfter(today.plusYears(3))) {
            return "Pick a term within the next three years.";
        }
        return "";
    }

    private static String statementError(String value) {
        String trimmed = value.trim();
        if (trimmed.length() < 50) {
            return "Write at least 50 characters about why this program fits you (" + trimmed.length() + " so far).";
        }
        if (trimmed.length() > 2000) {
            return "Keep the statement under 2000 characters (" + trimmed.length() + " now).";
        }
        if (MARKUP.matcher(trimmed).find()) {
            return "Plain text only: remove the HTML tags.";
        }
        return "";
    }

    /** Future start terms offered in the application form's dropdown. */
    public static List<String> upcomingTerms(LocalDate today, int count) {
        List<String> terms = new ArrayList<>();
        String[] names = {"Winter", "Spring", "Summer", "Fall"};
        int[] months = {1, 5, 7, 9};
        int year = today.getYear();
        while (terms.size() < count) {
            for (int i = 0; i < names.length && terms.size() < count; i++) {
                if (!LocalDate.of(year, months[i], 1).isBefore(today)) {
                    terms.add(names[i] + " " + year);
                }
            }
            year++;
        }
        return terms;
    }

    // ---------------------------------------------------------------- catalog scan

    public static Check check(String kind, String value) {
        String cell = value == null ? "" : value;
        return switch (kind == null ? "" : kind) {
            case "tuition" -> new Check(kind, cell, validTuition(cell),
                    cell.isEmpty() ? "Empty tuition is allowed." : (validTuition(cell) ? "Matches the tuition pattern." : "Does not match the tuition pattern."));
            case "date" -> new Check(kind, cell, validDate(cell),
                    cell.isEmpty() ? "Empty date is allowed." : (validDate(cell) ? "Matches the date pattern." : "Does not match the date pattern."));
            case "programId" -> new Check(kind, cell, validProgramId(cell),
                    validProgramId(cell) ? "Matches the program id pattern." : "Does not match the program id pattern. Example: VGMMSC-CA.");
            default -> new Check(kind == null ? "" : kind, cell, false, "Choose tuition, date, or program id.");
        };
    }

    /** Checks every program's id, tuition and date cells. Empty tuition or dates are missing data, not failures. */
    public static Report validate(List<Program> programs) {
        List<Failure> failures = new ArrayList<>();
        int checked = 0;
        if (programs != null) {
            for (Program program : programs) {
                String id = program.getDetail(Columns.PROGRAM_ID);
                checked++;
                if (!validProgramId(id)) {
                    failures.add(new Failure(program.getUniversityId(), program.getName(), Columns.PROGRAM_ID, id, "program id"));
                }
                for (String column : TUITION_COLUMNS) {
                    String value = program.getDetail(column);
                    if (value.isEmpty()) {
                        continue;
                    }
                    checked++;
                    if (!validTuition(value)) {
                        failures.add(new Failure(program.getUniversityId(), program.getName(), column, value, "tuition"));
                    }
                }
                for (String column : DATE_COLUMNS) {
                    String value = program.getDetail(column);
                    if (value.isEmpty()) {
                        continue;
                    }
                    checked++;
                    if (!validDate(value)) {
                        failures.add(new Failure(program.getUniversityId(), program.getName(), column, value, "date"));
                    }
                }
            }
        }
        return new Report(checked, failures);
    }

    public record Failure(String universityId, String programName, String column, String value, String kind) {}

    public record Report(int cellsChecked, List<Failure> failures) {}

    public record Check(String kind, String value, boolean valid, String message) {}
}
