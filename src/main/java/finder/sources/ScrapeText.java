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
 * Small helpers the per-university detail scrapers share for reading fields out of raw HTML
 * fetched over HTTP: the text of a fragment, the part of a page between two headings, the rows
 * of a table, the first match of a pattern. Each university's scraper decides which fields to
 * read and where they are; this class only does the string work, with the project's own
 * {@link HtmlParser} and regular expressions (no third-party HTML library).
 */
public final class ScrapeText {
    private static final Pattern ROW = Pattern.compile("(?is)<tr\\b[^>]*>(.*?)</tr>");
    private static final Pattern CELL = Pattern.compile("(?is)<t[dh]\\b[^>]*>(.*?)</t[dh]>");
    private static final Pattern PARAGRAPH = Pattern.compile("(?is)<p\\b[^>]*>(.*?)</p>");
    /** "Minimum TOEFL: IBT-92", "IELTS of 6.5", "PTE Academic 65": a test name and its first score. */
    private static final Pattern ENGLISH_TEST = Pattern.compile(
            "\\b(TOEFL|IELTS|Pearson|PTE|Duolingo|CAEL|MELAB|CanTEST)\\b[^0-9.;]{0,40}?(\\d{1,3}(?:\\.\\d)?)");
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
        List<String> found = new ArrayList<>();
        if (html == null) {
            return found;
        }
        Matcher matcher = pattern.matcher(html);
        while (matcher.find()) {
            String value = text(matcher.group(1));
            if (!value.isEmpty()) {
                found.add(value);
            }
        }
        return found;
    }

    /** Each table row as the text of its cells (th and td), in order. Rows without cells are skipped. */
    public static List<List<String>> rows(String tableHtml) {
        List<List<String>> rows = new ArrayList<>();
        if (tableHtml == null) {
            return rows;
        }
        Matcher row = ROW.matcher(tableHtml);
        while (row.find()) {
            List<String> cells = new ArrayList<>();
            Matcher cell = CELL.matcher(row.group(1));
            while (cell.find()) {
                cells.add(text(cell.group(1)));
            }
            if (!cells.isEmpty()) {
                rows.add(cells);
            }
        }
        return rows;
    }

    /** Text of the first non-empty paragraph in the fragment, or empty. */
    public static String firstParagraph(String html) {
        List<String> paragraphs = all(PARAGRAPH, html);
        return paragraphs.isEmpty() ? "" : paragraphs.get(0);
    }

    /**
     * English test minimums named in a text, one per test, e.g. "TOEFL 92; IELTS 6.5; Pearson 65".
     * Empty when the text names no test with a score.
     */
    public static String englishTests(String text) {
        Map<String, String> tests = new LinkedHashMap<>();
        if (text != null) {
            Matcher matcher = ENGLISH_TEST.matcher(text);
            while (matcher.find()) {
                tests.putIfAbsent(matcher.group(1), matcher.group(2));
            }
        }
        List<String> parts = new ArrayList<>();
        tests.forEach((test, score) -> parts.add(test + " " + score));
        return String.join("; ", parts);
    }

    /** "six years" → "6 years"; digits are left alone. */
    public static String digits(String phrase) {
        if (phrase == null) {
            return "";
        }
        String out = phrase.trim();
        for (Map.Entry<String, String> entry : NUMBER_WORDS.entrySet()) {
            out = out.replaceAll("(?i)\\b" + entry.getKey() + "\\b", entry.getValue());
        }
        return out;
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
