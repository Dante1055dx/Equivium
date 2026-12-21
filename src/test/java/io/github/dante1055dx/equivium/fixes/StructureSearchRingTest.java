package io.github.dante1055dx.equivium.fixes;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * Ring r of the structure search: the cells (j, k) with max(|j|, |k|) = r, in order of j and then k (vanilla's). It is compared with an
 * oracle that builds them differently: all the cells of the square, filtered and sorted.
 */
class StructureSearchRingTest {
    private static List<List<Integer>> fromRing(int r) {
        List<List<Integer>> l = new ArrayList<>();
        StructureSearchRing.traverse(r, (j, k) -> l.add(List.of(j, k)));
        return l;
    }

    private static List<List<Integer>> oracle(int r, Comparator<List<Integer>> order) {
        List<List<Integer>> l = new ArrayList<>();
        for (int j = -r - 2; j <= r + 2; j++) {
            for (int k = -r - 2; k <= r + 2; k++) {
                if (Math.max(Math.abs(j), Math.abs(k)) == r) l.add(List.of(j, k));
            }
        }
        l.sort(order);
        return l;
    }

    private static final Comparator<List<Integer>> J_THEN_K =
            Comparator.<List<Integer>>comparingInt(c -> c.get(0)).thenComparingInt(c -> c.get(1));

    @Test
    void sameCellsAndSameOrderAsVanilla() {
        for (int r = 0; r <= 12; r++) {
            List<List<Integer>> a = fromRing(r);
            assertEquals(oracle(r, J_THEN_K), a, "r = " + r);
            assertEquals(StructureSearchRing.cells(r), a.size(), "r = " + r);
        }
    }

    /** Negative control: a traversal with the loops reversed (k outside) has the same cells in a different order; the test must see it. */
    @Test
    void negativeControlDifferentOrderIsDetected() {
        for (int r = 1; r <= 4; r++) {
            List<List<Integer>> reversed = new ArrayList<>();
            for (int k = -r; k <= r; ++k) {
                for (int j = -r; j <= r; ++j) {
                    if (j == -r || j == r || k == -r || k == r) reversed.add(List.of(j, k));
                }
            }
            assertNotEquals(oracle(r, J_THEN_K), reversed, "r = " + r);
            assertEquals(oracle(r, J_THEN_K).size(), reversed.size());
        }
    }
}
