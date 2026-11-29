package finder.crawl;

import finder.text.HtmlParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Saves crawled program pages as {@code <pages>/<university>/<program-id>.html}.
 *
 * <p>The stored copy is a compacted snapshot: scripts, styles, inline SVG, comments and every
 * attribute except links and metadata are removed, and two metadata tags record where and when
 * the page was fetched. The visible text the {@link HtmlParser} reads from it is the same as from
 * the original page, but the file is a fraction of the size, so the cached demo dataset can
 * ship with the repository.
 */
public final class PageStore {
    private static final Pattern DROP_BLOCKS = Pattern.compile(
            "(?is)<(script|style|noscript|svg|template|iframe|form|button|select|picture|video|audio)\\b[^>]*>.*?</\\1\\s*>");
    private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?-->");
    private static final Pattern VOID_MEDIA = Pattern.compile("(?is)<(img|source|input|link(?![^>]*canonical))\\b[^>]*>");
    private static final Pattern TAG_WITH_ATTRIBUTES = Pattern.compile(
            "(?is)<([a-z][a-z0-9]*)\\b((?:[^>\"']|\"[^\"]*\"|'[^']*')*)>");
    private static final Pattern KEPT_ATTRIBUTE = Pattern.compile(
            "(?is)\\b(href|name|content|rel|charset)\\s*=\\s*(\"[^\"]*\"|'[^']*')");
    private static final Pattern MAIN = Pattern.compile("(?is)<main\\b[^>]*>.*?</main>");
    private static final Pattern ARTICLE = Pattern.compile("(?is)<article\\b[^>]*>.*?</article>");
    private static final Pattern BODY_OPEN = Pattern.compile("(?is)<body\\b[^>]*>");
    private static final Pattern TITLE = Pattern.compile("(?is)<title[^>]*>.*?</title>");
    private static final Pattern DESCRIPTION = Pattern.compile(
            "(?is)<meta[^>]*name\\s*=\\s*[\"']description[\"'][^>]*>|<meta[^>]*content\\s*=\\s*[\"'][^\"']*[\"'][^>]*name\\s*=\\s*[\"']description[\"'][^>]*>");

    private PageStore() {}

    public static Path pagePath(Path pagesDir, String universityId, String programId) {
        return pagesDir.resolve(sanitize(universityId)).resolve(sanitize(programId) + ".html");
    }

    /** Legacy location used before pages were grouped by university. */
    public static Path legacyPagePath(Path pagesDir, String programId) {
        return pagesDir.resolve(sanitize(programId) + ".html");
    }

    public static Saved save(Path pagesDir, String universityId, String programId, String url, String html)
            throws IOException {
        if (html == null || html.isBlank()) {
            throw new IOException("No HTML to save for " + programId);
        }
        Path root = pagesDir.toAbsolutePath().normalize();
        Path target = pagePath(root, universityId, programId).normalize();
        if (!target.startsWith(root)) {
            throw new IOException("Refusing page id that escapes the pages directory: " + programId);
        }
        String compact = compact(html, url == null ? "" : url, Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        AtomicFiles.write(target, compact);
        HtmlParser.ParsedPage parsed = HtmlParser.parseHtml(compact);
        return new Saved(sanitize(programId), target, parsed.text().length());
    }

    /** Older single-folder API kept for the UBC Selenium crawler and its tests. */
    public static Saved saveHtml(String id, String url, String html, String about, Path dir) throws IOException {
        if (html == null) {
            throw new IOException("No HTML to save for " + id);
        }
        String safeId = sanitize(id);
        Path root = dir.toAbsolutePath().normalize();
        Files.createDirectories(root);
        Path htmlPath = root.resolve(safeId + ".html").normalize();
        Path txtPath = root.resolve(safeId + ".txt").normalize();
        if (!htmlPath.startsWith(root) || !txtPath.startsWith(root)) {
            throw new IOException("Refusing page id that escapes the pages directory: " + id);
        }
        String withUrl = ensureUrlMeta(html, url == null ? "" : url);
        AtomicFiles.write(htmlPath, withUrl);
        HtmlParser.ParsedPage parsed = HtmlParser.parseHtml(withUrl);
        AtomicFiles.write(txtPath, parsed.text());
        return new Saved(safeId, htmlPath, parsed.text().length());
    }

    /**
     * Compacts a fetched page. Prefers the {@code <main>} element, then an {@code <article>}, because that is
     * where program content lives on these sites; falls back to the whole body.
     */
    public static String compact(String html, String url, String fetchedAt) {
        String source = COMMENT.matcher(html).replaceAll("");
        String title = firstMatch(TITLE, source);
        String description = firstMatch(DESCRIPTION, source);
        String content = firstMatch(MAIN, source);
        if (content.length() < 2_000) {
            content = firstMatch(ARTICLE, source);
        }
        if (content.length() < 1_500) {
            content = body(source);
        }
        content = DROP_BLOCKS.matcher(content).replaceAll(" ");
        content = VOID_MEDIA.matcher(content).replaceAll("");
        content = stripAttributes(content);
        content = content.replaceAll("[ \\t\\x0B\\f\\r]+", " ").replaceAll("\\s*\\n\\s*", "\n").trim();
        StringBuilder out = new StringBuilder(content.length() + 512);
        out.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n");
        out.append("<meta name=\"finder-source-url\" content=\"").append(escapeAttribute(url)).append("\">\n");
        out.append("<meta name=\"finder-fetched-at\" content=\"").append(escapeAttribute(fetchedAt)).append("\">\n");
        if (!title.isEmpty()) {
            out.append(stripAttributes(title)).append('\n');
        }
        if (!description.isEmpty()) {
            out.append(stripAttributes(description)).append('\n');
        }
        out.append("</head>\n<body>\n").append(content).append("\n</body>\n</html>\n");
        return out.toString();
    }

    public static String sanitize(String id) {
        if (id == null || id.isBlank()) {
            return "page";
        }
        String safe = id.trim().replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.isBlank() || safe.equals(".") || safe.equals("..")) {
            return "page";
        }
        return safe;
    }

    static String ensureUrlMeta(String html, String url) {
        if (html.contains("name=\"finder-source-url\"") || html.contains("name='finder-source-url'")) {
            return html;
        }
        String meta = "<meta name=\"finder-source-url\" content=\"" + escapeAttribute(url) + "\">";
        int head = html.toLowerCase().indexOf("<head>");
        if (head >= 0) {
            int insert = head + "<head>".length();
            return html.substring(0, insert) + meta + html.substring(insert);
        }
        return "<head>" + meta + "</head>" + html;
    }

    private static String stripAttributes(String html) {
        Matcher matcher = TAG_WITH_ATTRIBUTES.matcher(html);
        StringBuilder out = new StringBuilder(html.length());
        while (matcher.find()) {
            StringBuilder tag = new StringBuilder("<").append(matcher.group(1).toLowerCase());
            Matcher kept = KEPT_ATTRIBUTE.matcher(matcher.group(2));
            while (kept.find()) {
                tag.append(' ').append(kept.group(1).toLowerCase()).append('=').append(kept.group(2));
            }
            if (matcher.group(2).trim().endsWith("/")) {
                tag.append('/');
            }
            tag.append('>');
            matcher.appendReplacement(out, Matcher.quoteReplacement(tag.toString()));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /**
     * From the first {@code <body>} to the last {@code </body>}. A lazy regex would stop at a
     * {@code </body>} inside an embedded iframe document, which McGill's pages contain.
     */
    private static String body(String html) {
        Matcher open = BODY_OPEN.matcher(html);
        if (!open.find()) {
            return html;
        }
        int close = html.toLowerCase(java.util.Locale.ROOT).lastIndexOf("</body>");
        return close > open.end() ? html.substring(open.end(), close) : html.substring(open.end());
    }

    private static String firstMatch(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group() : "";
    }

    private static String escapeAttribute(String value) {
        return value.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
    }

    public record Saved(String id, Path html, int textLength) {}
}
