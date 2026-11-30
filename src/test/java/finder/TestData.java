package finder;

import finder.crawl.Columns;
import finder.crawl.Program;
import finder.sources.SourceRegistry;
import finder.universities.Corpus;
import finder.universities.SearchDocument;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** A small hand-made corpus with known answers, shared by the matcher and search tests. */
public final class TestData {
    private TestData() {}

    public static Program program(String university, String id, String name, String tuition, String deadline,
                                  String mode, String components, String applications, String offers) {
        Program program = new Program("", name, "Faculty of Testing", "https://" + university + ".example/" + id);
        program.setUniversityId(university);
        program.setDetail(Columns.PROGRAM_ID, id);
        program.setDetail(Columns.TUITION_DOMESTIC, tuition);
        program.setDetail(Columns.TUITION_INTERNATIONAL, tuition.isEmpty() ? ""
                : String.format(Locale.US, "%,.2f", Double.parseDouble(tuition.replace(",", "")) * 3));
        program.setDetail(Columns.CANADIAN_DEADLINE, deadline);
        program.setDetail(Columns.MODE_OF_DELIVERY, mode);
        program.setDetail(Columns.PROGRAM_COMPONENTS, components);
        program.setDetail(Columns.APPLICATIONS, applications);
        program.setDetail(Columns.OFFERS, offers);
        return program;
    }

    /**
     * Five programs at Windsor and McGill. "Master of Computer Science" names the subject,
     * "Electrical and Computer Engineering" mentions it more, and "Data Science" has the
     * phrase "data science" twice.
     */
    public static Corpus corpus() {
        List<Program> programs = new ArrayList<>();
        List<SearchDocument> documents = new ArrayList<>();
        add(programs, documents, program("windsor", "UW0000000001", "Master of Computer Science", "9,000.00", "15 January 2027",
                        "In person", "Coursework + Thesis required", "100", "20"),
                "Master of Computer Science. Computer science research in algorithms. Thesis-based.");
        add(programs, documents, program("windsor", "UW0000000002", "Electrical and Computer Engineering (MASc)", "7,000.00",
                        "1 February 2027", "In person", "Coursework + Thesis required", "50", "25"),
                "Electrical and computer engineering. Computer hardware, computer networks, computer vision. Science of signals.");
        add(programs, documents, program("mcgill", "MG0000000001", "Data Science (M.Sc.)", "4,000.00", "",
                        "Online", "Coursework only", "", ""),
                "Data science online. Learn data science with statistics. Application deadline: 1 March 2027. "
                        + "Contact data@mcgill.example or call 514-398-0000. IELTS 6.5 required.");
        add(programs, documents, program("mcgill", "MG0000000002", "Public Health (PhD)", "", "1 December 2025",
                        "In person", "", "40", "4"),
                "Public health research on population data. Doctoral thesis.");
        add(programs, documents, program("mcgill", "MG0000000003", "Graduate Certificate in Glaciology", "2,500.00",
                        "30 June 2027", "Hybrid", "Coursework + Project", "10", "9"),
                "Glaciers and glaciology for working professionals. Course-based certificate.");
        return Corpus.of(List.of(SourceRegistry.byId("windsor"), SourceRegistry.byId("mcgill")), programs, documents);
    }

    private static void add(List<Program> programs, List<SearchDocument> documents, Program program, String text) {
        programs.add(program);
        documents.add(new SearchDocument(program.getId(), program.getUniversityId(), program.getName(), program.getUrl(),
                text, SearchDocument.TextSource.PAGE_SNAPSHOT, program.getUniversityId() + "/" + program.getId() + ".html",
                "2026-11-01T00:00:00Z"));
    }
}
