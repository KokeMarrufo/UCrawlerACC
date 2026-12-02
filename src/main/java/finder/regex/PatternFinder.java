package finder.regex;

import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finding patterns with regular expressions.
 *
 * <p>{@link #extractFacts} pulls structured facts out of a crawled program page: application
 * deadlines, other dates, dollar amounts (each with the words around it, so "$125" reads as an
 * application fee rather than a bare number), contact emails and phone numbers, links (not the
 * university's social media accounts), and admission requirements (minimum GPA, IELTS/TOEFL
 * scores). Dates keep their parsed value so the page can mark the ones already past. Program pages list them under "From the official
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
    /** Social media accounts every page of a site links to; they say nothing about the program. */
    public static final Pattern SOCIAL = Pattern.compile(
            "(?i)^https?://(?:[a-z0-9-]+\\.)*(?:facebook|fb|linkedin|twitter|x|youtube|youtu|instagram|tiktok|flickr|pinterest|threads)\\.(?:com|be|net)(?:/|$)");
    public static final Pattern GPA_REQUIREMENT = Pattern.compile(
            "(?i)(?:minimum|min\\.|at least|an?)\\s+(?:cumulative\\s+|overall\\s+)?(?:GPA|CGPA|grade point average)\\s+(?:of\\s+)?(\\d\\.\\d{1,2})"
                    + "|(?i)(\\d\\.\\d{1,2})\\s*(?:/|out of)\\s*4\\.[03]");
    public static final Pattern LANGUAGE_TEST = Pattern.compile(
            "(?i)\\b(IELTS|TOEFL(?:\\s*iBT)?)\\b[^.;\\d]{0,40}?(\\d{1,3}(?:\\.\\d)?)");

    /** Most emails listed for one page. */
    public static final int MAX_EMAILS = 5;

    private PatternFinder() {}

    // ---------------------------------------------------------------- facts

    public static Facts extractFacts(String text) {
        String source = text == null ? "" : text;
        return new Facts(
                deadlines(source),
                inContext(DATE, source, 8, true),
                inContext(MONEY, source, 8, false),
                EmailExtractor.merge(EmailExtractor.addresses(source), List.of(), MAX_EMAILS),
                distinct(PHONE, source, 5),
                links(source, 6),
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

    /** Each distinct match once, with the sentence fragment around its first occurrence. */
    private static List<Dated> inContext(Pattern pattern, String text, int limit, boolean dates) {
        List<Dated> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        Matcher matcher = pattern.matcher(text);
        while (matcher.find() && out.size() < limit) {
            String value = matcher.group().trim().replaceAll("[.,;:]+$", "");
            if (seen.add(value)) {
                out.add(new Dated(value, dates ? parseDate(value) : null, snippet(text, matcher.start(), matcher.end())));
            }
        }
        return out;
    }

    private static List<String> links(String text, int limit) {
        Set<String> found = new LinkedHashSet<>();
        Matcher matcher = URL.matcher(text);
        while (matcher.find() && found.size() < limit) {
            String url = matcher.group().trim().replaceAll("[.,;:]+$", "");
            if (!SOCIAL.matcher(url).find()) {
                found.add(url);
            }
        }
        return new ArrayList<>(found);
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

    /** Nouns that name what an amount is for: the head of a fee label ("Application Fee", "Deposit requirement"). */
    private static final Pattern FEE_NOUN = Pattern.compile(
            "(?i)\\b(?:fees?|tuition|deposits?|costs?|awards?|charges?|payments?|stipends?|funding|scholarships?|bursar(?:y|ies))\\b");
    /** Where a label fragment ends: sentence punctuation, table bullets, or a number from a neighbouring cell. */
    private static final Pattern LABEL_BREAK = Pattern.compile("[.;:*•|\\[\\]]|\\d");

    /**
     * The amounts on a page as one labelled line each: "Application fee: $120.75 · $168.25",
     * "Program fee: $36,569.73 · $59,767.92", "Deposit requirement: $3,000". The label is the fee noun
     * nearest before the amount (with one capitalised word before it and up to three after), so two
     * amounts in a row (domestic and international columns) share the line. Each distinct amount is
     * listed once, under the first label it appears with.
     */
    public static List<FeeLine> feeLines(String text, int limit) {
        List<FeeLine> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return lines;
        }
        Map<String, FeeLine> byLabel = new LinkedHashMap<>();
        Set<Long> seenCents = new java.util.HashSet<>();
        Matcher matcher = MONEY.matcher(text);
        int previousEnd = -1;
        String previousLabel = null;
        while (matcher.find()) {
            Double value = parseAmount(matcher.group());
            String after = text.substring(matcher.end(), Math.min(text.length(), matcher.end() + 70));
            if (LARGE_SUM.matcher(after).lookingAt()) {
                continue; // "$35 million in scholarships" is about the university, not a fee
            }
            String gap = previousEnd < 0 ? "" : text.substring(previousEnd, matcher.start());
            String label;
            if (previousLabel != null && !gap.chars().anyMatch(Character::isLetter)) {
                label = previousLabel; // the next column of the same row
            } else {
                label = feeLabel(text.substring(Math.max(previousEnd < 0 ? 0 : previousEnd, matcher.start() - 90),
                        matcher.start()));
                if (label == null) {
                    label = labelAfter(after);
                }
            }
            previousEnd = matcher.end();
            previousLabel = label;
            if (value == null || !seenCents.add(Math.round(value * 100))) {
                continue;
            }
            FeeLine line = byLabel.get(label.toLowerCase(Locale.ROOT));
            if (line == null) {
                if (byLabel.size() >= limit) {
                    continue;
                }
                line = new FeeLine(label, new ArrayList<>(), snippet(text, matcher.start(), matcher.end()));
                byLabel.put(label.toLowerCase(Locale.ROOT), line);
            }
            line.amounts().add(formatAmount(value));
        }
        lines.addAll(byLabel.values());
        return lines;
    }

    private static final Pattern LARGE_SUM = Pattern.compile("(?i)\\s*(?:million|billion)\\b");

    /** "$21,716 Net funding per year": a fee noun in the first two words after the amount. */
    static String labelAfter(String after) {
        String fragment = LABEL_BREAK.split(after.replace("(", ".").replace(")", "."), 2)[0].trim();
        String[] words = fragment.split("\\s+");
        for (int i = 0; i < Math.min(2, words.length); i++) {
            if (FEE_NOUN.matcher(words[i]).matches()) {
                return tidy(words, 0, Math.min(words.length, i + 4));
            }
        }
        return OTHER_AMOUNTS;
    }

    static final String OTHER_AMOUNTS = "Other amounts";

    /** "…Canadian Diplomat International Application Fee" → "Application fee"; null without a fee noun. */
    static String feeLabel(String before) {
        String[] fragments = LABEL_BREAK.split(before, -1);
        String fragment = "";
        for (int i = fragments.length - 1; i >= 0; i--) {
            if (fragments[i].chars().anyMatch(Character::isLetter)) {
                fragment = fragments[i];
                break;
            }
        }
        String[] words = fragment.trim().split("\\s+");
        int noun = -1;
        for (int i = words.length - 1; i >= 0 && noun < 0; i--) {
            if (FEE_NOUN.matcher(words[i].replaceAll("[^A-Za-z]", "")).matches()) {
                noun = i;
            }
        }
        if (noun < 0) {
            return null;
        }
        int from = noun > 0 && !words[noun - 1].isEmpty() && Character.isUpperCase(words[noun - 1].charAt(0))
                && words[noun - 1].chars().allMatch(Character::isLetter) ? noun - 1 : noun;
        int to = Math.min(words.length, noun + 4);
        return tidy(words, from, to);
    }

    /**
     * Words from..to as a label in sentence case, stopping before an unclosed bracket
     * ("Tuition per year (plus annual increase" → "Tuition per year").
     */
    private static String tidy(String[] words, int from, int to) {
        StringBuilder label = new StringBuilder();
        for (int i = from; i < to; i++) {
            String word = words[i];
            if (i > from && word.startsWith("(") && !word.endsWith(")")) {
                break;
            }
            if (i > from && !word.equalsIgnoreCase("per") && finder.text.Tokens.isStopword(word.toLowerCase(Locale.ROOT))) {
                break; // "Awards with a mean" → "Awards"
            }
            if (word.endsWith(")") && !word.contains("(")) {
                word = word.substring(0, word.length() - 1);
            }
            boolean capitalised = word.length() > 1 && Character.isUpperCase(word.charAt(0))
                    && word.substring(1).equals(word.substring(1).toLowerCase(Locale.ROOT));
            label.append(label.isEmpty() ? "" : " ").append(i > from && capitalised ? word.toLowerCase(Locale.ROOT) : word);
        }
        String out = label.toString().replaceAll("[,(]+$", "").trim();
        return out.isEmpty() ? OTHER_AMOUNTS : Character.toUpperCase(out.charAt(0)) + out.substring(1);
    }

    static Double parseAmount(String money) {
        try {
            return Double.parseDouble(money.replaceAll("[^0-9.]", ""));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** $3000.00 → "$3,000"; $120.75 → "$120.75". */
    static String formatAmount(double value) {
        long cents = Math.round(value * 100);
        return cents % 100 == 0 ? String.format(Locale.US, "$%,d", cents / 100)
                : String.format(Locale.US, "$%,.2f", cents / 100.0);
    }

    /** One fee label with its distinct amounts in page order, and where the first one came from. */
    public record FeeLine(String label, List<String> amounts, String snippet) {}

    /** A value found in the text, its parsed date (null when it is not a date) and where it came from. */
    public record Dated(String text, LocalDate date, String snippet) {
        public boolean pastOn(LocalDate today) {
            return date != null && date.isBefore(today);
        }
    }

    public record Facts(
            List<Dated> deadlines,
            List<Dated> dates,
            List<Dated> amounts,
            List<String> emails,
            List<String> phones,
            List<String> urls,
            List<String> requirements) {

        /** These facts with {@code more} emails added after the ones found in the text (each once). */
        public Facts withEmails(List<String> more) {
            if (more == null || more.isEmpty()) {
                return this;
            }
            return new Facts(deadlines, dates, amounts, EmailExtractor.merge(emails, more, MAX_EMAILS), phones, urls,
                    requirements);
        }

        public boolean isEmpty() {
            return deadlines.isEmpty() && dates.isEmpty() && amounts.isEmpty() && emails.isEmpty()
                    && phones.isEmpty() && urls.isEmpty() && requirements.isEmpty();
        }

        public List<String> dateTexts() {
            return dates.stream().map(Dated::text).toList();
        }

        public List<String> amountTexts() {
            return amounts.stream().map(Dated::text).toList();
        }

        public int total() {
            return deadlines.size() + dates.size() + amounts.size() + emails.size() + phones.size()
                    + urls.size() + requirements.size();
        }
    }
}
