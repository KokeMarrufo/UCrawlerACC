package finder.sources;

import finder.crawl.AtomicFiles;
import finder.crawl.CrawlReport;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The last finished crawl per university, kept in {@code data/crawl-status.tsv} so the portal can
 * say when the bundled snapshot was taken, how it was crawled (Selenium, HTTP, or the HTTP fallback
 * when Selenium was unavailable) and whether the last refresh had failures.
 * A corrupt line is skipped; a missing file means "never crawled from this copy".
 */
public final class CrawlStatusStore {
    public static final String FILE = "crawl-status.tsv";

    private CrawlStatusStore() {}

    public static synchronized void record(Path dataDir, String universityId, CrawlReport report) {
        try {
            Map<String, Entry> entries = new LinkedHashMap<>(load(dataDir));
            entries.put(universityId, new Entry(universityId, Instant.now().toString(), report.pagesSaved(),
                    report.programs(), report.failures().size(), report.summary().replace('\t', ' '), report.method()));
            StringBuilder out = new StringBuilder("# university\tfinished\tpages_saved\tprograms\tfailures\tsummary\tmethod\n");
            for (Entry entry : entries.values()) {
                out.append(entry.universityId()).append('\t').append(entry.finishedAt()).append('\t')
                        .append(entry.pagesSaved()).append('\t').append(entry.programs()).append('\t')
                        .append(entry.failures()).append('\t').append(entry.summary()).append('\t')
                        .append(entry.method()).append('\n');
            }
            AtomicFiles.write(dataDir.resolve(FILE), out.toString());
        } catch (IOException ex) {
            System.err.println("Could not save crawl status: " + ex.getMessage());
        }
    }

    public static synchronized Map<String, Entry> load(Path dataDir) {
        Map<String, Entry> entries = new LinkedHashMap<>();
        Path file = dataDir.resolve(FILE);
        if (!Files.isRegularFile(file)) {
            return entries;
        }
        try {
            List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
            for (String line : lines) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.split("\t", -1);
                if (parts.length < 6) {
                    continue;
                }
                try {
                    entries.put(parts[0], new Entry(parts[0], parts[1], Integer.parseInt(parts[2]),
                            Integer.parseInt(parts[3]), Integer.parseInt(parts[4]), parts[5],
                            parts.length > 6 ? parts[6].trim() : ""));
                } catch (NumberFormatException ignored) {
                    // Skip a hand-edited line rather than failing startup.
                }
            }
        } catch (IOException ex) {
            System.err.println("Could not read crawl status: " + ex.getMessage());
        }
        return entries;
    }

    /** One run; {@code method} is empty for lines written before the method column existed. */
    public record Entry(String universityId, String finishedAt, int pagesSaved, int programs, int failures, String summary,
                        String method) {}
}
