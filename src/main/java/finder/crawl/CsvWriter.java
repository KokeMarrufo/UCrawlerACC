package finder.crawl;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Saves programs to a CSV file that opens in Excel.
 * The file is written to a temporary sibling first and only then moved over the
 * real catalog, and an empty crawl never replaces a catalog that already has rows.
 */
public class CsvWriter {

    public static void save(List<Program> programs, String filePath) throws IOException {
        save(programs, Paths.get(filePath));
    }

    public static void save(List<Program> programs, Path path) throws IOException {
        if (programs == null || programs.isEmpty()) {
            throw new IOException("Refusing to write an empty catalog to " + path
                    + ". The previous file is kept.");
        }
        StringBuilder out = new StringBuilder();
        // BOM so Excel reads the file as UTF-8 (accents, en dashes, etc.)
        out.append('\uFEFF');
        out.append(toCsvLine(Columns.all())).append('\n');
        for (Program p : programs) {
            List<String> row = new ArrayList<>(List.of(
                    p.getSpecialization(), p.getName(), p.getFaculty(), p.getUrl()));
            for (String column : Columns.stored()) {
                row.add(p.getDetail(column));
            }
            out.append(toCsvLine(row)).append('\n');
        }
        AtomicFiles.write(path, out.toString());
        System.out.println("Saved " + programs.size() + " programs to " + path.toAbsolutePath());
    }

    // Joins values into one CSV line, quoting each one.
    private static String toCsvLine(List<String> values) {
        List<String> quoted = new ArrayList<>();
        for (String v : values) {
            quoted.add(CsvRows.quote(v));
        }
        return String.join(",", quoted);
    }

    /** Reads back the number of data rows, used by tests and the crawl report. */
    public static int rowCount(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            return 0;
        }
        return Math.max(0, CsvRows.read(path).size() - 1);
    }
}
