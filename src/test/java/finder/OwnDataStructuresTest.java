package finder;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The course asks for self-implemented structures: ordering goes through our MergeSort, BinaryHeap,
 * Trie and AVL tree, never a library sort or sorted collection.
 */
class OwnDataStructuresTest {
    private static final Pattern LIBRARY_ORDERING = Pattern.compile(
            "Collections\\.sort\\(|Arrays\\.sort\\(|\\.sorted\\(|new PriorityQueue|new TreeMap|new TreeSet"
                    + "|(?<![A-Za-z])(list|out|items|entries|found|picks|hits|values|ranked|words|all)\\.sort\\(");

    @Test
    void featureCodeOrdersWithTheProjectsOwnStructures() throws IOException {
        List<String> offences = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src", "main", "java"))) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                List<String> lines = Files.readAllLines(file);
                for (int i = 0; i < lines.size(); i++) {
                    String code = lines.get(i).replaceAll("//.*$", "");
                    Matcher matcher = LIBRARY_ORDERING.matcher(code);
                    if (matcher.find() && !code.trim().startsWith("*")) {
                        offences.add(file + ":" + (i + 1) + "  " + code.trim());
                    }
                }
            }
        }
        assertEquals(List.of(), offences);
    }
}
