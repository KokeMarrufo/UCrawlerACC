package finder.portal;

import finder.crawl.Program;
import finder.regex.FieldValidator;
import finder.universities.Corpus;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Three applications from fictional alumni, added when the portal starts so the advisor desk has
 * something to review in a demo: Priya's original statement, Omar's near copy of it, and Lena's
 * statement lifted from the Windsor MAC page. Each is added only if that applicant has never applied
 * to that program, so restarting never duplicates them, and they go through the normal
 * {@link ApplicationStore#submit} validation. The applicants are not accounts and cannot sign in.
 */
final class DemoApplications {
    private DemoApplications() {}

    record Seed(String username, String programId, String fullName, String email, String phone, String gpa,
                String statement) {}

    static final List<Seed> SEEDS = List.of(
            new Seed("demo.priya", "VGMMDS", "Priya Shah", "priya.shah@example.com", "4165550142", "3.82",
                    "I studied statistics at the University of Waterloo and spent two years as a data analyst at a "
                            + "Toronto health insurer, where I built claim forecasting models in Python and SQL. I want to "
                            + "join the Master of Data Science because its condensed, capstone-driven format matches how I "
                            + "learn best: by working on real data with a team. After graduating I plan to move into machine "
                            + "learning engineering for public health agencies, where better models can shorten wait times "
                            + "for patients."),
            new Seed("demo.omar", "VGMMDS", "Omar Haddad", "omar.haddad@example.com", "5195550187", "3.41",
                    "I studied computer engineering at the University of Windsor and spent two years as a data analyst "
                            + "at a Toronto health insurer, where I built claim forecasting models in Python and SQL. I want "
                            + "to join the Master of Data Science because its condensed, capstone-driven format matches how I "
                            + "learn best: by working on real data with a team. After graduating I plan to move into machine "
                            + "learning engineering for hospitals, where better models can shorten wait times for patients."),
            new Seed("demo.lena", "UW8A6F79DF61", "Lena Fischer", "lena.fischer@example.com", "6135550119", "3.55",
                    "I am applying because this is a course-based, professional program that will provide students with "
                            + "a solid foundation of the industry oriented practical aspects of computer science. The skills "
                            + "and knowledge gained from this program will allow you to develop a successful career in the "
                            + "growing software industry through practical projects, internships and in-class training. I "
                            + "worked three years in IT support in Hamburg."));

    /** Adds the seeds that are missing; returns how many were added. */
    static int seed(ApplicationStore store, Corpus corpus, LocalDate today) throws IOException {
        int added = 0;
        String term = FieldValidator.upcomingTerms(today, 6).get(1);
        for (Seed seed : SEEDS) {
            Program program = corpus.programById(seed.programId());
            boolean present = store.all().stream()
                    .anyMatch(a -> a.username().equals(seed.username()) && a.programId().equals(seed.programId()));
            if (program == null || present) {
                continue;
            }
            Map<String, String> form = Map.of("fullName", seed.fullName(), "email", seed.email(), "phone", seed.phone(),
                    "gpa", seed.gpa(), "startTerm", term, "website", "", "statement", seed.statement());
            if (store.submit(seed.username(), program.getId(), program.getUniversityId(), program.getName(), form).ok()) {
                added++;
            }
        }
        return added;
    }
}
