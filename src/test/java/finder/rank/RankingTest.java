package finder.rank;

import finder.crawl.Columns;
import finder.crawl.Program;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Binary heap, keyword ranking, mergesort and the weighted value model. */
class RankingTest {

    @Test
    void heapPopsLargestFirst() {
        BinaryHeap<Integer> heap = new BinaryHeap<>(Integer::compareTo);
        for (int value : new int[] {5, 1, 9, 3, 7}) {
            heap.push(value);
        }
        assertEquals(9, heap.peek());
        assertEquals(List.of(9, 7, 5), heap.popTop(3));
        assertEquals(2, heap.size());
    }

    @Test
    void heapifyMatchesSortingOnRandomData() {
        Random random = new Random(11);
        List<Integer> values = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            values.add(random.nextInt(1000));
        }
        List<Integer> expected = new ArrayList<>(values);
        expected.sort(Comparator.reverseOrder());
        assertEquals(expected.subList(0, 25), BinaryHeap.of(values, Integer::compareTo).popTop(25));
        assertEquals(expected, BinaryHeap.of(values, Integer::compareTo).popTop(1000));
    }

    @Test
    void emptyHeapIsHandled() {
        BinaryHeap<Integer> heap = new BinaryHeap<>(Integer::compareTo);
        assertTrue(heap.isEmpty());
        assertTrue(heap.popTop(3).isEmpty());
        assertThrows(NoSuchElementException.class, heap::peek);
        assertThrows(NoSuchElementException.class, heap::pop);
    }

    @Test
    void keywordRankingPrefersEveryWordThenThePhraseThenNameWords() {
        Map<String, KeywordRanker.Signals> signals = Map.of(
                "repeats", new KeywordRanker.Signals(60, 1, 0, 0),
                "both", new KeywordRanker.Signals(9, 2, 0, 0),
                "named", new KeywordRanker.Signals(5, 2, 2, 0),
                "phrase", new KeywordRanker.Signals(4, 2, 0, 3),
                "namedPhrase", new KeywordRanker.Signals(3, 2, 1, 1));
        List<KeywordRanker.Hit> hits = new KeywordRanker().topBySignals(signals,
                Map.of("repeats", "R", "both", "B", "named", "N", "phrase", "P", "namedPhrase", "NP"), 10);
        assertEquals(List.of("namedPhrase", "phrase", "named", "both", "repeats"),
                hits.stream().map(KeywordRanker.Hit::docId).toList());
    }

    @Test
    void topByTakesAnyOrderAndPopsOnlyThePage() {
        Map<String, KeywordRanker.Signals> signals = new java.util.HashMap<>();
        for (int i = 1; i <= 50; i++) {
            signals.put("p" + i, new KeywordRanker.Signals(i, 1, 0, 0));
        }
        List<KeywordRanker.Hit> fewest = new KeywordRanker().topBy(signals, Map.of(), 3,
                Comparator.comparingInt(KeywordRanker.Hit::score).reversed());
        assertEquals(List.of("p1", "p2", "p3"), fewest.stream().map(KeywordRanker.Hit::docId).toList());
        assertEquals(50, new KeywordRanker().hits(signals, Map.of()).size());
    }

    @Test
    void keywordRankingByOccurrencesBreaksTiesByName() {
        List<KeywordRanker.Hit> hits = new KeywordRanker().rank(
                Map.of("a", 3, "b", 5, "c", 3, "zero", 0), Map.of("a", "Alpha", "b", "Beta", "c", "Charlie"));
        assertEquals(List.of("b", "a", "c"), hits.stream().map(KeywordRanker.Hit::docId).toList());
        assertEquals(2, new KeywordRanker().top(Map.of("a", 3, "b", 5, "c", 3), Map.of(), 2).size());
    }

    @Test
    void mergeSortSortsAndIsStable() {
        Random random = new Random(5);
        List<int[]> items = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            items.add(new int[] {random.nextInt(20), i});
        }
        List<int[]> sorted = MergeSort.sort(items, Comparator.comparingInt(pair -> pair[0]));
        for (int i = 1; i < sorted.size(); i++) {
            int[] previous = sorted.get(i - 1);
            int[] current = sorted.get(i);
            assertTrue(previous[0] <= current[0]);
            if (previous[0] == current[0]) {
                assertTrue(previous[1] < current[1], "equal keys keep input order");
            }
        }
        assertTrue(MergeSort.sort(List.<Integer>of(), Integer::compareTo).isEmpty());
        assertTrue(MergeSort.sort(null, Integer::compareTo).isEmpty());
    }

    private static Program program(String name, String tuition, String years, String applications, String offers) {
        Program program = new Program("", name, "", "https://example.test/" + name);
        program.setDetail(Columns.TUITION_DOMESTIC, tuition);
        program.setDetail(Columns.MIN_TIME, years);
        program.setDetail(Columns.APPLICATIONS, applications);
        program.setDetail(Columns.OFFERS, offers);
        return program;
    }

    @Test
    void weightedValuePrefersCheaperFasterAndMoreOpenPrograms() {
        Program cheap = program("Alpha", "1,000.00", "1 year", "10", "8");
        Program middle = program("Gamma", "5,000.00", "2 years", "10", "5");
        Program pricey = program("Beta", "9,000.00", "3 years", "10", "1");
        List<WeightModel.ScoredProgram> ranked = WeightedMergeSort.rank(List.of(pricey, middle, cheap),
                new WeightModel.Weights(1, 1, 1, false));
        assertEquals(List.of("Alpha", "Gamma", "Beta"), ranked.stream().map(s -> s.program().getName()).toList());
        assertEquals(1.0, ranked.get(0).score(), 1e-9);
        assertEquals(0.0, ranked.get(2).score(), 1e-9);
    }

    @Test
    void missingCriteriaAreDroppedAndWeightsRenormalised() {
        Program noAdmission = program("Gamma", "1,000.00", "1 year", "", "");
        Program complete = program("Alpha", "1,000.00", "1 year", "10", "8");
        List<WeightModel.ScoredProgram> scored = WeightModel.score(List.of(noAdmission, complete),
                new WeightModel.Weights(1, 1, 1, false));
        WeightModel.Breakdown breakdown = scored.get(0).breakdown();
        assertTrue(breakdown.admissionDropped());
        assertEquals(0.5, breakdown.costWeight(), 1e-9);
        assertEquals(0.5, breakdown.timeWeight(), 1e-9);
        assertEquals(1.0, scored.get(0).score(), 1e-9);
        assertEquals(List.of("Alpha", "Gamma"), WeightedMergeSort.rankByName(List.of(noAdmission, complete),
                new WeightModel.Weights(1, 1, 1, false)).stream().map(s -> s.program().getName()).toList());
    }

    @Test
    void moneyAndTimeParsing() {
        assertEquals(5738.52, WeightModel.parseMoney("5,738.52"), 1e-9);
        assertEquals(19590.0, WeightModel.parseMoney("$19,590"), 1e-9);
        assertNull(WeightModel.parseMoney("about 5k"));
        assertEquals(24.0, WeightModel.parseMonths("2 years"), 1e-9);
        assertEquals(32.4, WeightModel.parseMonths("2.7 years"), 1e-9);
        assertNull(WeightModel.parseMonths("varies"));
    }
}
