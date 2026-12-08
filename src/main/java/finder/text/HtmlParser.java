package finder.text;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns raw HTML into what the rest of the finder needs: the visible text, the page
 * title, the meta description, the source URL and the outgoing links.
 * No Selenium and no third-party parser. Script, style and navigation chrome are
 * not part of the text, so word counts reflect the page content, not the site menu.
 */
public final class HtmlParser {
    private static final Pattern META_TAG = Pattern.compile("(?is)<meta\\b((?:[^>\"']|\"[^\"]*\"|'[^']*')*)>");
    // Each value ends at its own quote, so content="Master's degree" keeps the apostrophe.
    private static final Pattern ATTRIBUTE = Pattern.compile(
            "(?s)([a-zA-Z_:][-a-zA-Z0-9_:.]*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))");
    private static final Pattern CANONICAL = Pattern.compile(
            "(?is)<link[^>]*rel\\s*=\\s*[\"']canonical[\"'][^>]*href\\s*=\\s*[\"']([^\"']+)[\"'][^>]*>");
    private static final Pattern TITLE = Pattern.compile("(?is)<title[^>]*>(.*?)</title>");
    private static final Pattern H1 = Pattern.compile("(?is)<h1\\b[^>]*>(.*?)</h1>");
    private static final Pattern HREF = Pattern.compile("(?is)<a\\b[^>]*?href\\s*=\\s*[\"']([^\"'#][^\"']*)[\"']");
    private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?-->");
    // Quoted attribute values may contain '>' (Alpine.js "=>" handlers on Windsor's pages).
    private static final String ATTRIBUTES = "(?:[^>\"']|\"[^\"]*\"|'[^']*')*";
    private static final Pattern HEAD = Pattern.compile("(?is)<head\\b" + ATTRIBUTES + ">.*?</head>");
    private static final Pattern NON_CONTENT = Pattern.compile(
            "(?is)<(script|style|noscript|svg|template|iframe|nav|footer)\\b" + ATTRIBUTES + ">.*?</\\1\\s*>");
    private static final Pattern BLOCK = Pattern.compile(
            "(?is)</?(p|div|br|li|ul|ol|tr|td|th|h[1-6]|section|article|header|main|aside|table|dd|dt|blockquote)\\b"
                    + ATTRIBUTES + ">");
    private static final Pattern TAG = Pattern.compile("(?s)<[a-zA-Z/!]" + ATTRIBUTES + ">");
    // Where the page itself says its content starts: <main>, or the target of a "skip to content" link.
    private static final Pattern MAIN_START = Pattern.compile(
            "(?is)<(?:main\\b|[a-z][a-z0-9]*\\b[^>]*?\\b(?:id|name)\\s*=\\s*[\"'](?:main-content|maincontent|main)[\"'])");

    // "Go to programs search", "Back to all programs", "Skip to main content": site navigation, not content.
    private static final Pattern BACK_LINK = Pattern.compile(
            "(?is)(?:<(p|li|div|span)\\b" + ATTRIBUTES + ">\\s*)?<a\\b" + ATTRIBUTES + ">\\s*(?:[←«‹]\\s*)?"
                    + "(?:go\\s+to|back\\s+to|return\\s+to|skip\\s+to|view\\s+all)\\b[^<]{0,60}</a>\\s*(?:</\\1\\s*>)?");
    // Breadcrumb trails that survived as plain lists: "Home > Programs > ..." / "Home / Programs / ...".
    private static final Pattern BREADCRUMB = Pattern.compile(
            "(?is)<(ol|ul|p|div)\\b" + ATTRIBUTES + ">\\s*(?:<li\\b" + ATTRIBUTES + ">\\s*)?<a\\b" + ATTRIBUTES
                    + ">\\s*home\\s*</a>(?:(?!</\\1).){0,600}?</\\1\\s*>");
    private static final Pattern HEADING = Pattern.compile("(?is)(<h([2-6])\\b" + ATTRIBUTES + ">)(.*?)(</h\\2\\s*>)");
    private static final char SEGMENT = '\u0001';
    /**
     * Statistics sections ("Enrolment, Duration &amp; Other Stats" on 60 of 61 UBC pages): the same
     * template sentences and table labels ("These statistics show data for …", "ENROLMENT DATA",
     * "Admissions data refer to …") on every page, which made every UBC page match "data". The numbers
     * themselves reach the catalog through the crawler, not through the page text.
     */
    private static final Pattern STATS_HEADING = Pattern.compile(
            "(?is)<h([1-4])\\b" + ATTRIBUTES + ">[^<]{0,40}\\b(?:enrol?ments?|admissions?)\\b[^<]{0,60}"
                    + "\\b(?:stats|statistics|data)\\b[^<]{0,20}</h\\1\\s*>");

    private HtmlParser() {}

    public static ParsedPage read(Path file) throws IOException {
        if (file == null || Files.notExists(file) || Files.isDirectory(file)) {
            throw new MissingPageException(file);
        }
        return parseHtml(Files.readString(file, StandardCharsets.UTF_8));
    }

    public static ParsedPage parseHtml(String html) {
        String source = html == null ? "" : html;
        return new ParsedPage(
                extractUrl(source),
                title(source),
                description(source),
                visibleText(source),
                fetchedAt(source));
    }

    public static String extractUrl(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        String source = metaContent(html, "finder-source-url");
        if (!source.isEmpty()) {
            return decode(source).trim();
        }
        Matcher canonical = CANONICAL.matcher(html);
        if (canonical.find()) {
            return decode(canonical.group(1)).trim();
        }
        return "";
    }

    /**
     * The page title: the {@code <title>} up to its first site-name separator
     * ("Applied Computing | Faculty of Graduate Studies" gives "Applied Computing"),
     * or the first {@code <h1>} when there is no title element.
     */
    public static String title(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        Matcher title = TITLE.matcher(html);
        if (title.find()) {
            String text = inlineText(title.group(1));
            int cut = indexOfSeparator(text);
            String head = cut > 0 ? text.substring(0, cut).trim() : text;
            if (!head.isEmpty()) {
                return head;
            }
        }
        Matcher h1 = H1.matcher(html);
        return h1.find() ? inlineText(h1.group(1)) : "";
    }

    public static String description(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        String value = metaContent(html, "description");
        if (value.isEmpty()) {
            value = metaContent(html, "og:description");
        }
        return inlineText(value);
    }

    public static String fetchedAt(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        return decode(metaContent(html, "finder-fetched-at")).trim();
    }

    /** The content of the first {@code <meta>} whose name (or property) is {@code name}, or "". */
    static String metaContent(String html, String name) {
        Matcher tag = META_TAG.matcher(html);
        while (tag.find()) {
            String key = "";
            String content = null;
            Matcher attribute = ATTRIBUTE.matcher(tag.group(1));
            while (attribute.find()) {
                String attr = attribute.group(1).toLowerCase(Locale.ROOT);
                String value = attribute.group(2) != null ? attribute.group(2)
                        : attribute.group(3) != null ? attribute.group(3) : attribute.group(4);
                if (attr.equals("name") || (attr.equals("property") && key.isEmpty())) {
                    key = value.trim().toLowerCase(Locale.ROOT);
                } else if (attr.equals("content")) {
                    content = value;
                }
            }
            if (name.equals(key) && content != null) {
                return content;
            }
        }
        return "";
    }

    /** Remove comments and non-content blocks before selecting a site's main section. */
    public static String stripNonContent(String html) {
        return NON_CONTENT.matcher(COMMENT.matcher(html).replaceAll(" ")).replaceAll(" ");
    }

    /**
     * The words a reader sees in the content area. Besides scripts, styles, navigation and footers,
     * this drops back-links and breadcrumbs ("Go to programs search"), strips a section heading's
     * prefix when it only repeats the page title ("Civil and Mineral Engineering: Civil Engineering
     * MASc" becomes "Civil Engineering MASc"), and skips a block that repeats the block before it.
     */
    public static String visibleText(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        String pageTitle = title(html);
        String text = COMMENT.matcher(html).replaceAll(" ");
        text = HEAD.matcher(text).replaceAll(" ");
        Matcher main = MAIN_START.matcher(text);
        if (main.find()) {
            text = text.substring(main.start());
        }
        text = NON_CONTENT.matcher(text).replaceAll(" ");
        text = BACK_LINK.matcher(text).replaceAll(" ");
        text = BREADCRUMB.matcher(text).replaceAll(" ");
        text = withoutStatisticsSections(text);
        text = withoutTitlePrefix(text, pageTitle);
        text = BLOCK.matcher(text).replaceAll(String.valueOf(SEGMENT));
        text = TAG.matcher(text).replaceAll(" ");
        text = decode(text);
        text = text.replace('\u00a0', ' ');
        StringBuilder out = new StringBuilder(text.length());
        String previous = "";
        for (String segment : text.split(String.valueOf(SEGMENT))) {
            String clean = segment.replaceAll("\\s+", " ").trim();
            if (clean.isEmpty() || clean.equalsIgnoreCase(previous)) {
                continue;
            }
            out.append(out.isEmpty() ? "" : " ").append(clean);
            previous = clean;
        }
        return out.toString();
    }

    /** Removes each statistics section: its heading up to the next heading of the same or a higher level. */
    static String withoutStatisticsSections(String html) {
        Matcher heading = STATS_HEADING.matcher(html);
        if (!heading.find()) {
            return html;
        }
        StringBuilder out = new StringBuilder(html.length());
        int copied = 0;
        do {
            int level = heading.group(1).charAt(0) - '0';
            Matcher next = Pattern.compile("(?i)<h[1-" + level + "]\\b").matcher(html);
            int end = next.find(heading.end()) ? next.start() : html.length();
            out.append(html, copied, heading.start()).append(' ');
            copied = end;
        } while (heading.find(copied));
        return out.append(html, copied, html.length()).toString();
    }

    /** "Title: Section" headings become "Section" when "Title" is the page title. */
    private static String withoutTitlePrefix(String html, String pageTitle) {
        if (pageTitle == null || pageTitle.length() < 4) {
            return html;
        }
        String prefix = pageTitle.toLowerCase(Locale.ROOT);
        Matcher heading = HEADING.matcher(html);
        StringBuilder out = new StringBuilder(html.length());
        while (heading.find()) {
            String inner = inlineText(heading.group(3));
            String replacement = heading.group();
            if (inner.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                String rest = inner.substring(prefix.length()).replaceFirst("^\\s*[:\\-–—|]\\s*", "").trim();
                if (!rest.isEmpty() && rest.length() < inner.length()) {
                    replacement = heading.group(1) + rest + heading.group(4);
                }
            }
            heading.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        heading.appendTail(out);
        return out.toString();
    }

    /**
     * Absolute http(s) links on the page, in document order, without duplicates or fragments.
     * Relative links are resolved against {@code baseUrl}; malformed ones are skipped.
     */
    public static List<String> links(String html, String baseUrl) {
        Set<String> found = new LinkedHashSet<>();
        if (html == null || html.isEmpty()) {
            return List.of();
        }
        URI base = null;
        try {
            base = baseUrl == null || baseUrl.isBlank() ? null : new URI(baseUrl.trim());
        } catch (URISyntaxException ignored) {
            // A bad base only means relative links cannot be resolved.
        }
        Matcher matcher = HREF.matcher(html);
        while (matcher.find()) {
            String raw = decode(matcher.group(1)).trim();
            String lower = raw.toLowerCase(Locale.ROOT);
            if (lower.startsWith("mailto:") || lower.startsWith("tel:") || lower.startsWith("javascript:")) {
                continue;
            }
            try {
                URI uri = base == null ? new URI(raw.replace(" ", "%20")) : base.resolve(raw.replace(" ", "%20"));
                String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
                if (!scheme.equals("http") && !scheme.equals("https")) {
                    continue;
                }
                found.add(new URI(uri.getScheme(), uri.getAuthority(), uri.getPath(), uri.getQuery(), null).toString());
            } catch (URISyntaxException | IllegalArgumentException ignored) {
                // Skip links the page itself got wrong.
            }
        }
        return new ArrayList<>(found);
    }

    /**
     * Text of one HTML fragment (a table cell, a list item): comments and tags removed, entities
     * decoded, non-breaking and zero-width spaces dropped, whitespace collapsed. The Alberta detail
     * scraper uses it to read single fields rather than a whole page.
     */
    public static String inlineText(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        String text = TAG.matcher(COMMENT.matcher(html).replaceAll(" ")).replaceAll(" ");
        return decode(text).replace('\u00a0', ' ').replace("\u200b", "").replaceAll("\\s+", " ").trim();
    }

    private static int indexOfSeparator(String text) {
        int best = -1;
        for (String separator : List.of(" | ", " - ", " – ", " — ")) {
            int at = text.indexOf(separator);
            if (at > 0 && (best < 0 || at < best)) {
                best = at;
            }
        }
        return best;
    }

    static String decode(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != '&') {
                out.append(c);
                continue;
            }
            int semi = text.indexOf(';', i + 1);
            if (semi < 0 || semi - i > 12) {
                out.append(c);
                continue;
            }
            String entity = text.substring(i + 1, semi);
            Character decoded = decodeEntity(entity);
            if (decoded == null) {
                out.append(c);
            } else {
                out.append(decoded.charValue());
                i = semi;
            }
        }
        return out.toString();
    }

    private static Character decodeEntity(String entity) {
        return switch (entity) {
            case "amp" -> '&';
            case "lt" -> '<';
            case "gt" -> '>';
            case "quot" -> '"';
            case "apos", "#39", "#039" -> '\'';
            case "nbsp", "#160" -> ' ';
            case "ndash" -> '–';
            case "mdash" -> '—';
            case "rsquo", "lsquo" -> '\'';
            case "rdquo", "ldquo" -> '"';
            case "eacute" -> 'é';
            default -> numericEntity(entity);
        };
    }

    private static Character numericEntity(String entity) {
        try {
            if (entity.startsWith("#x") || entity.startsWith("#X")) {
                return (char) Integer.parseInt(entity.substring(2), 16);
            }
            if (entity.startsWith("#")) {
                return (char) Integer.parseInt(entity.substring(1));
            }
        } catch (NumberFormatException ex) {
            return null;
        }
        return null;
    }

    public record ParsedPage(String url, String title, String description, String text, String fetchedAt) {}
}
