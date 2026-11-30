package finder.sources;

import finder.crawl.CsvRows;
import finder.crawl.CsvWriter;
import finder.crawl.Program;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Splits the group's earlier combined export (one row per program, a {@code source} column naming
 * the university, 51 columns that differ per school) into one catalog CSV per university in the
 * shared schema. Each school's {@link UniversitySource#fromCombinedRow} owns its normalization.
 */
public final class CombinedCsvImporter {
    private static final Map<String, String> SOURCE_NAMES = Map.of(
            "ubc", "ubc",
            "toronto", "toronto",
            "alberta", "alberta",
            "windsor", "windsor",
            "mcgill", "mcgill");

    private CombinedCsvImporter() {}

    /** Reads the export and groups normalized programs by source id. Rows with an unknown source are counted, not dropped silently. */
    public static Result read(Path combined) throws IOException {
        List<List<String>> rows = CsvRows.read(combined);
        if (rows.isEmpty()) {
            throw new IOException("The combined export " + combined + " is empty.");
        }
        List<String> header = rows.get(0);
        int sourceColumn = header.indexOf("source");
        if (sourceColumn < 0) {
            throw new IOException("The combined export has no \"source\" column.");
        }
        Map<String, List<Program>> bySource = new LinkedHashMap<>();
        Map<String, Set<String>> seen = new HashMap<>();
        int unknown = 0;
        int duplicates = 0;
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            Map<String, String> cells = new HashMap<>();
            for (int c = 0; c < header.size() && c < row.size(); c++) {
                cells.put(header.get(c), row.get(c));
            }
            String sourceName = cells.getOrDefault("source", "").trim().toLowerCase(Locale.ROOT);
            UniversitySource source = SourceRegistry.byId(SOURCE_NAMES.get(sourceName));
            if (source == null) {
                unknown++;
                continue;
            }
            Program program = source.fromCombinedRow(cells);
            String key = program.getUrl() + "\u0000" + program.getName();
            if (!seen.computeIfAbsent(source.id(), k -> new HashSet<>()).add(key)) {
                duplicates++;
                continue;
            }
            bySource.computeIfAbsent(source.id(), k -> new ArrayList<>()).add(program);
        }
        return new Result(bySource, unknown, duplicates);
    }

    /** Writes the selected universities' catalogs. Existing files for other universities are untouched. */
    public static Map<String, Integer> write(Result result, Path dataDir, Set<String> only) throws IOException {
        Map<String, Integer> written = new LinkedHashMap<>();
        for (Map.Entry<String, List<Program>> entry : result.bySource().entrySet()) {
            if (only != null && !only.isEmpty() && !only.contains(entry.getKey())) {
                continue;
            }
            UniversitySource source = SourceRegistry.byId(entry.getKey());
            CsvWriter.save(entry.getValue(), dataDir.resolve(source.csvFileName()));
            written.put(entry.getKey(), entry.getValue().size());
        }
        return written;
    }

    public record Result(Map<String, List<Program>> bySource, int unknownSource, int duplicates) {
        public int total() {
            return bySource.values().stream().mapToInt(List::size).sum();
        }
    }
}
