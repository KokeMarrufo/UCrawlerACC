package finder.sources;

import finder.crawl.Columns;
import finder.crawl.Program;
import finder.sources.mcgill.McGillSource;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for the McGill University source adapter.
 * Covers URL validation, CSV normalization, program classification,
 * stable program IDs, and HTML metadata extraction.
 */
class McGillSourceTest {

    private final McGillSource adapter = new McGillSource();

    private static final String PORTAL_ROOT =
            "https://www.mcgill.ca/gradapplicants/";

    /**
     * Checks whether a URL matches the McGill program page pattern.
     */
    private boolean matchesUrl(String candidate) {
        return adapter.programLinkPattern()
                .matcher(candidate)
                .find();
    }

    @Test
    void allowsPluralProgramsPath() {
        assertTrue(matchesUrl(
                PORTAL_ROOT + "programs/mathematics"));
    }

    @Test
    void allowsSingularProgramPath() {
        assertTrue(matchesUrl(
                PORTAL_ROOT + "program/mathematics-msc"));
    }

    @Test
    void allowsTrailingSlashOnUrl() {
        assertTrue(matchesUrl(
                PORTAL_ROOT + "program/chemistry-phd/"));
    }

    @Test
    void allowsQueryStringSuffix() {
        assertTrue(matchesUrl(
                PORTAL_ROOT + "program/chemistry-phd?view=full"));
    }

    @Test
    void blocksUnrelatedHostnames() {
        assertFalse(matchesUrl(
                "https://mirror-mcgill.ca/gradapplicants/program/chemistry-phd"));
    }

    @Test
    void blocksIndexAndSubpagePaths() {
        assertFalse(matchesUrl(
                PORTAL_ROOT + "programs"));

        assertFalse(matchesUrl(
                PORTAL_ROOT + "program/chemistry-phd/admissions"));
    }

    @Test
    void parsesResearchTrackFromRow() {
        Program entry = adapter.fromCombinedRow(Map.of(
                "Program Name", "Mathematics (M.A., Thesis)",
                "Program Link", PORTAL_ROOT + "programs/mathematics"
        ));

        assertEquals("Mathematics", entry.getSpecialization());
        assertEquals("M.A.", entry.getDetail(Columns.DEGREE));
        assertEquals("Thesis", entry.getDetail(Columns.PROGRAM_TYPE));
    }

    @Test
    void parsesCourseworkTrackFromRow() {
        Program entry = adapter.fromCombinedRow(Map.of(
                "Program Name", "Chemical Engineering (M.Eng., Non-Thesis)",
                "Program Link", PORTAL_ROOT + "program/chemical-engineering-meng"
        ));

        assertEquals("M.Eng.", entry.getDetail(Columns.DEGREE));
        assertEquals("Non-Thesis", entry.getDetail(Columns.PROGRAM_TYPE));
    }

    @Test
    void keepsExplicitDegreeAndTypeFields() {
        Program entry = adapter.fromCombinedRow(Map.of(
                "Program Name", "Mathematics",
                "Degree", "M.A.",
                "Program Type", "Thesis",
                "Program Link", PORTAL_ROOT + "program/mathematics"
        ));

        assertEquals("M.A.", entry.getDetail(Columns.DEGREE));
        assertEquals("Thesis", entry.getDetail(Columns.PROGRAM_TYPE));
    }

    @Test
    void identifiesGraduateCertificateTrack() {
        Program entry = adapter.fromCombinedRow(Map.of(
                "Program Name", "Biostatistics (Applied) Graduate Certificate",
                "Program Link", PORTAL_ROOT + "program/applied-biostatistics-cert"
        ));

        assertEquals("Graduate Certificate",
                entry.getDetail(Columns.DEGREE));

        assertEquals("Graduate Certificate",
                entry.getDetail(Columns.PROGRAM_TYPE));
    }

    @Test
    void producesUniqueIdsPerProgramVariant() {
        String endpoint = PORTAL_ROOT + "programs/mathematics";

        Program mscEntry = adapter.fromCombinedRow(Map.of(
                "Program Name", "Mathematics (M.Sc., Thesis)",
                "Program Link", endpoint
        ));

        Program phdEntry = adapter.fromCombinedRow(Map.of(
                "Program Name", "Mathematics (Ph.D.)",
                "Program Link", endpoint
        ));

        // Different program variants must have distinct IDs.
        assertNotEquals(mscEntry.getId(), phdEntry.getId());

        // Verify the expected McGill program ID format.
        assertTrue(mscEntry.getId().matches("MG[0-9A-F]{10}"));
        assertTrue(phdEntry.getId().matches("MG[0-9A-F]{10}"));
    }

    @Test
    void readsMetadataFromHtmlDocument() {
        String markup = "<html><head>"
                + "<title>Mathematics (M.Sc., Thesis)</title>"
                + "<meta name=\"description\" content=\"Research track\">"
                + "</head><body>Mathematics</body></html>";

        Program entry = adapter.extractProgram(
                PORTAL_ROOT + "programs/mathematics", markup
        );

        assertNotNull(entry);

        assertEquals("mcgill", entry.getUniversityId());
        assertEquals("M.Sc.", entry.getDetail(Columns.DEGREE));
        assertEquals("Thesis", entry.getDetail(Columns.PROGRAM_TYPE));
        assertEquals("Research track", entry.getDetail(Columns.DESCRIPTION));
    }
}