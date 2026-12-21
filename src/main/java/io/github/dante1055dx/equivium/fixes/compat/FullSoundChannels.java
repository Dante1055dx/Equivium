package io.github.dante1055dx.equivium.fixes.compat;

import com.mojang.blaze3d.audio.Library;
import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Vanilla, {@code SoundEngine.play}: with all channels busy, the render thread waits for the sound thread to finish its whole queue just to learn that
 * there is no channel and then discards the sound. With Sound Physics each sound in the queue costs ~1 ms: in the shootout that means frames of 4 to 7 s
 *.
 * <p>
 * The only thing that frees channels while the game runs is the {@code ChannelAccess.scheduleTick} task (for those that have already stopped);
 * {@code clear} runs on the render thread itself, after {@code SoundEngineExecutor.flush}, which discards the queue. So if no tick task is pending or
 * running and the pool is already full, the request is certain to fail: it is answered "no channel" without waiting. If a tick is pending, it waits as
 * usual.
 * <p>
 * Memory order: the tick releases channels and then decrements the counter; this thread reads the counter and then the pool. If it reads 0, it sees all
 * the released channels; busy ones it does not see yet can only make it wait longer than needed.
 */
public final class FullSoundChannels {
    private static final Fix FIX = Fixes.SOUND_FULL_CHANNELS_NO_WAIT;
    /** Tick tasks queued or running. */
    private static final AtomicInteger TICKS = new AtomicInteger();

    private FullSoundChannels() {}

    public static Mode mode() { return FIX.mode(); }

    /** The tick task, wrapped so that it is counted while it is queued or running. */
    public static Runnable count(Runnable task) {
        TICKS.incrementAndGet();
        return () -> {
            try {
                task.run();
            } finally {
                TICKS.decrementAndGet();
            }
        };
    }

    /** {@code flush} waited for the sound thread to finish and discarded the queue: no tick task is left. */
    public static void drained() { TICKS.set(0); }

    /** true if the channel request is certain to fail. */
    public static boolean surelyNoChannel(Library library, boolean streaming) {
        return TICKS.get() == 0 && SoundChannels.full(library, streaming);
    }

    /** ON: answered "no channel" without waiting. */
    public static void saved() { FIX.skips.increment(); }

    public static void used() { FIX.runs.increment(); }

    /** CHECK: it waited like vanilla. Predicting "no channel" when vanilla then gave a channel would be a lost sound. Control: flags the hits. */
    public static void compare(boolean prediction, boolean gotChannel) {
        FIX.comparisons.increment();
        if (prediction) FIX.skips.increment();
        if (FIX.control() ? prediction && !gotChannel : prediction && gotChannel) FIX.mismatch("predicted no channel, vanilla " + (gotChannel ? "gave a channel" : "gave no channel"));
    }
}
