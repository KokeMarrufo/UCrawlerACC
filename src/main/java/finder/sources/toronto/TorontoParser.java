package finder.sources.toronto;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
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

    public ParsedPage parse(String html, String url) {
        Document document = Jsoup.parse(html, url);
        Element main = document.selectFirst("main,[role=main],article");
        if (main == null) {
            throw new IllegalArgumentException("The Toronto page has no main content.");
        }
        main.select("script,style,nav,header,footer,form,button,noscript").remove();
        Element heading = main.selectFirst("h1");
        String text = main.text();
        if (heading == null || text.length() < 200
                || heading.text().matches("(?i).*(not found|access denied|just a moment|error).*")
                || text.contains("Verifying you are human")) {
            throw new IllegalArgumentException("The Toronto page is empty or unavailable.");
        }
        String overview = section(main, "Program Overview");
        Document clean = Document.createShell(url);
        clean.title(heading.text());
        if (!overview.isEmpty()) {
            clean.head().appendElement("meta").attr("name", "description").attr("content", overview);
        }
        // A main wrapper prevents the shared compactor from falling back to page navigation.
        clean.body().appendElement("main").html(main.html());
        return new ParsedPage(heading.text(), overview, clean.outerHtml());
    }

    private String section(Element main, String name) {
        for (Element heading : main.select("h2,h3,h4")) {
            if (!heading.text().equalsIgnoreCase(name)) {
                continue;
            }
            StringBuilder result = new StringBuilder();
            for (Element element = heading.nextElementSibling(); element != null; element = element
                    .nextElementSibling()) {
                if (element.normalName().matches("h[1-6]")) {
                    break;
                }
                if (!element.text().isBlank()) {
                    result.append(element.text()).append('\n');
                }
            }
            return result.toString().trim();
        }
        return "";
    }

    public record ParsedPage(String title, String overview, String html) {
    }
}
