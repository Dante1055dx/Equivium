package io.github.dante1055dx.equivium.fixes.compat;

import com.mojang.blaze3d.audio.Library;
import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

/**
 * Vanilla: every new sound asks the sound thread for a channel and the render thread waits for the answer, behind everything that thread has queued;
 * with Sound Physics every queued sound casts hundreds of rays (2026-12-16: 2493 waits and 4.2 s stalled out of 23 s of shootout). The
 * answer can only be "no" if all the channels are busy: if one is spare, it is reserved and the sound thread creates it in its turn, in the same order as
 * before, without anyone waiting. With the channels full, or with too many reserved, it waits as usual.
 */
public final class SoundChannels {
    private static final Fix FIX = Fixes.SOUND_START_NO_WAIT;
    /** Sounds reserved but not yet created: beyond this it waits, like vanilla, so that the sound thread's queue does not grow without limit. */
    private static final int MAX_RESERVED = 64;
    private static final LongAdder FULL = new LongAdder(), FAILED = new LongAdder();

    /** What the channel pool mixin reports about itself. */
    public interface ChannelPool {
        int equivium$busy();

        int equivium$total();
    }

    /** A channel pool, with the channels the render thread has already reserved and the sound thread has not yet created. */
    public static final class Reservation {
        final Object pool;
        final AtomicInteger reserved = new AtomicInteger();

        Reservation(Object pool) { this.pool = pool; }
    }

    private static final Field[] POOL_FIELDS = new Field[2];

    static {
        FIX.extra(() -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("waits_when_full", FULL.sum());
            m.put("failed_channels", FAILED.sum());
            return m;
        });
    }

    private SoundChannels() {}

    public static Mode mode() { return FIX.mode(); }

    private static Object pool(Library library, int which) {
        try {
            if (POOL_FIELDS[which] == null) POOL_FIELDS[which] = ObfuscationReflectionHelper.findField(Library.class, which == 0 ? "f_83689_" : "f_83690_");
            return POOL_FIELDS[which].get(library);
        } catch (ReflectiveOperationException | RuntimeException e) {
            FIX.recordFailure(e);
            return "";
        }
    }

    /** Reserves a channel, or returns false if it has to wait like vanilla. Only the render thread reserves. */
    public static boolean reserve(Library library, Reservation[] reservations, boolean streaming) {
        int which = streaming ? 1 : 0;
        Object g = pool(library, which);
        Reservation r = reservations[which];
        if (r == null || r.pool != g) reservations[which] = r = new Reservation(g);
        if (!(g instanceof ChannelPool channels)) return false;
        // Reserved first: the sound thread occupies the channel before subtracting the reservation, so at most it is counted twice (and it waits).
        int reserved = r.reserved.get();
        if (reserved >= MAX_RESERVED || reserved + channels.equivium$busy() >= channels.equivium$total()) {
            FULL.increment();
            return false;
        }
        r.reserved.incrementAndGet();
        return true;
    }

    /** sound_full_channels_no_wait: the channel pool has all channels busy as far as this thread can see (it may see fewer than there are, never more if there are no pending ticks). */
    public static boolean full(Library library, boolean streaming) {
        return pool(library, streaming ? 1 : 0) instanceof ChannelPool channels && channels.equivium$busy() >= channels.equivium$total();
    }

    /** The sound thread has created (or failed to create) the reserved channel. */
    public static void created(Reservation r, boolean ok) {
        r.reserved.decrementAndGet();
        if (!ok) FAILED.increment();
    }

    public static void used() { FIX.runs.increment(); }

    public static void saved() { FIX.skips.increment(); }

    /** CHECK: it waited like vanilla. Having reserved one when there was none would be a sound that vanilla would not have played. */
    public static void compare(boolean reserved, boolean gotChannel) {
        FIX.comparisons.increment();
        if (FIX.control() ? gotChannel : reserved && !gotChannel) FIX.mismatch("reserved " + reserved + ", vanilla " + (gotChannel ? "gave a channel" : "gave no channel"));
    }
}
