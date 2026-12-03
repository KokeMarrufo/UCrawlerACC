package finder.sources;

import finder.text.HtmlParser;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * These small helpers are the per-university detail scrapers that share the ability to read fields out of raw HTML
 * fetched over HTTP: the text of a fragment, the part of a page between two headings, the rows
 * of a table, and the first match of a pattern. Each university's scraper decides which fields to
 * read and where they are. This class only performs string operations using the project's own
 * {@link HtmlParser} and regular expressions, not a third-party HTML library.
 */
public final class ScrapeText {
    private static final Pattern ROW = Pattern.compile("(?is)<tr\\b[^>]*>(.*?)</tr>");
    private static final Pattern CELL = Pattern.compile("(?is)<t[dh]\\b[^>]*>(.*?)</t[dh]>");
    private static final Pattern PARAGRAPH = Pattern.compile("(?is)<p\\b[^>]*>(.*?)</p>");
    private static final String TESTS = "(TOEFL|IELTS|Pearson|PTE|Duolingo|CAEL|MELAB|CanTEST)";
    private static final Pattern TEST_NAME = Pattern.compile("\\b" + TESTS + "\\b");
    /**
     * Score before the name, as Alberta writes it: "an overall score of 70 on the CAEL",
     * "a band score of 7.0 on IELTS". Read first, so "with at least 60 on each subtest" or the next
     * test's score is never taken instead.
     */
    private static final Pattern SCORE_THEN_TEST = Pattern.compile(
            "(\\d{1,3}(?:\\.\\d)?)\\s+(?:on|in|for)\\s+(?:the\\s+)?" + TESTS + "\\b");
    /**
     * Name before the score: "Minimum TOEFL: IBT-92", "IELTS of 6.5", "PTE Academic 65". A number
     * followed by "on the <Name>" belongs to that other test and is not taken.
     */
    private static final Pattern TEST_THEN_SCORE = Pattern.compile(
            "\\b" + TESTS + "\\b[^0-9.;]{0,40}?(\\d{1,3}(?:\\.\\d)?)(?!\\d|\\.\\d)(?!\\s+(?:on|in|for)\\s+(?:the\\s+)?[A-Z])");
    private static final Map<String, String> NUMBER_WORDS = Map.ofEntries(
            Map.entry("one", "1"), Map.entry("two", "2"), Map.entry("three", "3"), Map.entry("four", "4"),
            Map.entry("five", "5"), Map.entry("six", "6"), Map.entry("seven", "7"), Map.entry("eight", "8"),
            Map.entry("nine", "9"), Map.entry("ten", "10"));

    private ScrapeText() {}

    /** Visible text of an HTML fragment, one line, entities decoded. Empty for null. */
    public static String text(String html) {
        return HtmlParser.inlineText(html);
    }

    /**
     * The HTML after the first match of {@code start} and before the next match of {@code end}
     * (or the end of the page when {@code end} never matches). Empty when {@code start} is missing.
     */
    public static String between(String html, Pattern start, Pattern end) {
        if (html == null) {
            return "";
        }
        Matcher from = start.matcher(html);
        if (!from.find()) {
            return "";
        }
        Matcher to = end.matcher(html);
        int stop = to.find(from.end()) ? to.start() : html.length();
        return html.substring(from.end(), stop);
    }

    /** Group 1 of the first match, trimmed, or empty. */
    public static String first(Pattern pattern, String text) {
        if (text == null) {
            return "";
        }
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    /** Text of every match's group 1, in page order, blanks dropped. */
    public static List<String> all(Pattern pattern, String html) {
        List<String> result = new ArrayList<>();
        if (html == null) {
            return result;
        }
        Matcher matcher = pattern.matcher(html);
        while (matcher.find()) {
            String value = text(matcher.group(1));
            if (!value.isEmpty()) {
                result.add(value);
            }
        }
        return result;
    }

    /** Each table row as the text of its cells (th and td), in order. Rows without cells are skipped. */
    public static List<List<String>> rows(String tableHtml) {
        List<List<String>> result = new ArrayList<>();
        if (tableHtml == null) {
            return result;
        }
        Matcher row = ROW.matcher(tableHtml);
        while (row.find()) {
            List<String> cells = new ArrayList<>();
            Matcher cell = CELL.matcher(row.group(1));
            while (cell.find()) {
                cells.add(text(cell.group(1)));
            }
            if (!cells.isEmpty()) {
                result.add(cells);
            }
        }
        return result;
    }

    /** Text of the first non-empty paragraph in the fragment, or empty. */
    public static String firstParagraph(String html) {
        List<String> paragraphs = all(PARAGRAPH, html);
        return paragraphs.isEmpty() ? "" : paragraphs.getFirst();
    }

    /**
     * English test minimums named in a text, one per test, e.g. "TOEFL 92; IELTS 6.5; Pearson 65".
     * Empty when the text names no test with a score.
     */
    public static String englishTests(String text) {
        if (text == null) {
            return "";
        }
        // test name -> score; "70 on the CAEL" wins over "CAEL ... 60"
        Map<String, String> scores = new LinkedHashMap<>();
        Matcher before = SCORE_THEN_TEST.matcher(text);
        while (before.find()) {
            scores.putIfAbsent(before.group(2), before.group(1));
        }
        Matcher after = TEST_THEN_SCORE.matcher(text);
        while (after.find()) {
            scores.putIfAbsent(after.group(1), after.group(2));
        }
        // listed in the order the test names first appear in the text
        Map<String, String> ordered = new LinkedHashMap<>();
        Matcher name = TEST_NAME.matcher(text);
        while (name.find()) {
            String score = scores.get(name.group(1));
            if (score != null) {
                ordered.putIfAbsent(name.group(1), name.group(1) + " " + score);
            }
        }
        return String.join("; ", ordered.values());
    }

    /** "six years" → "6 years"; digits are left alone. */
    public static String digits(String phrase) {
        if (phrase == null) {
            return "";
        }
        String result = phrase.trim();
        for (Map.Entry<String, String> entry : NUMBER_WORDS.entrySet()) {
            result = result.replaceAll("(?i)\\b" + entry.getKey() + "\\b", entry.getValue());
        }
        return result;
    }

    // ---------------------------------------------------------------- money

    /** "$4317.48", "$ 10600.00", "1,558.80", "779.4", "$2 158.74" (an amount and nothing else, optional $). */
    private static final Pattern MONEY = Pattern.compile("^\\$?\\s*(\\d{1,3}(?:[ ,]?\\d{3})*|\\d+)(?:\\.(\\d{1,2}))?$");

    /**
     * An amount in the catalog's tuition format, "$4,317.48", which is what the data check
     * ({@code FieldValidator.TUITION}) accepts. Empty when the text is not a plain amount.
     */
    public static String money(String text) {
        if (text == null) {
            return "";
        }
        Matcher matcher = MONEY.matcher(text.trim());
        return matcher.matches() ? format(matcher.group(1), matcher.group(2)) : "";
    }

    private static String format(String whole, String cents) {
        long dollars = Long.parseLong(whole.replace(",", "").replace(" ", ""));
        String fraction = cents == null ? "00" : cents.length() == 1 ? cents + "0" : cents;
        return String.format(Locale.US, "$%,d.%s", dollars, fraction);
    }

    /** Sets the column only when it is empty and the value is not; returns 1 when it did, else 0. */
    public static int fill(finder.crawl.Program program, String column, String value) {
        if (value == null || value.isBlank() || !program.getDetail(column).isBlank()) {
            return 0;
        }
        program.setDetail(column, value);
        return 1;
    }

    /** Cuts a long text at a word boundary, adding an ellipsis. */
    public static String shorten(String text, int limit) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        if (trimmed.length() <= limit) {
            return trimmed;
        }
        int cut = trimmed.lastIndexOf(' ', limit);
        return trimmed.substring(0, cut > 0 ? cut : limit) + "…";
    }
}
