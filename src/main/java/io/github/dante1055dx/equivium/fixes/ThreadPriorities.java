package io.github.dante1055dx.equivium.fixes;

import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.ThreadFactory;

/**
 * thread_priorities: the priorities of Smooth Boot (Reloaded) 0.0.4, measured on the bench (2026-12-05):
 * vanilla's worker threads at 1 ({@code Worker-Main}: terrain generation, lighting and everything else in {@code Util.backgroundExecutor}) and the
 * integrated server at 5, the render thread's priority. The {@code IO-Worker} threads (reading and writing regions) are at 3 since 0.1.10, which on
 * Windows is "below normal" (HotSpot: 1-2 "lowest", 3-4 "below normal", 5-6 "normal"): above the {@code Worker-Main} threads and below the render
 * thread and the server. With 1 (0.1.8) the server waited stalled on its reads ({@code tryLoadFromStorage} → {@code scanChunk} →
 * {@code join}) longer than necessary (the buried treasure at A, 374 → 662.5 ms); with 5 (0.1.9) the treasure improved
 * (646 → 486 ms, p = 0.029), but while flying there were more slow frames (over 16.7 ms, 63 → 79, p = 0.029):
 * in flight the IO-Workers only compress and write what is unloaded (JFR: {@code Deflater.deflateBytesBytes} and {@code pwrite0}, ~0.2 cores, the
 * same in both arms) and with 5 they took turns away from the render thread instead of yielding. Vanilla (Forge 47.4.4,
 * {@code MinecraftServer.spin}) puts the server at 8 if there are more than 4 processors and the workers inherit the priority of the thread that
 * creates them; ModernFix ({@code mixin.perf.thread_priorities}, on by default) puts the integrated server and the {@code Worker-Main} threads at 4.
 * It does not change any result: it changes whom Windows gives the CPU to when there is not enough. With Smooth Boot: in flight, 1% low 109.8 versus
 * 96.6 and MSPT 20.9 versus 24.7; when the world settles, ~25% fewer chunks per second (accepted by the owner).
 * <p>
 * The dedicated server is left alone (there is no render thread to share with). CHECK mode: it sets them the same way and, in addition, each tally
 * looks at every live thread that has a target and counts as a mismatch any that has another priority (e.g. because another mod changed it afterwards).
 * Negative control: in CHECK mode and with {@code -Dequivium.control.thread_priorities=true}, the fix deliberately sets the wrong
 * priority (target + 2) and the tally must count every thread as a mismatch. No game classes.
 */
public final class ThreadPriorities {
    private static final Fix FIX = Fixes.THREAD_PRIORITIES;
    /** Smooth Boot (Reloaded) 0.0.4, its default values measured on the bench: work 1; integrated server and rendering 5. Regions: 3 (0.1.10). */
    public static final int WORKER = 1, IO = 3, SERVER = 5, RENDER = 5;
    private static volatile boolean negativeControl = SystemProperties.flag("control.thread_priorities");

    private ThreadPriorities() {}

    /** Once per tick (Equivium): the mode and the negative control. */
    public static void reread() {
        FIX.reread();
        negativeControl = SystemProperties.flag("control.thread_priorities");
    }

    /** Tests only. */
    static void setControlForTests(boolean enabled) { negativeControl = enabled; }

    /**
     * The priority a thread gets according to its name (vanilla's threads, Forge 47.4.4: {@code Util.makeExecutor} and {@code makeIoExecutor},
     * {@code MinecraftServer.spin}, {@code Minecraft}), or 0 if it is left alone. The server only counts if it is the integrated one.
     */
    public static int target(String name, boolean integrated) {
        if (name.startsWith("Worker-Main-")) return WORKER;
        if (name.startsWith("IO-Worker-")) return IO;
        if (integrated && name.equals("Server thread")) return SERVER;
        if (name.equals("Render thread")) return RENDER;
        return 0;
    }

    /** The priority actually set: the target or, with the negative control in CHECK mode, a deliberately wrong one. */
    static int priorityToApply(int target, Mode mode) {
        return mode == Mode.CHECK && negativeControl ? Math.min(Thread.MAX_PRIORITY, target + 2) : target;
    }

    /** Sets the priority a thread should have, whether it was just created or already exists; true if it touched it. */
    public static boolean adjust(Thread thread, boolean integrated) {
        Mode mode = FIX.mode();
        if (mode == Mode.OFF) return false;
        int target = target(thread.getName(), integrated);
        if (target == 0) return false;
        try {
            thread.setPriority(priorityToApply(target, mode));
        } catch (RuntimeException e) {
            FIX.recordFailure(e);
            return false;
        }
        FIX.runs.increment();
        return true;
    }

    /** Wraps the thread factory of {@code Util.makeExecutor} (ModernFix's, if present, stays inside: Equivium's runs after it). */
    public static ForkJoinPool.ForkJoinWorkerThreadFactory wrap(ForkJoinPool.ForkJoinWorkerThreadFactory factory) {
        return pool -> {
            ForkJoinWorkerThread thread = factory.newThread(pool);
            if (thread != null) adjust(thread, true);
            return thread;
        };
    }

    /** The same for the one of {@code Util.makeIoExecutor}. */
    public static ThreadFactory wrap(ThreadFactory factory) {
        return runnable -> {
            Thread thread = factory.newThread(runnable);
            if (thread != null) adjust(thread, true);
            return thread;
        };
    }

    /** A thread seen in a tally: name and priority. */
    public record Seen(String name, int priority) {}

    /** What a tally produces: per group, how many threads are at each priority; and the mismatches against what they should have. */
    public record Tally(Map<String, Map<Integer, Integer>> byGroup, int withTarget, List<String> mismatches) {}

    /** The group of a thread with a target, or null: the rest appear only as a count per priority, without a name (a mod could use a player's name). */
    static String group(String name, boolean integrated) {
        if (target(name, integrated) == 0) return null;
        if (name.startsWith("Worker-Main-")) return "Worker-Main";
        if (name.startsWith("IO-Worker-")) return "IO-Worker";
        return name;
    }

    /** Counts the threads by group and priority ("others": those without a target) and compares those with a target against it. No side effects. */
    public static Tally count(List<Seen> threads, boolean integrated) {
        Map<String, Map<Integer, Integer>> byGroup = new TreeMap<>();
        List<String> mismatches = new ArrayList<>();
        int withTarget = 0;
        for (Seen seen : threads) {
            String group = group(seen.name(), integrated);
            byGroup.computeIfAbsent(group == null ? "others" : group, k -> new TreeMap<>()).merge(seen.priority(), 1, Integer::sum);
            if (group == null) continue;
            int target = target(seen.name(), integrated);
            withTarget++;
            if (seen.priority() != target) mismatches.add(seen.name() + ": priority " + seen.priority() + ", should be " + target);
        }
        return new Tally(byGroup, withTarget, mismatches);
    }

    /** The JVM's live threads (without stacks: cheaper than {@code Thread.getAllStackTraces}). */
    public static List<Seen> liveThreads() {
        ThreadGroup root = Thread.currentThread().getThreadGroup();
        while (root.getParent() != null) root = root.getParent();
        Thread[] threads = new Thread[root.activeCount() * 2 + 16];
        int count = root.enumerate(threads, true);
        List<Seen> seen = new ArrayList<>(count);
        for (int i = 0; i < count; i++) seen.add(new Seen(threads[i].getName(), threads[i].getPriority()));
        return seen;
    }

    /** A tally in the game: in CHECK mode it adds comparisons and mismatches; it always returns the summary for the log. */
    public static Map<String, Object> recount(boolean integrated) {
        Tally tally = count(liveThreads(), integrated);
        Mode mode = FIX.mode();
        if (mode == Mode.CHECK) {
            FIX.comparisons.add(tally.withTarget());
            for (String mismatch : tally.mismatches()) FIX.mismatch(mismatch);
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("mode", mode.name());
        summary.put("integrated", integrated);
        summary.put("with_target", tally.withTarget());
        summary.put("mismatches", tally.mismatches().size());
        if (!tally.mismatches().isEmpty()) summary.put("first_mismatch", tally.mismatches().get(0));
        if (negativeControl && mode == Mode.CHECK) summary.put("negative_control", true);
        Map<String, Object> groups = new LinkedHashMap<>();
        tally.byGroup().forEach((group, priorities) -> groups.put(group, priorities));
        summary.put("by_group", groups);
        return summary;
    }
}
