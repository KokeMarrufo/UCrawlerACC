package finder.universities;

import finder.crawl.CatalogLoader;
import finder.crawl.Columns;
import finder.crawl.PageStore;
import finder.crawl.Program;
import finder.index.InvertedIndex;
import finder.regex.PatternFinder;
import finder.sources.SourceRegistry;
import finder.sources.UniversitySource;
import finder.text.HtmlParser;
import finder.text.Tokens;
import finder.text.Vocabulary;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Everything the portal searches: every university's catalog, the parsed page behind each program,
 * the inverted index and the vocabulary built from those pages.
 *
 * <p>A corpus is immutable once built. A crawl builds a new one and the portal swaps the reference,
 * so a search never sees a half-built index.
 *
 * <p>Loading never fails as a whole because one university's data is bad: a missing or malformed
 * catalog, a program without an id or URL, a duplicate, or an unreadable page snapshot is skipped
 * and listed in {@link #warnings()} for the advisor's status panel.
 */
public final class Corpus {
    private final List<UniversitySource> universities;
    private final List<Program> programs;
    private final List<SearchDocument> documents;
    private final List<String> warnings;
    private final InvertedIndex index = new InvertedIndex();
    private final Vocabulary vocabulary = new Vocabulary();
    private final Map<String, Program> programById = new LinkedHashMap<>();
    private final Map<String, SearchDocument> documentById = new LinkedHashMap<>();
    private final Map<String, String> namesById = new LinkedHashMap<>();
    private final Map<String, PatternFinder.Facts> facts = new ConcurrentHashMap<>();
    private final Map<String, ProgramProfile> profiles = new ConcurrentHashMap<>();
    private volatile finder.match.SimilarPrograms similar;
    /** Where the page snapshots are, to read emails that are only in mailto links; null in memory. */
    private final Path pagesDir;

    private Corpus(List<UniversitySource> universities, List<Program> programs, List<SearchDocument> documents,
                   List<String> warnings) {
        this(universities, programs, documents, warnings, null);
    }

    private Corpus(List<UniversitySource> universities, List<Program> programs, List<SearchDocument> documents,
                   List<String> warnings, Path pagesDir) {
        this.pagesDir = pagesDir;
        this.universities = List.copyOf(universities);
        this.programs = List.copyOf(programs);
        this.documents = List.copyOf(documents);
        this.warnings = List.copyOf(warnings);
        for (Program program : this.programs) {
            programById.put(program.getId(), program);
            namesById.put(program.getId(), program.getName());
        }
        for (SearchDocument document : this.documents) {
            documentById.put(document.docId(), document);
            index.addDocument(document.docId(), document.text());
            vocabulary.addText(document.text());
        }
    }

    /** Loads every registered university from {@code dataDir}, with page snapshots under {@code dataDir/pages}. */
    public static Corpus load(Path dataDir) {
        return load(dataDir, dataDir.resolve("pages"), SourceRegistry.all());
    }

    public static Corpus load(Path dataDir, Path pagesDir) {
        return load(dataDir, pagesDir, SourceRegistry.all());
    }

    public static Corpus load(Path dataDir, Path pagesDir, List<UniversitySource> sources) {
        List<Program> programs = new ArrayList<>();
        List<SearchDocument> documents = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();
        for (UniversitySource source : sources) {
            Path csv = dataDir.resolve(source.csvFileName());
            if (!Files.isRegularFile(csv)) {
                warnings.add(source.shortName() + ": no catalog at " + csv.getFileName() + ". Run the crawler to create it.");
                continue;
            }
            List<Program> loaded;
            try {
                loaded = CatalogLoader.load(csv);
            } catch (IOException | RuntimeException ex) {
                warnings.add(source.shortName() + ": could not read " + csv.getFileName() + " (" + ex.getMessage() + ").");
                continue;
            }
            Set<String> seenUrls = new HashSet<>();
            for (Program program : loaded) {
                String id = program.getId();
                if (id.isBlank() || program.getUrl().isBlank()) {
                    warnings.add(source.shortName() + ": skipped \"" + program.getName() + "\" (no program id or URL).");
                    continue;
                }
                if (!seenIds.add(id)) {
                    warnings.add(source.shortName() + ": skipped duplicate program id " + id + ".");
                    continue;
                }
                if (!seenUrls.add(program.getUrl() + "|" + program.getName())) {
                    warnings.add(source.shortName() + ": skipped duplicate row for " + program.getUrl() + ".");
                    continue;
                }
                program.setUniversityId(source.id());
                programs.add(program);
                documents.add(documentFor(pagesDir, source.id(), program, warnings));
            }
        }
        return new Corpus(sources, programs, documents, warnings, pagesDir);
    }

    /** A corpus over programs and documents built in memory (tests, or a custom catalog). */
    public static Corpus of(List<UniversitySource> universities, List<Program> programs, List<SearchDocument> documents) {
        return new Corpus(
                universities == null ? List.of() : universities,
                programs == null ? List.of() : programs,
                documents == null ? List.of() : documents,
                List.of());
    }

    /**
     * The searchable document for a program: the parsed page snapshot when there is one (title,
     * description and visible text), otherwise the catalog fields.
     */
    public static SearchDocument documentFor(Path pagesDir, String universityId, Program program, List<String> warnings) {
        String id = program.getId();
        Path snapshot = PageStore.pagePath(pagesDir, universityId, id);
        if (!Files.isRegularFile(snapshot)) {
            snapshot = PageStore.legacyPagePath(pagesDir, id);
        }
        if (Files.isRegularFile(snapshot)) {
            try {
                HtmlParser.ParsedPage page = HtmlParser.read(snapshot);
                String url = page.url().isBlank() ? program.getUrl() : page.url();
                String text = joinLines(page.title(), page.description(), page.text());
                if (!text.isBlank()) {
                    return new SearchDocument(id, universityId, program.getName(), url, text,
                            SearchDocument.TextSource.PAGE_SNAPSHOT,
                            pagesDir.relativize(snapshot).toString().replace('\\', '/'), page.fetchedAt());
                }
                if (warnings != null) {
                    warnings.add(universityId + "/" + id + ": saved HTML has no text; checking available fallbacks.");
                }
            } catch (IOException | RuntimeException ex) {
                if (warnings != null) {
                    warnings.add(universityId + "/" + id + ": could not parse saved page (" + ex.getMessage() + ").");
                }
            }
        }
        if ("toronto".equals(universityId)) {
            Path htmlPath = PageStore.pagePath(pagesDir, universityId, id);
            String fileName = htmlPath.getFileName().toString();
            Path savedText = htmlPath.resolveSibling(fileName.substring(0, fileName.length() - 5) + ".txt");
            if (Files.isRegularFile(savedText)) {
                try {
                    HtmlParser.ParsedPage page = new finder.sources.toronto.TorontoParser()
                            .readSnapshot(savedText, program.getUrl());
                    return new SearchDocument(id, universityId, program.getName(), page.url(), page.text(),
                            SearchDocument.TextSource.TEXT_SNAPSHOT,
                            pagesDir.relativize(savedText).toString().replace('\\', '/'), page.fetchedAt());
                } catch (IOException | RuntimeException ex) {
                    if (warnings != null) {
                        warnings.add(universityId + "/" + id + ": could not read original text snapshot (" + ex.getMessage() + ").");
                    }
                }
            }
        }
        return new SearchDocument(id, universityId, program.getName(), program.getUrl(), textFromFields(program),
                SearchDocument.TextSource.CATALOG_FIELDS, "", "");
    }

    public static String textFromFields(Program program) {
        StringBuilder text = new StringBuilder();
        text.append(program.getName()).append('\n');
        text.append(program.getSpecialization()).append('\n');
        text.append(program.getFaculty()).append('\n');
        for (String column : Columns.stored()) {
            if (column.equals(Columns.PROGRAM_ID)) {
                continue;
            }
            String value = program.getDetail(column);
            if (!value.isEmpty()) {
                text.append(column).append(": ").append(value).append('\n');
            }
        }
        return text.toString();
    }

    private static String joinLines(String... parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part != null && !part.isBlank()) {
                out.append(part.trim()).append('\n');
            }
        }
        return out.toString();
    }

    /** Counts a word by reading every document's tokens: the baseline the index is measured against. */
    public static int scanCount(List<SearchDocument> documents, String word) {
        if (documents == null || word == null || word.isBlank()) {
            return 0;
        }
        String needle = Tokens.fold(word.trim());
        int count = 0;
        for (SearchDocument document : documents) {
            for (String token : Tokens.words(document.text())) {
                if (needle.equals(token)) {
                    count++;
                }
            }
        }
        return count;
    }

    public List<UniversitySource> universities() {
        return universities;
    }

    public UniversitySource university(String id) {
        for (UniversitySource source : universities) {
            if (source.id().equals(id)) {
                return source;
            }
        }
        return null;
    }

    public String universityName(String id) {
        UniversitySource source = university(id);
        return source == null ? (id == null ? "" : id) : source.name();
    }

    public List<Program> programs() {
        return programs;
    }

    public List<SearchDocument> documents() {
        return documents;
    }

    public List<String> warnings() {
        return warnings;
    }

    public InvertedIndex index() {
        return index;
    }

    public Vocabulary vocabulary() {
        return vocabulary;
    }

    public Program programById(String id) {
        return id == null ? null : programById.get(id);
    }

    public SearchDocument document(String id) {
        return id == null ? null : documentById.get(id);
    }

    public Map<String, String> namesById() {
        return Collections.unmodifiableMap(namesById);
    }

    public List<Program> programsForUniversity(String universityId) {
        if (universityId == null || universityId.isBlank()) {
            return programs;
        }
        List<Program> found = new ArrayList<>();
        for (Program program : programs) {
            if (universityId.equals(program.getUniversityId())) {
                found.add(program);
            }
        }
        return found;
    }

    /** Regex-extracted facts for a program page, computed once per corpus. */
    public PatternFinder.Facts facts(String docId) {
        SearchDocument document = document(docId);
        if (document == null) {
            return PatternFinder.extractFacts("");
        }
        return facts.computeIfAbsent(docId, id ->
                PatternFinder.extractFacts(document.text()).withEmails(mailtoEmails(document)));
    }

    /**
     * Emails that are only in the saved page's mailto links ("Email us"): the visible text never
     * contains them, so they are read from the snapshot HTML.
     */
    private List<String> mailtoEmails(SearchDocument document) {
        if (pagesDir == null || document.snapshot() == null || document.snapshot().isBlank()) {
            return List.of();
        }
        try {
            Path file = pagesDir.resolve(document.snapshot()).normalize();
            if (!file.startsWith(pagesDir.normalize()) || !Files.isRegularFile(file)) {
                return List.of();
            }
            return finder.regex.EmailExtractor.fromMailtoLinks(Files.readString(file));
        } catch (IOException | RuntimeException ex) {
            return List.of();
        }
    }

    /**
     * Word-frequency vectors of every page for "Same program at other universities", built on first
     * use (about 0.2 s for the bundled 406 pages) and kept for the life of this corpus.
     */
    public finder.match.SimilarPrograms similarPrograms() {
        finder.match.SimilarPrograms built = similar;
        if (built == null) {
            synchronized (this) {
                built = similar;
                if (built == null) {
                    built = new finder.match.SimilarPrograms(documents, index);
                    similar = built;
                }
            }
        }
        return built;
    }

    public ProgramProfile profile(String docId) {
        Program program = programById(docId);
        if (program == null) {
            return null;
        }
        return profiles.computeIfAbsent(docId, id -> ProgramProfile.of(program, document(id)));
    }

    /** Programs and saved pages per university, in registry order. */
    public List<UniversityStats> stats() {
        Map<String, int[]> counts = new LinkedHashMap<>();
        for (UniversitySource source : universities) {
            counts.put(source.id(), new int[2]);
        }
        for (SearchDocument document : documents) {
            int[] row = counts.computeIfAbsent(document.universityId(), key -> new int[2]);
            row[0]++;
            if (document.savedPage()) {
                row[1]++;
            }
        }
        List<UniversityStats> out = new ArrayList<>();
        counts.forEach((id, row) -> out.add(new UniversityStats(id, universityName(id), row[0], row[1])));
        return out;
    }

    public int savedPageCount() {
        int count = 0;
        for (SearchDocument document : documents) {
            if (document.savedPage()) {
                count++;
            }
        }
        return count;
    }

    public record UniversityStats(String id, String name, int programs, int savedPages) {}
}
