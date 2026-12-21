package io.github.dante1055dx.equivium.fixes;

import com.mojang.brigadier.StringReader;
import it.unimi.dsi.fastutil.objects.Reference2LongLinkedOpenHashMap;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * selector_type_index, the pure part: (1) reading the value of "type" must give the same as vanilla ({@code parseOptions},
 * {@code shouldInvertValue}, {@code isTag}, {@code ResourceLocation.read}) and not move the game's reader; (2) the merge of several types must
 * give the insertion order of all of them together, which is the order in which vanilla traverses {@code byId}. Equivalence in the game is measured by CHECK.
 */
class SelectorTypeIndexTest {
    /** The reader as it is left after the option name (vanilla calls EntitySelectorOptions.get there). */
    private static StringReader afterName(String rest) {
        String all = "@e[type" + rest;
        StringReader r = new StringReader(all);
        r.setCursor("@e[type".length());
        return r;
    }

    @Test
    void readsTagTypeAndInversionLikeVanilla() {
        assertEquals(new SelectorTypeIndex.TypeRead(false, true, "incendium:mobs_no_player"),
                SelectorTypeIndex.readType(afterName("=#incendium:mobs_no_player, tag=!in.checked]")));
        assertEquals(new SelectorTypeIndex.TypeRead(false, false, "minecraft:blaze"), SelectorTypeIndex.readType(afterName("=blaze,tag=x]")));
        assertEquals(new SelectorTypeIndex.TypeRead(true, true, "incendium:mobs"), SelectorTypeIndex.readType(afterName(" = ! # incendium:mobs]")));
        assertEquals(new SelectorTypeIndex.TypeRead(true, false, "minecraft:zombie"), SelectorTypeIndex.readType(afterName("=!zombie]")));
    }

    @Test
    void noEqualsSignOrInvalidIdGivesNothing() {
        assertNull(SelectorTypeIndex.readType(afterName("#incendium:mobs]")));
        // Two ":" is not an id (ResourceLocation throws; vanilla also fails there). Note: an uppercase letter does NOT fail in ResourceLocation.read (it reads
        // empty = "minecraft:") but later, in parseOptions; with no selector built, what was recorded in the parser is lost along with it.
        assertNull(SelectorTypeIndex.readType(afterName("=#a:b:c]")));
    }

    @Test
    void leavesTheGameReaderUntouched() {
        StringReader r = afterName("=#incendium:mobs]");
        int before = r.getCursor();
        SelectorTypeIndex.readType(r);
        assertEquals(before, r.getCursor());
    }

    private static Reference2LongLinkedOpenHashMap<String> map(Object... pairs) {
        Reference2LongLinkedOpenHashMap<String> m = new Reference2LongLinkedOpenHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) m.put((String) pairs[i], ((Number) pairs[i + 1]).longValue());
        return m;
    }

    @Test
    void mergeByInsertionOrder() {
        // Three types; the insertions were a1 b2 b3 a4 c5 a6. Vanilla traverses byId in that order.
        String a1 = "a1", b2 = "b2", b3 = "b3", a4 = "a4", c5 = "c5", a6 = "a6";
        List<Reference2LongLinkedOpenHashMap<String>> maps = List.of(map(a1, 1, a4, 4, a6, 6), map(b2, 2, b3, 3), map(c5, 5));
        List<String> output = new ArrayList<>();
        SelectorTypeIndex.inOrder(maps, output::add);
        assertEquals(List.of(a1, b2, b3, a4, c5, a6), output);
        // Negative control: concatenating the types one after another does NOT give vanilla's order (the test tells a badly made merge apart).
        List<String> concatenated = new ArrayList<>();
        for (Reference2LongLinkedOpenHashMap<String> m : maps) concatenated.addAll(m.keySet());
        assertNotEquals(output, concatenated);
    }

    @Test
    void oneTypeOrNoneGoAsIs() {
        List<String> output = new ArrayList<>();
        SelectorTypeIndex.inOrder(List.of(map("x", 7, "y", 9)), output::add);
        assertEquals(List.of("x", "y"), output);
        output.clear();
        SelectorTypeIndex.inOrder(List.<Reference2LongLinkedOpenHashMap<String>>of(), output::add);
        assertEquals(List.of(), output);
    }

    @Test
    void largeMergeEqualsSortingByNumber() {
        // 5 types, 300 insertions spread at random (fixed seed) and 60 removals: the merge must give the same as sorting everything by insertion
        // number (the naive reference). Covers the fast iterator (it reuses the entry) with many alternations between maps.
        java.util.Random random = new java.util.Random(20261204L);
        List<Reference2LongLinkedOpenHashMap<String>> maps = new ArrayList<>();
        for (int t = 0; t < 5; t++) maps.add(new Reference2LongLinkedOpenHashMap<>());
        List<String> all = new ArrayList<>();
        for (int n = 0; n < 300; n++) {
            String x = "e" + n;
            maps.get(random.nextInt(5)).put(x, n);
            all.add(x);
        }
        for (int b = 0; b < 60; b++) {
            String x = all.remove(random.nextInt(all.size()));
            for (Reference2LongLinkedOpenHashMap<String> m : maps) m.removeLong(x);
        }
        List<String> output = new ArrayList<>();
        SelectorTypeIndex.inOrder(maps, output::add);
        assertEquals(all, output);
    }

    @Test
    void savedMergeWithOwnEqualsMergeOfEverything() {
        // selector_tag_candidate_cache: the merge of the tag's types (saved) together with the matching own-type ones must give the same as
        // merging everything at once (the 0.1.5 path). 6 random maps, the last one acts as the "own type".
        java.util.Random random = new java.util.Random(46L);
        List<Reference2LongLinkedOpenHashMap<Object>> maps = new ArrayList<>();
        for (int t = 0; t < 6; t++) maps.add(new Reference2LongLinkedOpenHashMap<>());
        for (int n = 0; n < 400; n++) maps.get(random.nextInt(6)).put("e" + n, n);
        maps.get(2).clear();
        List<Object> everything = new ArrayList<>();
        SelectorTypeIndex.inOrder(maps, everything::add);
        SelectorTypeIndex.Mix saved = SelectorTypeIndex.Mix.of(maps.subList(0, 5), 7L);
        assertEquals(everything, saved.with(maps.get(5)));
        List<Object> withoutOwn = new ArrayList<>();
        SelectorTypeIndex.inOrder(maps.subList(0, 5), withoutOwn::add);
        assertEquals(withoutOwn, saved.list());
        assertEquals(7L, saved.version);
        // Negative control: putting the own ones at the end does not give the insertion order.
        List<Object> atTheEnd = new ArrayList<>(saved.list());
        atTheEnd.addAll(maps.get(5).keySet());
        assertNotEquals(everything, atTheEnd);
    }

    @Test
    void addsAndRemovalsKeepTheOrder() {
        // A removal in the middle and a new insertion at the end: the linked map keeps the insertion order (like byId) and so does the merge.
        Reference2LongLinkedOpenHashMap<String> a = map("a1", 1, "a3", 3, "a5", 5), b = map("b2", 2, "b4", 4);
        a.removeLong("a3");
        b.put("b6", 6);
        List<String> output = new ArrayList<>();
        SelectorTypeIndex.inOrder(List.of(b, a), output::add);
        assertEquals(List.of("a1", "b2", "b4", "a5", "b6"), output);
    }
}
