package finder.crawl;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads a saved catalog CSV with no browser and no Selenium.
 * Columns are matched by header name, so a file that only has some of the
 * {@link Columns} still loads; missing cells become empty strings.
 */
public final class CatalogLoader {
    private CatalogLoader() {}

    public static List<Program> load(Path csv) throws IOException {
        if (csv == null || !Files.isRegularFile(csv)) {
            throw new IOException("Catalog file not found: " + csv);
        }
        List<List<String>> rows = CsvRows.read(csv);
        if (rows.isEmpty()) {
            return List.of();
        }
        List<String> header = rows.get(0);
        Map<String, Integer> columns = new HashMap<>();
        for (int i = 0; i < header.size(); i++) {
            columns.put(header.get(i).trim(), i);
        }
        if (!columns.containsKey(Columns.PROGRAM_NAME)) {
            throw new IOException("Catalog " + csv.getFileName() + " has no \"" + Columns.PROGRAM_NAME + "\" column.");
        }
        List<Program> programs = new ArrayList<>();
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            Program program = new Program(
                    cell(row, columns, Columns.SPECIALIZATION),
                    cell(row, columns, Columns.PROGRAM_NAME),
                    cell(row, columns, Columns.FACULTY),
                    cell(row, columns, Columns.URL));
            for (String column : Columns.stored()) {
                program.setDetail(column, cell(row, columns, column));
            }
            programs.add(program);
        }
        return programs;
    }

    private static String cell(List<String> row, Map<String, Integer> columns, String name) {
        Integer index = columns.get(name);
        if (index == null || index < 0 || index >= row.size()) {
            return "";
        }
        String value = row.get(index);
        return value == null ? "" : value.trim();
    }
}
