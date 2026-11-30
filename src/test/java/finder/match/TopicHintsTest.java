package finder.match;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TopicHintsTest {
    @Test
    void stemsJoinTheUsualEndings() {
        assertEquals(TopicHints.stem("computer"), TopicHints.stem("computing"));
        assertEquals(TopicHints.stem("computation"), TopicHints.stem("computational"));
        assertEquals(TopicHints.stem("statistics"), TopicHints.stem("statistical"));
        assertEquals("data", TopicHints.stem("data"));
        assertEquals("gas", TopicHints.stem("gas"), "short words keep their letters");
    }

    @Test
    void distinctKeepsOneWordPerStem() {
        assertEquals(List.of("computer", "networks", "systems"),
                TopicHints.distinct(List.of("computer", "computing", "computation", "networks", "network", "systems"), 6));
        assertEquals(List.of("computer"), TopicHints.distinct(List.of("computer", "networks"), 1));
    }

    @Test
    void hintSplitsMentionedFromMissing() {
        TopicHints.Hint hint = TopicHints.hint(List.of("data", "statistics", "linguistics", "computer"),
                "I did statistical modelling of DATA in Python and want more computing.");
        assertEquals(List.of("data", "statistics", "computer"), hint.mentioned());
        assertEquals(List.of("linguistics"), hint.missing());
        assertEquals(List.of(), TopicHints.hint(List.of("data"), null).mentioned());
    }
}
