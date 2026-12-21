package io.github.dante1055dx.equivium.fixes.compat;

import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;

import javax.annotation.Nullable;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The Lost Cities 7.5.9: what it computes for each chunk (whether it is a city, its building, its street) is only stored if all the structures around it
 * are visible. Chunks on the region border cannot see them: they come out "provisional", are not stored, and every query for one computes it again, and
 * chains on to its neighbours (2026-12-16: 1.64 million street plans requested for a few hundred chunks). While the city of a chunk is
 * being generated, the region is the same, and so is the answer: here it is remembered for the duration of that call, on that thread, and forgotten when
 * the call ends. Nothing provisional is passed on to another chunk.
 */
public final class ChunkPlanCache {
    private static final Fix FIX = Fixes.LOSTCITIES_CHUNK_PLAN_CACHE;
    private static final ThreadLocal<Call> CURRENT = new ThreadLocal<>();
    /** What {@code BuildingInfo} computes later, when asked (or things that are not a result): not compared. */
    private static final Set<String> COMPUTED_LATER = Set.of("xmin", "xmax", "zmin", "zmax", "damageArea", "compiledPalette", "isOcean", "xBridgeTypeCalculated",
            "zBridgeTypeCalculated", "xBridgeType", "zBridgeType", "stairsCalculated", "stairDirection", "actualStairsCalculated", "actualStairDirection",
            "horizontalMonorail", "verticalMonorail", "desiredTerrainCorrectionHeights", "desiredMaxHeight1", "torchTodo", "postTodo", "memoizationLock",
            "instanceLock", "provider");
    /** For the negative control: the last result of another tile. */
    @Nullable
    private static volatile Object otherInfo, otherFeatures;

    /** The city of a chunk being generated on one thread. */
    private static final class Call {
        final List<Memory> touched = new ArrayList<>();
    }

    private record Note(Call call, Object value) {}

    /** What is remembered of a tile (a {@code ChunkPlan}): its features and its building. */
    public static final class Memory {
        @Nullable
        private volatile Note features, info;

        @Nullable
        private Note note(boolean building) { return building ? info : features; }

        /** What was remembered in this same call, or null. */
        @Nullable
        public Object lookup(boolean building) {
            Call l = CURRENT.get();
            if (l == null || FIX.mode() != Mode.ON) return null;
            FIX.runs.increment();
            Note n = note(building);
            if (n == null || n.call != l) return null;
            FIX.skips.increment();
            return n.value;
        }

        /** The mod has just answered: it is remembered until the call ends. */
        public void answered(boolean building, @Nullable Object value) {
            Call l = CURRENT.get();
            if (l == null || value == null) return;
            Note n = note(building);
            if (n != null && n.call == l) {
                if (FIX.mode() == Mode.CHECK) compare(building, n.value, value);
                return;
            }
            Note fresh = new Note(l, value);
            if (building) info = fresh; else features = fresh;
            l.touched.add(this);
        }

        private void forget(Call l) {
            Note r = features, i = info;
            if (r != null && r.call == l) features = null;
            if (i != null && i.call == l) info = null;
        }
    }

    private ChunkPlanCache() {}

    public static void begin() {
        if (FIX.mode() != Mode.OFF) CURRENT.set(new Call());
    }

    public static void finish() {
        Call l = CURRENT.get();
        if (l == null) return;
        CURRENT.remove();
        for (Memory m : l.touched) m.forget(l);
    }

    private static void compare(boolean building, Object remembered, Object original) {
        FIX.runs.increment();
        if (FIX.control()) {
            Object other = building ? otherInfo : otherFeatures;
            if (building) otherInfo = original; else otherFeatures = original;
            if (other == null) return;
            remembered = other;
        }
        if (remembered == original) return;
        FIX.comparisons.increment();
        String d = differs(remembered, original);
        if (d != null) FIX.mismatch((building ? "building: " : "features: ") + d);
    }

    /** The first field that differs between two results of the same class, or null. */
    @Nullable
    static String differs(Object a, Object b) {
        if (a.getClass() != b.getClass()) return a.getClass() + " / " + b.getClass();
        try {
            for (Field f : a.getClass().getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || COMPUTED_LATER.contains(f.getName())) continue;
                f.setAccessible(true);
                Object x = f.get(a), y = f.get(b);
                if (!same(x, y, 2)) return f.getName() + ": remembered " + x + ", original " + y;
            }
            return null;
        } catch (ReflectiveOperationException e) {
            return e.toString();
        }
    }

    /** Equal by {@code equals}; if the class does not define it, field by field down to {@code depth} levels. */
    private static boolean same(@Nullable Object x, @Nullable Object y, int depth) throws ReflectiveOperationException {
        if (Objects.equals(x, y)) return true;
        if (x == null || y == null || x.getClass() != y.getClass()) return false;
        if (x.getClass().isArray()) {
            int n = Array.getLength(x);
            if (n != Array.getLength(y)) return false;
            for (int i = 0; i < n; i++) if (!same(Array.get(x, i), Array.get(y, i), depth)) return false;
            return true;
        }
        if (depth == 0 || x.getClass().getName().startsWith("java.") || x.getClass().getMethod("equals", Object.class).getDeclaringClass() != Object.class) return false;
        for (Field f : x.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            if (!same(f.get(x), f.get(y), depth - 1)) return false;
        }
        return true;
    }
}
