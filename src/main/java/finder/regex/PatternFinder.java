package finder.regex;

import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finding patterns with regular expressions.
 *
 * <p>{@link #extractFacts} pulls structured facts out of a crawled program page: application
 * deadlines, other dates, dollar amounts, contact emails and phone numbers, links, and admission
 * requirements (minimum GPA, IELTS/TOEFL scores). Program pages list them under "From the official
 * page", result cards show the requirements, and the deadline feeds the result card, the program
 * facts and the "Fits my budget" filters when a catalog has no deadline column.
 */
public final class PatternFinder {

    private static final String MONTHS =
            "January|February|March|April|May|June|July|August|September|October|November|December";
    /** "15 January 2027", "January 15, 2027", "January 2027" or "2027-01-15". */
    public static final Pattern DATE = Pattern.compile(
            "\\b(?:(\\d{1,2})\\s+)?(" + MONTHS + ")\\s+(?:(\\d{1,2})(?:st|nd|rd|th)?,?\\s+)?(20\\d{2})\\b"
                    + "|\\b(20\\d{2})-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])\\b");
    /** A date that follows "deadline", "apply by" or "applications due" within the same sentence. */
    public static final Pattern DEADLINE = Pattern.compile(
            "(?i)(?:deadline|apply by|applications?\\s+(?:are\\s+)?due|due date)[^.;]{0,90}?(?-i:" + DATE.pattern() + ")");
    public static final Pattern MONEY = Pattern.compile(
            "(?:CA)?\\$\\s?\\d{1,3}(?:,\\d{3})+(?:\\.\\d{2})?|(?:CA)?\\$\\s?\\d{2,6}(?:\\.\\d{2})?");
    public static final Pattern EMAIL = Pattern.compile(
            "\\b[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,24}\\b");
    public static final Pattern PHONE = Pattern.compile(
            "(?<![\\d-])(?:\\+?1[ .-]?)?\\(?[2-9]\\d{2}\\)?[ .-]\\d{3}[ .-]\\d{4}(?:\\s*(?:ext\\.?|x)\\s*\\d{1,5})?(?![\\d-])");
    public static final Pattern URL = Pattern.compile("https?://[A-Za-z0-9.-]+\\.[A-Za-z]{2,}(?:/[^\\s<>\"'),]*)?");
    public static final Pattern GPA_REQUIREMENT = Pattern.compile(
            "(?i)(?:minimum|min\\.|at least|an?)\\s+(?:cumulative\\s+|overall\\s+)?(?:GPA|CGPA|grade point average)\\s+(?:of\\s+)?(\\d\\.\\d{1,2})"
                    + "|(?i)(\\d\\.\\d{1,2})\\s*(?:/|out of)\\s*4\\.[03]");
    public static final Pattern LANGUAGE_TEST = Pattern.compile(
            "(?i)\\b(IELTS|TOEFL(?:\\s*iBT)?)\\b[^.;\\d]{0,40}?(\\d{1,3}(?:\\.\\d)?)");

    private PatternFinder() {}

    // ---------------------------------------------------------------- facts

    public static Facts extractFacts(String text) {
        String source = text == null ? "" : text;
        return new Facts(
                deadlines(source),
                distinct(DATE, source, 8),
                distinct(MONEY, source, 8),
                distinct(EMAIL, source, 5),
                distinct(PHONE, source, 5),
                distinct(URL, source, 6),
                requirements(source));
    }

    /** Deadline dates in page order, each with the sentence fragment it came from. */
    public static List<Dated> deadlines(String text) {
        List<Dated> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        Set<String> seen = new LinkedHashSet<>();
        Matcher matcher = DEADLINE.matcher(text);
        while (matcher.find() && out.size() < 6) {
            Matcher date = DATE.matcher(matcher.group());
            String last = null;
            while (date.find()) {
                last = date.group();
            }
            if (last == null) {
                continue;
            }
            LocalDate parsed = parseDate(last);
            if (seen.add(last)) {
                out.add(new Dated(last, parsed, snippet(text, matcher.start(), matcher.end())));
            }
        }
        return out;
    }

    /** First deadline on or after {@code today}, or null. */
    public static Dated nextDeadline(String text, LocalDate today) {
        Dated best = null;
        for (Dated deadline : deadlines(text)) {
            if (deadline.date() != null && !deadline.date().isBefore(today)
                    && (best == null || deadline.date().isBefore(best.date()))) {
                best = deadline;
            }
        }
        return best;
    }

    /**
     * Parses any of the date shapes {@link #DATE} matches. A month without a day means the first of
     * that month. Returns null for text that is not a real date.
     */
    public static LocalDate parseDate(String text) {
        if (text == null) {
            return null;
        }
        Matcher matcher = DATE.matcher(text.trim());
        if (!matcher.find()) {
            return null;
        }
        try {
            if (matcher.group(5) != null) {
                return LocalDate.of(Integer.parseInt(matcher.group(5)), Integer.parseInt(matcher.group(6)),
                        Integer.parseInt(matcher.group(7)));
            }
            Month month = Month.valueOf(matcher.group(2).toUpperCase(Locale.ROOT));
            String day = matcher.group(1) != null ? matcher.group(1) : matcher.group(3);
            int year = Integer.parseInt(matcher.group(4));
            return LocalDate.of(year, month, day == null ? 1 : Integer.parseInt(day));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static List<String> requirements(String text) {
        List<String> out = new ArrayList<>();
        Matcher gpa = GPA_REQUIREMENT.matcher(text);
        Set<String> seen = new LinkedHashSet<>();
        while (gpa.find() && out.size() < 3) {
            String value = gpa.group(1) != null ? gpa.group(1) : gpa.group(2);
            if (value != null && seen.add("GPA " + value)) {
                out.add("Minimum GPA " + value);
            }
        }
        Matcher test = LANGUAGE_TEST.matcher(text);
        while (test.find() && out.size() < 6) {
            String name = test.group(1).toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
            String score = test.group(2);
            double value;
            try {
                value = Double.parseDouble(score);
            } catch (NumberFormatException ex) {
                continue;
            }
            boolean plausible = name.startsWith("IELTS") ? value >= 4 && value <= 9 : value >= 40 && value <= 120;
            if (plausible && seen.add(name + score)) {
                out.add(name + " " + score);
            }
        }
        return out;
    }

    private static List<String> distinct(Pattern pattern, String text, int limit) {
        Set<String> found = new LinkedHashSet<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find() && found.size() < limit) {
            found.add(matcher.group().trim().replaceAll("[.,;:]+$", ""));
        }
        return new ArrayList<>(found);
    }

    static String snippet(String text, int start, int end) {
        int from = Math.max(0, start - 40);
        int to = Math.min(text.length(), end + 40);
        String piece = text.substring(from, to).replaceAll("\\s+", " ").trim();
        if (from > 0) {
            piece = "…" + piece;
        }
        if (to < text.length()) {
            piece = piece + "…";
        }
        return piece;
    }

    public record Dated(String text, LocalDate date, String snippet) {}

    public record Facts(
            List<Dated> deadlines,
            List<String> dates,
            List<String> amounts,
            List<String> emails,
            List<String> phones,
            List<String> urls,
            List<String> requirements) {

        public boolean isEmpty() {
            return deadlines.isEmpty() && dates.isEmpty() && amounts.isEmpty() && emails.isEmpty()
                    && phones.isEmpty() && urls.isEmpty() && requirements.isEmpty();
        }

        public int total() {
            return deadlines.size() + dates.size() + amounts.size() + emails.size() + phones.size()
                    + urls.size() + requirements.size();
        }
    }
}
