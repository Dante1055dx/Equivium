package io.github.dante1055dx.equivium.fixes;

import com.mojang.brigadier.StringReader;
import it.unimi.dsi.fastutil.objects.Reference2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2LongOpenHashMap;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * selector_score_index, the pure part: (1) the objectives of "scores" are read with vanilla's steps (EntitySelectorOptions.java:373-393) and
 * without moving the game's reader; (2) from the owners of an objective come the entities with that UUID in the level, plus those with their own name,
 * without repeats and in insertion order, which is the order of {@code byId}. The equivalence in the game is measured by CHECK mode.
 */
class SelectorScoreIndexTest {
    private static StringReader afterOptionName(String rest) {
        StringReader reader = new StringReader("@e[scores" + rest);
        reader.setCursor("@e[scores".length());
        return reader;
    }

    @Test
    void readsTheObjectivesLikeVanilla() {
        assertArrayEquals(new String[] {"in.cd_shield"},
                SelectorScoreIndex.readScores(afterOptionName("={in.cd_shield=1..},predicate=incendium:holding/radiation_shield]")));
        assertArrayEquals(new String[] {"a", "b.c", "d"}, SelectorScoreIndex.readScores(afterOptionName(" = { a = 1 , b.c=..5,d=2..7 } ]")));
        // A trailing comma: vanilla skips it and then expects the closing brace.
        assertArrayEquals(new String[] {"a"}, SelectorScoreIndex.readScores(afterOptionName("={a=1,}]")));
    }

    @Test
    void noObjectivesOrMisspelledGivesNothing() {
        assertNull(SelectorScoreIndex.readScores(afterOptionName("={}]")));
        assertNull(SelectorScoreIndex.readScores(afterOptionName("{a=1}]")));
        assertNull(SelectorScoreIndex.readScores(afterOptionName("={a}]")));
        assertNull(SelectorScoreIndex.readScores(afterOptionName("={a=x}]")));
        assertNull(SelectorScoreIndex.readScores(afterOptionName("={a=1")));
    }

    @Test
    void leavesTheGameReaderUntouched() {
        StringReader reader = afterOptionName("={a=1..}]");
        int before = reader.getCursor();
        SelectorScoreIndex.readScores(reader);
        assertEquals(before, reader.getCursor());
    }

    @Test
    void onlyNamesShapedLikeAUuid() {
        UUID uuid = UUID.fromString("0f8e2c1a-3b4d-4e5f-8a9b-0c1d2e3f4a5b");
        assertEquals(uuid, SelectorScoreIndex.uuidOf(uuid.toString()));
        assertNull(SelectorScoreIndex.uuidOf("Some_Player"));
        assertNull(SelectorScoreIndex.uuidOf("#fake-holder"));
        assertNull(SelectorScoreIndex.uuidOf("%count"));
        // Java accepts the short form: one extra candidate comes out that vanilla's filter discards (one is never missing).
        assertEquals(new UUID(0x0000000100010001L, 0x0001000000000001L), SelectorScoreIndex.uuidOf("1-1-1-1-1"));
    }

    private static Reference2LongLinkedOpenHashMap<Object> map(Object... pairs) {
        Reference2LongLinkedOpenHashMap<Object> map = new Reference2LongLinkedOpenHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put(pairs[i], ((Number) pairs[i + 1]).longValue());
        return map;
    }

    @Test
    void resolvesWithoutRepeatsAndInInsertionOrder() {
        // Level: e1..e5 with insertion numbers 10, 20, 30, 40, 50; e5 is a player (own name) and e2 has no score (it is not among the owners).
        UUID u1 = UUID.randomUUID(), u3 = UUID.randomUUID(), u4 = UUID.randomUUID(), u5 = UUID.randomUUID(), outside = UUID.randomUUID();
        Object e1 = "e1", e3 = "e3", e4 = "e4", e5 = "e5";
        Map<UUID, Object> byUuid = new HashMap<>(Map.of(u1, e1, u3, e3, u4, e4, u5, e5));
        Map<Object, Long> insertionIndexes = Map.of(e1, 10L, e3, 30L, e4, 40L, e5, 50L);
        // Unordered owners, with a player name, a UUID of an entity from another level and e5 also by its UUID (it is not repeated).
        List<String> owners = List.of(u4.toString(), "Steve", u1.toString(), outside.toString(), u5.toString(), u3.toString());
        List<Object> result = SelectorScoreIndex.resolve(owners, byUuid::get, x -> insertionIndexes.getOrDefault(x, -1L), map(e5, 50));
        assertEquals(List.of(e1, e3, e4, e5), result);
    }

    @Test
    void ownNameEntitiesComeInEvenIfTheirOwnerIsNotAUuid() {
        // The player carries the score under its name, not its UUID: it only arrives through the own-name map (mutation of 2026-12-04).
        UUID u1 = UUID.randomUUID();
        Object e1 = "e1", player = "player";
        Map<UUID, Object> byUuid = Map.of(u1, e1);
        List<String> owners = List.of("Steve", u1.toString());
        assertEquals(List.of(player, e1), SelectorScoreIndex.resolve(owners, byUuid::get, x -> 20L, map(player, 10)));
        // Negative control: with nobody with an own name in the level, the loose name brings nobody.
        assertEquals(List.of(e1), SelectorScoreIndex.resolve(owners, byUuid::get, x -> 20L, map()));
    }

    @Test
    void entityWithoutInsertionNumberGoesToVanilla() {
        UUID uuid = UUID.randomUUID();
        assertNull(SelectorScoreIndex.resolve(List.of(uuid.toString()), x -> "e", x -> -1L, map()));
    }

    @Test
    void sortingByInsertionNumberEqualsSortingEverything() {
        Random random = new Random(20261204L);
        Reference2LongOpenHashMap<Object> seen = new Reference2LongOpenHashMap<>();
        List<Long> numbers = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            long n = random.nextLong() >>> 1;
            numbers.add(n);
            seen.put("x" + n, n);
        }
        numbers.sort(null);
        List<Object> expected = new ArrayList<>();
        for (long n : numbers) expected.add(seen.keySet().stream().filter(k -> k.equals("x" + n)).findFirst().orElseThrow());
        List<Object> result = SelectorScoreIndex.inInsertionOrder(seen);
        assertEquals(expected, result);
        // Negative control: the map's order (by hash) is not the insertion order.
        assertNotEquals(expected, new ArrayList<>(seen.keySet()));
    }
}
