package finder.index;

import finder.crawl.AtomicFiles;
import finder.rank.BinaryHeap;
import finder.rank.MergeSort;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Search frequency: which words have been searched and how many times.
 *
 * <ul>
 *   <li>A red-black tree ({@link RedBlackTree}, adapted from the course lab) of word → times
 *       searched, across all alumni. A node holds the word together with its count, and a
 *       repeated search updates that node. The tree is self-balancing, so counting a word is
 *       O(log u) for u distinct words, and an in-order walk lists the words alphabetically.
 *       "Trending" is its top k, taken from a heap built over the tree's entries.</li>
 *   <li>Each user's recent queries in a bounded deque (newest first, no repeats), so the search
 *       bar can offer "search again".</li>
 * </ul>
 * Both are written to disk on every update (atomically) and survive a restart. Lines that do not
 * parse are skipped with a warning instead of failing startup.
 */
public final class SearchFrequency {
    public static final int RECENT_PER_USER = 8;

    private final Path file;
    private final Path historyFile;
    private final RedBlackTree counts = new RedBlackTree();
    private final Map<String, Deque<String>> recent = new HashMap<>();

    public SearchFrequency(Path file) {
        this.file = file;
        this.historyFile = file == null ? null : file.resolveSibling("search-history.tsv");
    }

    public synchronized void load() throws IOException {
        counts.clear();
        recent.clear();
        if (file != null && Files.isRegularFile(file)) {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                int tab = line.indexOf('\t');
                if (tab <= 0) {
                    continue;
                }
                String word = line.substring(0, tab).trim();
                try {
                    int count = Integer.parseInt(line.substring(tab + 1).trim());
                    if (!word.isEmpty() && count > 0) {
                        counts.insert(word, count);
                    }
                } catch (NumberFormatException ex) {
                    System.err.println("Skipping search-frequency line: " + line);
                }
            }
        }
        if (historyFile != null && Files.isRegularFile(historyFile)) {
            for (String line : Files.readAllLines(historyFile, StandardCharsets.UTF_8)) {
                String[] parts = line.split("\t", 2);
                if (parts.length == 2 && !parts[0].isBlank() && !parts[1].isBlank()) {
                    Deque<String> mine = recent.computeIfAbsent(parts[0], key -> new ArrayDeque<>());
                    if (mine.size() < RECENT_PER_USER) {
                        mine.addLast(parts[1]);
                    }
                }
            }
        }
    }

    /** Records a search by an anonymous caller (word counts only). */
    public synchronized void record(List<String> words) throws IOException {
        record(null, null, words);
    }

    /**
     * Records one search: every word's count goes up by one and, when a user is given, the query
     * moves to the front of that user's recent list. Callers pass the words worth counting (the
     * portal passes corrected, indexed, non-stopword words only).
     */
    public synchronized void record(String user, String query, List<String> words) throws IOException {
        boolean changed = false;
        if (words != null) {
            for (String word : words) {
                if (word != null && !word.isBlank()) {
                    counts.insert(word, counts.get(word) + 1);
                    changed = true;
                }
            }
        }
        boolean historyChanged = false;
        if (user != null && !user.isBlank() && query != null && !query.isBlank()) {
            String cleaned = query.trim().replaceAll("\\s+", " ");
            if (cleaned.length() > 120) {
                cleaned = cleaned.substring(0, 120);
            }
            Deque<String> mine = recent.computeIfAbsent(user, key -> new ArrayDeque<>());
            for (Iterator<String> it = mine.iterator(); it.hasNext(); ) {
                if (it.next().equalsIgnoreCase(cleaned)) {
                    it.remove();
                }
            }
            mine.addFirst(cleaned);
            while (mine.size() > RECENT_PER_USER) {
                mine.removeLast();
            }
            historyChanged = true;
        }
        if (changed) {
            save();
        }
        if (historyChanged) {
            saveHistory();
        }
    }

    public synchronized int count(String word) {
        return counts.get(word);
    }

    /** Every searched word, most searched first. */
    public synchronized List<Entry> ranking() {
        List<Entry> entries = new ArrayList<>();
        counts.forEach((word, count) -> entries.add(new Entry(word, count)));
        return MergeSort.sort(entries, Comparator.comparingInt(Entry::count).reversed().thenComparing(Entry::word));
    }

    /**
     * Removes saved words the caller no longer wants to count (typos, stopwords, words that left the
     * corpus) and recent queries that look like markup. Returns how many words were removed.
     */
    public synchronized int prune(Predicate<String> dropWord) throws IOException {
        int removed = counts.removeIf(dropWord);
        boolean historyChanged = false;
        for (Deque<String> queries : recent.values()) {
            historyChanged |= queries.removeIf(query -> query.indexOf('<') >= 0 || query.indexOf('>') >= 0);
        }
        if (removed > 0) {
            save();
        }
        if (historyChanged) {
            saveHistory();
        }
        return removed;
    }

    /** The k most searched words, popped from a heap built over the counts. */
    public synchronized List<Entry> trending(int k) {
        List<Entry> entries = new ArrayList<>();
        counts.forEach((word, count) -> entries.add(new Entry(word, count)));
        Comparator<Entry> order = Comparator.comparingInt(Entry::count)
                .thenComparing(Comparator.comparing(Entry::word).reversed());
        return BinaryHeap.of(entries, order).popTop(k);
    }

    /** A user's recent queries, newest first. */
    public synchronized List<String> recent(String user) {
        Deque<String> mine = user == null ? null : recent.get(user);
        return mine == null ? List.of() : List.copyOf(mine);
    }

    public synchronized int totalSearches() {
        int total = 0;
        for (int count : counts.values()) {
            total += count;
        }
        return total;
    }

    public synchronized void save() throws IOException {
        if (file == null) {
            return;
        }
        StringBuilder body = new StringBuilder();
        for (Entry entry : ranking()) {
            body.append(entry.word()).append('\t').append(entry.count()).append('\n');
        }
        AtomicFiles.write(file, body.toString());
    }

    private void saveHistory() throws IOException {
        if (historyFile == null) {
            return;
        }
        StringBuilder body = new StringBuilder();
        Map<String, Deque<String>> ordered = new LinkedHashMap<>(recent);
        ordered.forEach((user, queries) -> {
            for (String query : queries) {
                body.append(user).append('\t').append(query.replace('\t', ' ')).append('\n');
            }
        });
        AtomicFiles.write(historyFile, body.toString());
    }

    public record Entry(String word, int count) {}
}
