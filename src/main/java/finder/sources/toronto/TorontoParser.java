package finder.sources.toronto;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import finder.text.HtmlParser;
import java.nio.file.Path;
import java.nio.file.Files;
import java.time.Instant;
import java.io.IOException;

// Peng Guo: read Toronto's main content before the shared snapshot/index steps.
public final class TorontoParser {
    // Read the original collector's text snapshot without presenting it as fetched HTML.
    public HtmlParser.ParsedPage readSnapshot(Path file, String expectedUrl) throws IOException {
        String[] parts = Files.readString(file).replace("\r\n", "\n").split("\n", 4);
        if (parts.length < 4 || !parts[0].equals(expectedUrl) || !parts[1].startsWith("Captured: ")
                || !parts[2].isBlank()) {
            throw new IllegalArgumentException("The Toronto snapshot URL or header does not match.");
        }
        String captured = parts[1].substring("Captured: ".length()).trim();
        Instant.parse(captured);
        String text = parts[3].trim();
        if (text.startsWith("Skip to Content\n")) {
            int end = text.indexOf("\nClose Search\n");
            if (end < 0) {
                throw new IllegalArgumentException("The Toronto snapshot has an incomplete search panel.");
            }
            text = text.substring(end + "\nClose Search\n".length()).trim();
        }
        if (text.endsWith("\nNotifications")) {
            text = text.substring(0, text.length() - "\nNotifications".length()).trim();
        }
        String title = text.split("\n", 2)[0];
        if (text.length() < 200 || title.matches("(?i).*(not found|access denied|just a moment|error).*")
                || text.contains("Verifying you are human")) {
            throw new IllegalArgumentException("The Toronto snapshot has no usable page text.");
        }
        return new HtmlParser.ParsedPage(expectedUrl, title, "", text, captured);
    }

    private static final Pattern TAG = Pattern.compile(
            "(?is)<(/?)([a-z][a-z0-9:-]*)\\b((?:[^>\"']++|\"[^\"]*\"|'[^']*')*)>");
    private static final Pattern ATTRIBUTE = Pattern.compile(
            "(?i)([^\\s=/]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");
    private static final Pattern CONTROLS = Pattern.compile(
            "(?is)<(header|form|button)\\b[^>]*>.*?</\\1\\s*>");
    private static final Pattern HEADING = Pattern.compile("(?is)<h([1-6])\\b[^>]*>(.*?)</h\\1\\s*>");

    public ParsedPage parse(String html, String url) {
        String content = mainContent(HtmlParser.stripNonContent(html == null ? "" : html));
        String title = HtmlParser.title(content);
        String text = HtmlParser.visibleText(content);
        if (title.isBlank() || text.length() < 200
                || title.matches("(?i).*(not found|access denied|just a moment|error).*")
                || text.contains("Verifying you are human")) {
            throw new IllegalArgumentException("The Toronto page is empty or unavailable.");
        }

        String overview = overview(content);
        String clean = "<html><head><title>" + escape(title) + "</title>"
                + "<meta name=\"description\" content=\"" + escape(overview) + "\"></head>"
                + "<body><main>" + content + "</main></body></html>";
        return new ParsedPage(title, overview, clean);
    }

    private static String mainContent(String html) {
        Matcher tags = TAG.matcher(html);
        while (tags.find()) {
            String name = tags.group(2);
            if (!tags.group(1).isEmpty() || !(name.equalsIgnoreCase("main")
                    || name.equalsIgnoreCase("article") || hasMainRole(tags.group(3)))) {
                continue;
            }
            int start = tags.end();
            int depth = 1;
            while (tags.find()) {
                if (name.equalsIgnoreCase(tags.group(2))) {
                    depth += tags.group(1).isEmpty() ? 1 : -1;
                    if (depth == 0) {
                        return CONTROLS.matcher(html.substring(start, tags.start())).replaceAll(" ");
                    }
                }
            }
        }
        throw new IllegalArgumentException("The Toronto page has no complete main content.");
    }

    private static boolean hasMainRole(String attributes) {
        Matcher attr = ATTRIBUTE.matcher(attributes);
        while (attr.find()) {
            if (attr.group(1).equalsIgnoreCase("role")) {
                return "main".equalsIgnoreCase(attr.group(2)) || "main".equalsIgnoreCase(attr.group(3))
                        || "main".equalsIgnoreCase(attr.group(4));
            }
        }
        return false;
    }

    private static String overview(String html) {
        Matcher headings = HEADING.matcher(html);
        while (headings.find()) {
            int level = Integer.parseInt(headings.group(1));
            if (level >= 2 && level <= 4
                    && HtmlParser.visibleText(headings.group(2)).equalsIgnoreCase("Program Overview")) {
                int start = headings.end();
                int end = headings.find() ? headings.start() : html.length();
                return HtmlParser.visibleText(html.substring(start, end));
            }
        }
        return "";
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    public record ParsedPage(String title, String overview, String html) {
    }
}
