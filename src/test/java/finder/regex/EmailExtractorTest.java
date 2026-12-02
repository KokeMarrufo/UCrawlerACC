package finder.regex;

import finder.universities.Corpus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Extracting email addresses from page text and mailto links. */
class EmailExtractorTest {

    @Test
    void plainAddressesAreFoundInOrderOnce() {
        String text = "Contact grad.office@UWindsor.ca or cs-admit+fall@cs.mcgill.ca. "
                + "Questions? Write to GRAD.OFFICE@uwindsor.ca, then call.";
        assertEquals(List.of("grad.office@uwindsor.ca", "cs-admit+fall@cs.mcgill.ca"), EmailExtractor.addresses(text));
    }

    @Test
    void positionsPointAtTheAddress() {
        String text = "Email: info@ubc.ca today";
        EmailExtractor.Email email = EmailExtractor.find(text).get(0);
        assertEquals("info@ubc.ca", text.substring(email.start(), email.end()));
        assertFalse(email.obfuscated());
    }

    @Test
    void writtenOutAddressesAreDecoded() {
        assertEquals(List.of("grad.office@uwindsor.ca"),
                EmailExtractor.addresses("Reach us at grad.office [at] uwindsor [dot] ca for help."));
        assertEquals(List.of("mse.grad@utoronto.ca"), EmailExtractor.addresses("mse.grad(AT)utoronto(DOT)ca"));
        assertEquals(List.of("info@cs.ubc.ca"), EmailExtractor.addresses("info {at} cs.ubc.ca"));
        assertTrue(EmailExtractor.find("a [at] b [dot] ca").get(0).obfuscated());
        // Prose that only looks like the pattern is left alone.
        assertEquals(List.of(), EmailExtractor.addresses("Email us (at) the office. Then wait."));
        assertEquals(List.of(), EmailExtractor.addresses("Meet students (at) noon"));
    }

    @Test
    void lookalikesAreRejected() {
        assertEquals(List.of(), EmailExtractor.addresses(
                "logo@2x.png icon@3x.svg a..b@uwindsor.ca .a@uwindsor.ca a.@uwindsor.ca x@-bad.ca x@bad-.ca "
                        + "x@localhost x@ubc.c4 @ubc.ca someone@"));
    }

    @Test
    void sentenceEndingsAreNotPartOfTheAddress() {
        assertEquals(List.of("grad@uwindsor.ca"), EmailExtractor.addresses("Write to grad@uwindsor.ca."));
        assertEquals(List.of("grad@uwindsor.ca"), EmailExtractor.addresses("(grad@uwindsor.ca)"));
        assertEquals(List.of("grad@uwindsor.ca"), EmailExtractor.addresses("<grad@uwindsor.ca>;"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"a@b.ca", "first.last@sub.domain.org", "x_y+tag@uni-name.edu.sg"})
    void validAddresses(String address) {
        assertTrue(EmailExtractor.isValid(address));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "plain", "a@b", "a@b.c", "a b@c.ca", "a@b.ca extra", "logo@2x.png"})
    void invalidAddresses(String address) {
        assertFalse(EmailExtractor.isValid(address));
    }

    @Test
    void mailtoLinksAreRead() {
        String html = "<a href=\"mailto:gradstudies@ecf.utoronto.ca?subject=MEng%20question\">Contact us</a>"
                + "<a href='MAILTO:a%40ubc.ca'>A</a> <a href=\"mailto:one@x.ca,two@y.ca\">both</a>"
                + "<a href=\"mailto:GRADSTUDIES@ecf.utoronto.ca\">again</a><a href=\"/apply\">Apply</a>";
        assertEquals(List.of("gradstudies@ecf.utoronto.ca", "a@ubc.ca", "one@x.ca", "two@y.ca"),
                EmailExtractor.fromMailtoLinks(html));
        assertEquals(List.of(), EmailExtractor.fromMailtoLinks(null));
    }

    @Test
    void mergeKeepsOrderDropsCaseDuplicatesAndCaps() {
        assertEquals(List.of("a@x.ca", "b@x.ca"), EmailExtractor.merge(List.of("a@x.ca"), List.of("A@x.ca", "b@x.ca"), 5));
        assertEquals(List.of("a@x.ca"), EmailExtractor.merge(List.of("a@x.ca"), List.of("b@x.ca"), 1));
    }

    @Test
    void factsListEmailsFromTextAndAddMailtoOnes() {
        PatternFinder.Facts facts = PatternFinder.extractFacts("Email info [at] ubc [dot] ca or info@ubc.ca.");
        assertEquals(List.of("info@ubc.ca"), facts.emails());
        assertEquals(List.of("info@ubc.ca", "more@ubc.ca"), facts.withEmails(List.of("INFO@ubc.ca", "more@ubc.ca")).emails());
    }

    @Test
    void bundledPagesGainTheirMailtoOnlyAddress() {
        Corpus corpus = Corpus.load(Path.of("data"));
        // U of T engineering pages link "gradstudies@ecf.utoronto.ca" without writing it in the text.
        assertTrue(corpus.facts("UT615E68A630").emails().contains("gradstudies@ecf.utoronto.ca"),
                corpus.facts("UT615E68A630").emails().toString());
        assertTrue(corpus.facts("UT615E68A630").emails().contains("contact.bme@utoronto.ca"));
        for (var document : corpus.documents()) {
            for (String email : corpus.facts(document.docId()).emails()) {
                assertTrue(EmailExtractor.isValid(email), email + " on " + document.docId());
            }
        }
    }
}
