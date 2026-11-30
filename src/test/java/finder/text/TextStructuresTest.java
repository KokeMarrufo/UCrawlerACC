package finder.text;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Trie, AVL tree, edit distance, spell checking, word completion and tokenising. */
class TextStructuresTest {

    @Test
    void tokensFoldAccentsAndDropShortWords() {
        assertEquals(List.of("montreal", "ecole", "polytechnique"), Tokens.words("Montréal: École Polytechnique, a"));
        assertEquals(List.of("data", "science"), Tokens.queryTerms("the Data and science of"));
        assertTrue(Tokens.queryTerms("the of the").isEmpty(), "a query of only stopwords has no terms");
        assertTrue(Tokens.isGenericNameWord("master"));
        assertFalse(Tokens.isGenericNameWord("nursing"));
        assertEquals(List.of("computer", "science"), Tokens.meaningfulNameWords("Master of Science in Computer Science"));
        assertEquals(List.of("data", "science"), Tokens.meaningfulNameWords("MSc Data Science"));
        assertEquals(List.of("nursing"), Tokens.meaningfulNameWords("Doctor of Philosophy in Nursing"));
        assertEquals(java.util.Set.of("script", "alert"), Tokens.wordsNextToMarkup("<script>alert(1)</script> data science"));
        assertTrue(Tokens.wordsNextToMarkup("data/science, machine-learning").isEmpty());
        assertTrue(Tokens.isStopword("and"));
        assertTrue(Tokens.words(null).isEmpty());
    }

    @Test
    void trieCountsWordsAndCompletesByFrequency() {
        Trie trie = new Trie();
        for (String word : List.of("science", "science", "science", "scholarship", "school", "school", "scale")) {
            trie.insert(word);
        }
        trie.insert("sciences", 4);
        trie.insert("Sciences", 9);
        assertEquals(3, trie.count("science"));
        assertEquals(4, trie.count("sciences"));
        assertTrue(trie.contains("scale"));
        assertFalse(trie.contains("sci"));
        assertEquals(5, trie.size());

        List<Trie.Completion> top = trie.topCompletions("sc", 3);
        assertEquals(List.of("sciences", "science", "school"), top.stream().map(Trie.Completion::word).toList());
        assertEquals(List.of("scale", "scholarship", "school"), trie.wordsWithPrefix("sc", 3));
        assertTrue(trie.topCompletions("zz", 5).isEmpty());
        assertTrue(trie.topCompletions("", 5).isEmpty() || trie.topCompletions("", 5).size() <= 5);
    }

    @Test
    void trieIgnoresNonLetters() {
        Trie trie = new Trie();
        trie.insert("c++");
        trie.insert("");
        trie.insert(null);
        assertFalse(trie.contains("c++"));
        assertTrue(trie.topCompletions("c+", 3).isEmpty());
    }

    @Test
    void avlTreeStaysBalancedOnSortedInsertions() {
        AvlTree tree = new AvlTree();
        for (int i = 0; i < 1024; i++) {
            tree.insert(String.format("w%04d", i));
        }
        assertEquals(1024, tree.size());
        assertTrue(tree.isBalanced());
        assertTrue(tree.height() <= 11, "height " + tree.height() + " should be about log2(1024)");
        assertTrue(tree.contains("w0512"));
        assertFalse(tree.contains("w9999"));
        List<String> inOrder = new ArrayList<>();
        tree.forEachInOrder(inOrder::add);
        assertEquals(new ArrayList<>(new TreeSet<>(inOrder)), inOrder);
        assertEquals(List.of("w0100", "w0101"), tree.wordsWithPrefix("w010").subList(0, 2));
    }

    @Test
    void avlTreeMatchesTreeSetOnRandomWords() {
        Random random = new Random(7);
        AvlTree tree = new AvlTree();
        TreeSet<String> expected = new TreeSet<>();
        for (int i = 0; i < 2000; i++) {
            String word = Integer.toString(random.nextInt(5000), 36);
            tree.insert(word);
            expected.add(word);
        }
        assertEquals(new ArrayList<>(expected), tree.allWords());
        assertTrue(tree.isBalanced());
    }

    @ParameterizedTest
    @CsvSource({
            "kitten, sitting, 3",
            "science, scince, 1",
            "flaw, lawn, 2",
            "'', abc, 3",
            "same, same, 0",
            "engineering, enginering, 1",
            "psychology, pyschology, 1",
            "ab, ba, 1",
            "ca, abc, 3"})
    void editDistanceMatchesKnownValues(String a, String b, int expected) {
        assertEquals(expected, EditDistance.distance(a, b));
        assertEquals(expected, EditDistance.table(a, b)[a.length()][b.length()]);
    }

    @Test
    void bandedEditDistanceStopsEarlyButAgreesWithinTheLimit() {
        assertEquals(1, EditDistance.distance("science", "scince", 2));
        assertTrue(EditDistance.distance("science", "chemistry", 2) > 2);
        Random random = new Random(3);
        for (int i = 0; i < 300; i++) {
            String a = randomWord(random);
            String b = randomWord(random);
            int exact = EditDistance.distance(a, b);
            int banded = EditDistance.distance(a, b, 2);
            if (exact <= 2) {
                assertEquals(exact, banded, a + " / " + b);
            } else {
                assertTrue(banded > 2, a + " / " + b);
            }
        }
    }

    @Test
    void theBandOnlyFillsCellsNearTheDiagonalYetAgreesWithTheFullTable() {
        Random random = new Random(11);
        for (int i = 0; i < 2000; i++) {
            String a = randomWord(random);
            String b = randomWord(random);
            int exact = EditDistance.table(a, b)[a.length()][b.length()];
            for (int limit = 0; limit <= 3; limit++) {
                int banded = EditDistance.distance(a, b, limit);
                assertEquals(Math.min(exact, limit + 1), banded, a + " / " + b + " limit " + limit);
            }
        }
        assertEquals(3, EditDistance.distance("ab", "abcdefgh", 2), "a length gap over the limit is limit + 1");
    }

    @Test
    void anAdjacentSwapIsOneEdit() {
        assertEquals(1, EditDistance.distance("pyschology", "psychology", 1));
        assertEquals(1, EditDistance.distance("recieve", "receive"));
        assertEquals(2, EditDistance.distance("abcd", "badc"), "two separate swaps");
    }

    @Test
    void trieSearchFindsExactlyWhatAFullScanFinds() {
        Random random = new Random(5);
        Vocabulary vocabulary = new Vocabulary();
        for (int i = 0; i < 1500; i++) {
            vocabulary.add(randomWord(random));
        }
        SpellChecker checker = new SpellChecker(vocabulary);
        for (int i = 0; i < 300; i++) {
            String query = randomWord(random);
            for (int k = 1; k <= 2; k++) {
                assertEquals(checker.suggestByScanning(query, k, Integer.MAX_VALUE),
                        checker.suggest(query, k, Integer.MAX_VALUE), query + " k=" + k);
            }
        }
    }

    @Test
    void trieWithinDistanceReportsDistanceAndCount() {
        Trie trie = new Trie();
        trie.insert("science", 5);
        trie.insert("since", 2);
        trie.insert("scene", 1);
        trie.insert("chemistry", 9);
        List<Trie.Match> matches = trie.withinDistance("scince", 1);
        assertEquals(Set.of("science", "since"), matches.stream().map(Trie.Match::word).collect(java.util.stream.Collectors.toSet()));
        assertTrue(matches.stream().allMatch(m -> m.distance() == 1));
        assertTrue(trie.withinDistance("", 1).isEmpty() || trie.withinDistance("", 1).stream().allMatch(m -> m.word().length() <= 1));
    }

    @Test
    void fuzzyCompletionFindsWordsWhosePrefixIsOneEditAway() {
        Trie trie = new Trie();
        trie.insert("learning", 9);
        trie.insert("learn", 3);
        trie.insert("lean", 2);
        trie.insert("leadership", 7);
        List<Trie.Match> found = trie.fuzzyCompletions("lern", 1, 3);
        assertEquals("learning", found.get(0).word());
        assertEquals(1, found.get(0).distance());
        assertFalse(found.stream().anyMatch(m -> m.word().equals("leadership")), "\"lead\" is two edits from \"lern\"");
        assertEquals(3, found.size());
        assertTrue(trie.fuzzyCompletions("zzzz", 1, 3).isEmpty());
    }

    @Test
    void rareCorpusWordsNextToAMuchMoreCommonWordAreTreatedAsTypos() {
        SpellChecker checker = new SpellChecker(vocabulary("business ".repeat(25) + "busiess computer ".repeat(1)
                + "computer ".repeat(40) + "compter compter "
                + "psychology ".repeat(30) + "been ".repeat(100) + "bern " + "cell ".repeat(30) + "celt celt celt"));
        assertEquals("business", checker.likelyIntended("busiess").word());
        assertEquals("computer", checker.likelyIntended("compter").word());
        assertEquals("psychology", checker.fix("pyschology").word(), "unknown word: ordinary suggestion");
        assertNull(checker.likelyIntended("bern"), "never corrected into a stopword");
        assertNull(checker.likelyIntended("celt"), "three sightings is no longer rare");
        assertNull(checker.likelyIntended("business"));
        assertEquals("business computer", checker.correct(List.of("busiess", "computer")).query());
    }

    private static String randomWord(Random random) {
        StringBuilder word = new StringBuilder();
        int length = 2 + random.nextInt(6);
        for (int i = 0; i < length; i++) {
            word.append((char) ('a' + random.nextInt(4)));
        }
        return word.toString();
    }

    private static Vocabulary vocabulary(String text) {
        Vocabulary vocabulary = new Vocabulary();
        vocabulary.addText(text);
        return vocabulary;
    }

    @Test
    void spellCheckerPrefersCloserThenMoreFrequentWords() {
        Vocabulary vocabulary = vocabulary("science science science since scene engineering engineering health");
        SpellChecker checker = new SpellChecker(vocabulary);
        List<SpellChecker.Suggestion> suggestions = checker.suggest("scince");
        assertEquals("science", suggestions.get(0).word());
        assertEquals(1, suggestions.get(0).distance());
        assertEquals(3, suggestions.get(0).frequency());
        assertTrue(suggestions.stream().anyMatch(s -> s.word().equals("since")));
        assertTrue(checker.known("Science"));
        assertTrue(checker.suggest("").isEmpty());
    }

    @Test
    void shortWordsOnlyGetOneEdit() {
        SpellChecker checker = new SpellChecker(vocabulary("math arts data"));
        assertTrue(checker.suggest("mxyz").isEmpty(), "4-letter words allow one edit only");
        assertEquals("data", checker.suggest("dta").get(0).word());
    }

    @Test
    void didYouMeanReplacesOnlyUnknownWords() {
        SpellChecker checker = new SpellChecker(vocabulary("machine learning public health"));
        SpellChecker.Correction correction = checker.correct(List.of("machine", "lerning"));
        assertNotNull(correction);
        assertEquals("machine learning", correction.query());
        assertEquals(List.of("lerning"), correction.replaced());
        assertNull(checker.correct(List.of("public", "health")));
        assertNull(checker.correct(List.of("qqqqqqqq")));
    }

    @Test
    void wordCompletionRanksByCorpusFrequency() {
        Vocabulary vocabulary = vocabulary("learning learning learning leadership least learn");
        WordCompletion completion = new WordCompletion(vocabulary);
        assertEquals("learning", completion.complete("lea").get(0));
        assertEquals(3, completion.completeWithCounts("lea", 1).get(0).count());
        assertEquals("lea", WordCompletion.normalize(" LÉa! "));
        assertTrue(completion.complete("").isEmpty());
        assertTrue(completion.complete("zzz").isEmpty());
    }

    @Test
    void vocabularyKeepsAvlAndTrieInStep() {
        Vocabulary vocabulary = vocabulary("Thesis thesis course");
        assertEquals(2, vocabulary.size());
        assertEquals(2, vocabulary.count("thesis"));
        assertTrue(vocabulary.tree().contains("course"));
        assertTrue(vocabulary.trie().contains("course"));
    }

    @Test
    void snippetHighlightsQueryWordsInContext() {
        String text = "Intro words. ".repeat(30) + "This program covers data science and machine learning in depth.";
        List<Snippet.Part> parts = Snippet.around(text, Set.of("data", "science"), 120);
        assertTrue(parts.stream().anyMatch(p -> p.hit() && p.text().equals("data")));
        assertTrue(parts.stream().anyMatch(p -> p.hit() && p.text().equals("science")));
        assertEquals("…", parts.get(0).text());
        assertTrue(Snippet.around("", Set.of("x"), 50).isEmpty());
        assertFalse(Snippet.around("No matches here", Set.of("zebra"), 50).isEmpty());
    }
}
