package io.github.dante1055dx.equivium.fixes;

import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import org.lwjgl.system.MemoryUtil;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * The direct path of {@code BufferBuilder.vertex} writes each entity vertex in 17 pieces (each one checks the buffer bounds and re-reads the
 * position); here, the same bytes in 10 writes, with the bounds checked once. Benchmark: from 18.8 to
 * 8.3 ns per vertex for the write alone.
 * <p>
 * The bytes are not assumed to be equal: the first {@link #TESTING} vertices of the session are written by vanilla and compared with the ones from here, and if
 * one differs the fix is no longer used. {@code ModPatches.entityVertices} only hooks it up if the vanilla path is exactly as it was reviewed.
 */
public final class EntityVertices {
    private static final Fix FIX = Fixes.ENTITY_VERTEX_BULK_WRITE;
    static final int TESTING = 256;
    private static final AtomicInteger verified = new AtomicInteger();
    private static volatile boolean ready, discarded;

    private EntityVertices() {}

    /** true: write here. false: let vanilla write, and {@link #watching} says whether to compare. */
    public static boolean ready() { return ready && FIX.mode() == Fixes.Mode.ON; }

    public static boolean watching() { return !discarded && FIX.mode() != Fixes.Mode.OFF; }

    public static boolean control() { return FIX.control(); }

    /** What vanilla wrote versus what the shortcut would have written. {@code advance}: how far vanilla moved the position. */
    public static void compare(long vanilla, long shortcut, int advance, int bytes) {
        FIX.comparisons.increment();
        String reason = advance != bytes ? "vanilla advances " + advance + " bytes, not " + bytes : null;
        // The last byte is padding: neither path writes it.
        for (int i = 0; reason == null && i < bytes - 1; i++) {
            byte x = MemoryUtil.memGetByte(vanilla + i), y = MemoryUtil.memGetByte(shortcut + i);
            if (x != y) reason = "byte " + i + " of " + bytes + ": " + x + ", not " + y;
        }
        if (reason != null) {
            discarded = true;
            ready = false;
            FIX.mismatch(reason);
        } else if (verified.incrementAndGet() >= TESTING && !discarded) ready = true;
    }

    /** In blocks: a shared counter per vertex would cost more than the vertex. */
    public static void count(int n) {
        FIX.runs.add(n);
        FIX.skips.add(n);
    }

    /** Only for the tests. */
    static void reset() {
        ready = discarded = false;
        verified.set(0);
    }
}
