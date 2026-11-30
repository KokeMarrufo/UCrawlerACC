package finder.match;

import finder.index.InvertedIndex;
import finder.universities.Corpus;
import finder.universities.SearchDocument;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimilarProgramsTest {

    private static SearchDocument doc(String id, String uni, String name, String text) {
        return new SearchDocument(id, uni, name, "https://" + uni + ".example/" + id, text,
                SearchDocument.TextSource.PAGE_SNAPSHOT, "", "");
    }

    private static SimilarPrograms build(List<SearchDocument> docs) {
        InvertedIndex index = new InvertedIndex();
        docs.forEach(d -> index.addDocument(d.docId(), d.text()));
        return new SimilarPrograms(docs, index);
    }

    /** Twelve pages per university so the per-university template rule applies. */
    private static List<SearchDocument> corpus() {
        List<SearchDocument> docs = new ArrayList<>();
        String[] fillers = {"poetry verse", "violin orchestra", "marine fisheries", "dental hygiene", "tax accounting",
                "glacier ice", "opera singing", "forest ecology", "urban planning", "sports coaching", "linguistics syntax"};
        for (String uni : List.of("north", "south", "east")) {
            // "enrolment statistics" is on every page of "north": its template, not a topic.
            String template = uni.equals("north") ? " Enrolment statistics enrolment statistics. " : " ";
            for (int i = 0; i < fillers.length; i++) {
                docs.add(doc(uni + i, uni, "Master of " + fillers[i], fillers[i] + " " + fillers[i] + template
                        + "Graduate seminar."));
            }
        }
        docs.add(doc("northCivil", "north", "Master of Engineering in Civil Engineering (MEng)",
                "Civil engineering: structural design, geotechnical work and transportation. Civil projects, "
                        + "structural analysis, geotechnical labs, transportation planning. Enrolment statistics enrolment."));
        docs.add(doc("southCivil", "south", "Civil Engineering (MASc)",
                "Civil engineering research in structural, geotechnical and transportation engineering. "
                        + "Structural testing, geotechnical field work. Enrolment statistics enrolment statistics."));
        docs.add(doc("eastCivil", "east", "Master of Applied Science in Civil Engineering",
                "Civil and structural engineering; transportation systems; geotechnical design. Civil works."));
        docs.add(doc("eastStructural", "east", "Master of Architecture",
                "Architecture studio with structural design and building envelopes. Studio critique."));
        docs.add(doc("northOther", "north", "Master of Engineering in Structural Engineering",
                "Structural engineering at the same school: structural design, geotechnical."));
        return docs;
    }

    @Test
    void closestProgramsAtOtherUniversitiesComeFirstWithTheirSharedTopics() {
        SimilarPrograms similar = build(corpus());
        List<SimilarPrograms.Match> matches = similar.similarTo("northCivil");
        assertFalse(matches.isEmpty());
        assertTrue(List.of("southCivil", "eastCivil").contains(matches.get(0).docId()), matches.toString());
        assertTrue(matches.stream().noneMatch(m -> m.universityId().equals("north")), "never the same university");
        for (int i = 1; i < matches.size(); i++) {
            assertTrue(matches.get(i - 1).score() >= matches.get(i).score(), "best first");
        }
        SimilarPrograms.Match top = matches.get(0);
        assertTrue(top.sharedTopics().contains("civil") || top.sharedTopics().contains("structural"), top.sharedTopics().toString());
        assertTrue(top.percent() >= 40, "same subject, same name: a close match (" + top.percent() + "%)");
        assertTrue(top.nameScore() > 0.9, "degree words and the bracketed (MEng) do not count in the name");
    }

    @Test
    void templateWordsOfOneUniversityAndDegreeAbbreviationsAreNotTopics() {
        List<SearchDocument> docs = corpus();
        assertTrue(SimilarPrograms.templateWords(docs).get("north").contains("enrolment"));
        assertFalse(SimilarPrograms.templateWords(docs).get("east").contains("enrolment"));
        assertTrue(SimilarPrograms.degreeAbbreviations(docs).contains("meng"));
        assertTrue(SimilarPrograms.degreeAbbreviations(docs).contains("masc"));
        SimilarPrograms similar = build(docs);
        for (SimilarPrograms.Match match : similar.similarTo("southCivil")) {
            assertFalse(match.sharedTopics().contains("enrolment"), match.toString());
            assertFalse(match.sharedTopics().contains("statistics"), match.toString());
        }
        assertEquals("Civil Engineering", SimilarPrograms.withoutBrackets("Civil Engineering (MEng)").trim());
    }

    @Test
    void atMostTwoPerUniversityFiveInTotalAndNothingForUnrelatedPages() {
        SimilarPrograms similar = build(corpus());
        Map<String, Integer> perUniversity = new HashMap<>();
        List<SimilarPrograms.Match> matches = similar.similarTo("northCivil");
        matches.forEach(m -> perUniversity.merge(m.universityId(), 1, Integer::sum));
        assertTrue(matches.size() <= SimilarPrograms.MAX_RESULTS);
        perUniversity.values().forEach(n -> assertTrue(n <= SimilarPrograms.PER_UNIVERSITY));
        assertTrue(similar.similarTo("nope").isEmpty());
        assertTrue(similar.similarTo("north0").stream().allMatch(m -> m.score() >= SimilarPrograms.MIN_SCORE));
        assertTrue(similar.similarTo("northCivil") == similar.similarTo("northCivil"), "computed once, then cached");
    }

    @Test
    void sameProgramAtOtherUniversitiesOnTheBundledPages() {
        Corpus corpus = Corpus.load(Path.of("data"), Path.of("data", "pages"));
        long started = System.nanoTime();
        SimilarPrograms similar = corpus.similarPrograms();
        // UBC Master of Engineering in Civil Engineering: every match is a civil engineering program elsewhere.
        List<SimilarPrograms.Match> civil = similar.similarTo("VGMMEN-ED");
        assertTrue(civil.size() >= 4, civil.toString());
        for (SimilarPrograms.Match match : civil) {
            assertFalse(match.universityId().equals("ubc"));
            assertTrue(match.name().contains("Civil"), match.name());
            assertTrue(match.sharedTopics().contains("civil"), match.toString());
        }
        // Toronto MSc Computer Science: computer science at McGill, UBC and Windsor.
        List<SimilarPrograms.Match> cs = similar.similarTo("UTFC27E12259");
        assertTrue(cs.stream().filter(m -> m.name().contains("Computer Science")).count() >= 3, cs.toString());
        // Windsor MAC: Toronto's MScAC is the closest.
        assertEquals("Master of Science in Applied Computing (MScAC)", similar.similarTo("UW8A6F79DF61").get(0).name());
        // No UBC template word explains a match.
        for (var doc : corpus.documents()) {
            if (doc.universityId().equals("ubc")) {
                for (SimilarPrograms.Match match : similar.similarTo(doc.docId())) {
                    for (String bad : List.of("enrolment", "funding", "deposit", "tuition", "installment")) {
                        assertFalse(match.sharedTopics().contains(bad) && !doc.name().toLowerCase().contains(bad),
                                doc.name() + " → " + match);
                    }
                }
            }
        }
        assertTrue((System.nanoTime() - started) / 1e9 < 5, "vectors and every lookup in a few seconds");
    }

    @Test
    void bundledTopicsAreSubjectsNotPaperwork() throws Exception {
        java.nio.file.Path data = java.nio.file.Path.of("data");
        finder.universities.Corpus corpus = finder.universities.Corpus.load(data, data.resolve("pages"));
        SimilarPrograms similar = corpus.similarPrograms();
        List<String> mds = similar.topics("VGMMDS", 8);
        assertTrue(mds.containsAll(List.of("data", "statistics")), mds.toString());
        List<String> mac = similar.topics("UW8A6F79DF61", 8);
        assertTrue(mac.contains("computing"), mac.toString());
        for (String id : List.of("VGMMDS", "UW8A6F79DF61", "VGMMEN-ED", "UTFC27E12259")) {
            for (String word : similar.topics(id, 8)) {
                assertFalse(SimilarPrograms.ADMIN_WORDS.contains(word), id + " " + word);
                assertFalse(List.of("tuition", "fees", "ielts", "band", "civ", "civiladminsec").contains(word), id + " " + word);
            }
        }
        assertTrue(similar.topics("NOPE", 5).isEmpty());
    }
}
