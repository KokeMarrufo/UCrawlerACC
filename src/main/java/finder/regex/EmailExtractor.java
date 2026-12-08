package finder.regex;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracting email addresses from text with regular expressions.
 *
 * <p>Three kinds of address are found:
 * <ul>
 *   <li>plain ones written in the text: {@code grad.office@uwindsor.ca};</li>
 *   <li>ones written out to hide them from spam bots: {@code grad.office [at] uwindsor [dot] ca},
 *       {@code (at)}, {@code {at}} and {@code [dot]} / {@code (dot)} forms, with or without spaces;</li>
 *   <li>ones that are only in a page's {@code mailto:} links, where the visible text says
 *       "Email us" and the address never reaches the page text.</li>
 * </ul>
 * Every candidate is then checked: no dot at either end of the name or two dots in a row, no domain
 * label that starts or ends with a hyphen, a top-level domain of letters only, and not a file name
 * that merely looks like an address ({@code logo@2x.png}). Addresses are listed once each, in the
 * order they first appear, ignoring case; the domain is shown in lower case.
 */
public final class EmailExtractor {
    // The same address pieces as the forms' email field (FieldValidator.EMAIL), so an address found
    // on a page and one an alumnus may type follow one definition.
    private static final String LOCAL = FieldValidator.EMAIL_LOCAL;
    private static final String LABEL = FieldValidator.EMAIL_LABEL;

    /** {@code name@sub.domain.ca} */
    static final Pattern PLAIN = Pattern.compile(
            "(?<![A-Za-z0-9._%+-])(" + LOCAL + ")@((?:" + LABEL + "\\.)+" + FieldValidator.EMAIL_TLD + ")(?![A-Za-z0-9-])");

    /** {@code name [at] domain [dot] ca}: the at and every dot written as a bracketed word. */
    static final Pattern OBFUSCATED = Pattern.compile(
            "(?i)(?<![A-Za-z0-9._%+-])(" + LOCAL + ")\\s*[\\[({]\\s*at\\s*[\\])}]\\s*"
                    + "(" + LABEL + "(?:(?:\\s*[\\[({]\\s*dot\\s*[\\])}]\\s*|\\.)" + LABEL + ")+)");
    private static final Pattern DOT_WORD = Pattern.compile("(?i)\\s*(?:[\\[({]\\s*dot\\s*[\\])}]|\\.)\\s*");

    /** {@code href="mailto:a@b.ca?subject=…"}; several addresses may be separated by commas. */
    private static final Pattern MAILTO = Pattern.compile("(?i)mailto:([^\"'<>\\s?#]+)");

    /** Endings that make "name@2x.png" a file, not an address. */
    private static final Set<String> FILE_ENDINGS = Set.of(
            "png", "jpg", "jpeg", "gif", "svg", "webp", "bmp", "ico", "css", "js", "pdf", "html", "htm", "php");

    private EmailExtractor() {}

    /** One address found in a text, where it was, and whether it was written out to hide it. */
    public record Email(String address, int start, int end, boolean obfuscated) {}

    /** Every valid address in {@code text} (plain and written-out ones), each once, in order. */
    public static List<Email> find(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        List<Email> all = new ArrayList<>();
        Matcher plain = PLAIN.matcher(text);
        while (plain.find()) {
            String address = normalize(plain.group(1), plain.group(2));
            if (address != null) {
                all.add(new Email(address, plain.start(), plain.end(), false));
            }
        }
        Matcher hidden = OBFUSCATED.matcher(text);
        while (hidden.find()) {
            String domain = DOT_WORD.matcher(hidden.group(2)).replaceAll(".");
            String address = normalize(hidden.group(1), domain);
            if (address != null) {
                all.add(new Email(address, hidden.start(), hidden.end(), true));
            }
        }
        all = finder.rank.MergeSort.sort(all, java.util.Comparator.comparingInt(Email::start));
        Map<String, Email> unique = new LinkedHashMap<>();
        for (Email email : all) {
            unique.putIfAbsent(email.address().toLowerCase(Locale.ROOT), email);
        }
        return new ArrayList<>(unique.values());
    }

    /** The addresses of {@link #find}, as strings. */
    public static List<String> addresses(String text) {
        List<String> out = new ArrayList<>();
        for (Email email : find(text)) {
            out.add(email.address());
        }
        return out;
    }

    /** Addresses in the {@code mailto:} links of an HTML page (URL-decoded, query dropped). */
    public static List<String> fromMailtoLinks(String html) {
        List<String> out = new ArrayList<>();
        if (html == null || html.isEmpty()) {
            return out;
        }
        Matcher matcher = MAILTO.matcher(html);
        while (matcher.find()) {
            String decoded;
            try {
                decoded = URLDecoder.decode(matcher.group(1).replace("+", "%2B"), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException ex) {
                continue;
            }
            for (String piece : decoded.replace("&#64;", "@").split("[,;]")) {
                out.addAll(addresses(piece.trim()));
            }
        }
        return merge(out, List.of(), Integer.MAX_VALUE);
    }

    /** {@code first} then the new addresses of {@code more}, each once (ignoring case), at most {@code limit}. */
    public static List<String> merge(List<String> first, List<String> more, int limit) {
        Map<String, String> unique = new LinkedHashMap<>();
        for (List<String> list : List.of(first, more)) {
            for (String address : list) {
                if (unique.size() >= limit) {
                    return new ArrayList<>(unique.values());
                }
                unique.putIfAbsent(address.toLowerCase(Locale.ROOT), address);
            }
        }
        return new ArrayList<>(unique.values());
    }

    /** True when the whole string is one valid address. */
    public static boolean isValid(String address) {
        if (address == null) {
            return false;
        }
        Matcher matcher = PLAIN.matcher(address.trim());
        return matcher.matches() && normalize(matcher.group(1), matcher.group(2)) != null;
    }

    /** {@code local@domain} with the domain in lower case, or null when it is not a real address. */
    private static String normalize(String local, String domain) {
        // A sentence can end right after an address: "write to grad@uwindsor.ca."
        String host = domain.toLowerCase(Locale.ROOT).replaceAll("\\.+$", "");
        if (local.startsWith(".") || local.endsWith(".") || local.contains("..") || host.contains("..")) {
            return null;
        }
        String[] labels = host.split("\\.");
        if (labels.length < 2) {
            return null;
        }
        String top = labels[labels.length - 1];
        if (!top.matches("[a-z]{2,24}") || FILE_ENDINGS.contains(top)) {
            return null;
        }
        for (String label : labels) {
            if (label.isEmpty() || label.startsWith("-") || label.endsWith("-")) {
                return null;
            }
        }
        return local + "@" + host;
    }
}
