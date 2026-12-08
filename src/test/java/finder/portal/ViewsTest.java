package finder.portal;

import finder.crawl.Program;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Small shared formatting rules: Toronto times and short tab titles. */
class ViewsTest {

    @Test
    void storedTimesAreShownInTorontoTimeWithoutRawIso() {
        assertEquals("29 Nov 2026, 3:36 PM EST", Views.when("2026-11-29T20:36:03Z"));
        assertEquals("29 Nov 2026, 3:36 PM EST", Views.when("2026-11-29T20:36:03.967574506Z"), "fractions from the crawl log");
        assertEquals("1 Jul 2026, 8:00 AM EDT", Views.when("2026-07-01T12:00:00"), "old files without a zone are UTC");
        assertEquals("", Views.when(" "));
        assertEquals("never", Views.when("never"), "text that is not a time is left alone");
    }

    @Test
    void programPageShowsTheRateAUniversityPublishesWhenThereIsNoYearlyFigure() {
        Program p = new Program("CS", "Computer Science (M.Sc.)", "", "u");
        assertEquals("Not published", ProgramPage.tuition(null, p, false));
        p.setDetail(finder.crawl.Columns.TUITION_CREDIT_DOMESTIC, "$432.85");
        assertEquals("$432.85 per credit", ProgramPage.tuition(null, p, false));
        assertEquals("Not published", ProgramPage.tuition(null, p, true));
        assertTrue(ProgramPage.tuition(5022.12, p, false).endsWith(" per year"), "a yearly figure always wins");
    }

    @Test
    void tabTitlesStayAroundSixtyCharacters() {
        assertEquals("Search · Graduate Program Finder", Views.documentTitle("Search"));
        String longName = "Master of Applied Science in Geological Engineering and Environmental Geoscience (MASc)";
        String title = Views.documentTitle(longName);
        assertTrue(title.length() <= Views.TITLE_MAX, title);
        assertTrue(title.endsWith("…") && title.startsWith("Master of Applied Science in Geological"), title);
        assertEquals("Master of Science in Geological Engineering (MSc)", Views.documentTitle("Master of Science in Geological Engineering (MSc)"),
                "a name that fits alone drops the site name rather than being cut");
    }
}
