package io.github.dante1055dx.equivium.fixes.compat;

import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;

import javax.annotation.Nullable;
import java.lang.reflect.Method;

/**
 * The Lost Cities 7.5.9: to find out whether a chunk is a street, {@code HierarchicalStreetPlanner.getBlockLayout} builds the plan of the whole city block
 * (it draws and sorts the possible streets), up to five times per chunk and again for every chunk of the same city block. The world is mostly generated
 * in a single queue, and about a quarter of that queue went on this (2026-12-16). The plan depends only on the seed, the dimension, the
 * settings and the city block, and cannot be modified: here the last one of each zone is remembered and it is valid for all the chunks of its city block,
 * from {@code westX} and {@code northZ} inclusive to {@code eastX} and {@code southZ} exclusive. One per planner; several threads use it at the same
 * time (each cell is an object that does not change).
 */
public final class StreetPlanCache {
    private static final Fix FIX = Fixes.LOSTCITIES_STREET_PLAN_CACHE;
    private static final int SIDE = 32;
    private static final String[] EDGES = {"westX", "northZ", "eastX", "southZ"};
    @Nullable
    private static volatile Method[] readers;

    private record CityBlock(int west, int north, int east, int south, Object plan) {
        boolean contains(int x, int z) { return x >= west && x < east && z >= north && z < south; }
    }

    private final CityBlock[] stored = new CityBlock[SIDE * SIDE];

    /** The chunks, in groups of 8: a city block occupies several cells and two neighbouring ones do not overwrite each other. */
    private static int cell(int x, int z) { return (x >> 3 & SIDE - 1) * SIDE + (z >> 3 & SIDE - 1); }

    /** The stored plan for that chunk, or null. In CHECK, always null: {@link #computed} compares. */
    @Nullable
    public Object lookup(int x, int z) {
        if (FIX.mode() != Mode.ON) return null;
        FIX.runs.increment();
        CityBlock m = stored[cell(x, z)];
        if (m == null || !m.contains(x, z)) return null;
        FIX.skips.increment();
        return m.plan;
    }

    /** The mod has just computed the plan for that chunk. */
    public void computed(int x, int z, @Nullable Object plan) {
        Mode mode = FIX.mode();
        if (mode == Mode.OFF || plan == null) return;
        int c = cell(x, z);
        if (mode == Mode.CHECK) {
            FIX.runs.increment();
            CityBlock m = stored[c];
            if (m != null && (m.contains(x, z) || FIX.control())) {
                FIX.comparisons.increment();
                if (!m.plan.equals(plan)) FIX.mismatch("chunk " + x + ", " + z + ": original " + plan + ", stored " + m.plan);
            }
        }
        try {
            Method[] l = readers;
            if (l == null) {
                l = new Method[EDGES.length];
                for (int i = 0; i < l.length; i++) l[i] = plan.getClass().getMethod(EDGES[i]);
                readers = l;
            }
            stored[c] = new CityBlock((int) l[0].invoke(plan), (int) l[1].invoke(plan), (int) l[2].invoke(plan), (int) l[3].invoke(plan), plan);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("lostcities_street_plan_cache: the Lost Cities plan changed shape", e);
        }
    }
}
