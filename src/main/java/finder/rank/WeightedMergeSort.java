package finder.rank;

import java.util.Comparator;
import java.util.List;

/**
 * Re-ranks programs by the weighted cost / time / admission score with {@link MergeSort}.
 * Higher score comes first; equal scores keep the order they arrived in (the keyword order when
 * this runs after a search), and equal-score programs from a plain catalog fall back to the name.
 */
public final class WeightedMergeSort {
    public static final Comparator<WeightModel.ScoredProgram> BEST_FIRST =
            Comparator.comparingDouble(WeightModel.ScoredProgram::score).reversed();

    private WeightedMergeSort() {}

    public static List<WeightModel.ScoredProgram> rank(List<finder.crawl.Program> programs, WeightModel.Weights weights) {
        return MergeSort.sort(WeightModel.score(programs, weights), BEST_FIRST);
    }

    /** Catalog order when there is no keyword order to preserve: score, then name. */
    public static List<WeightModel.ScoredProgram> rankByName(List<finder.crawl.Program> programs, WeightModel.Weights weights) {
        return MergeSort.sort(WeightModel.score(programs, weights),
                BEST_FIRST.thenComparing(scored -> scored.program().getName()));
    }
}
