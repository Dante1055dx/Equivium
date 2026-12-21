package io.github.dante1055dx.equivium.fixes;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** direct_tag_lookup: the game's Holder.Reference and TagKey, with and without the patch. */
class TagLookupTest {
    /** Without printing all 240,000 answers if it fails. */
    private static void assertSameAnswers(Object vanilla, Object ours) {
        assertEquals(-1, Arrays.mismatch(((String) vanilla).toCharArray(), ((String) ours).toCharArray()), "first differing answer");
    }

    @Test
    void sameAnswersAlsoAfterReload() {
        Function<String, Object> without = GameTags.create(false, "on"), with = GameTags.create(true, "on");
        String before = null;
        for (int round = 0; round < 4; round++) {
            String answers = (String) without.apply("allAnswers");
            assertEquals(240_000, answers.length());
            assertTrue(answers.chars().filter(c -> c == '1').count() > 1500);
            assertFalse(answers.equals(before));
            assertSameAnswers(answers, with.apply("allAnswers"));
            assertEquals(without.apply("thousandQueries"), with.apply("thousandQueries"));
            before = answers;
            without.apply("rebindTags");
            with.apply("rebindTags");
        }
    }

    @Test
    void tagsBeyondTheCapAreAnsweredByVanilla() {
        Function<String, Object> with = GameTags.create(true, "on");
        with.apply("capLookup");
        assertSameAnswers(GameTags.create(false, "on").apply("allAnswers"), with.apply("allAnswers"));
    }

    @Test
    void aNullTagThrowsTheSame() {
        assertEquals("NullPointerException", GameTags.create(false, "on").apply("nullTag"));
        assertEquals("NullPointerException", GameTags.create(true, "on").apply("nullTag"));
    }

    @Test
    void checkModeCountsAndReturnsVanillaResult() {
        Object vanillaAnswers = GameTags.create(false, "on").apply("allAnswers");
        Function<String, Object> checking = GameTags.create(true, "check");
        assertSameAnswers(vanillaAnswers, checking.apply("allAnswers"));
        assertArrayEquals(new long[] {240_000, 0}, (long[]) checking.apply("counters"));
        System.setProperty("equivium.control.direct_tag_lookup", "true");
        try {
            Function<String, Object> broken = GameTags.create(true, "check");
            assertSameAnswers(vanillaAnswers, broken.apply("allAnswers"));
            assertArrayEquals(new long[] {240_000, 240_000}, (long[]) broken.apply("counters"));
        } finally {
            System.clearProperty("equivium.control.direct_tag_lookup");
        }
        assertSameAnswers(vanillaAnswers, GameTags.create(true, "off").apply("allAnswers"));
    }
}
