package io.github.dante1055dx.equivium.fixes;

import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * thread_priorities: which thread gets which priority (by the name vanilla gives them), that the wrapped factories set it on real threads, that
 * OFF touches nothing, that the tally sees a thread with another priority and that its negative control is visible.
 */
class ThreadPrioritiesTest {
    private static final Fixes.Fix FIX = Fixes.THREAD_PRIORITIES;

    @BeforeEach
    void setUp() { FIX.resetForTests(); }

    @AfterEach
    void tearDown() {
        FIX.setModeForTests(Mode.ON);
        ThreadPriorities.setControlForTests(false);
        FIX.resetForTests();
    }

    @Test
    void targetByVanillaThreadName() {
        assertEquals(1, ThreadPriorities.target("Worker-Main-12", true));
        assertEquals(3, ThreadPriorities.target("IO-Worker-3", false),
                "0.1.10: the IO-Workers at 3 (\"below normal\" on Windows): above the Worker-Main threads and below the render thread and the server");
        assertEquals(5, ThreadPriorities.target("Server thread", true));
        assertEquals(0, ThreadPriorities.target("Server thread", false), "the dedicated server is left alone");
        assertEquals(5, ThreadPriorities.target("Render thread", true));
        for (String other : new String[] {"Worker-ResourceReload-1", "Worker-Main", "Netty Client IO #0", "Chunk Render Task Executor #1",
                "Equivium-StructureSearch-1", "Sound engine"}) {
            assertEquals(0, ThreadPriorities.target(other, true), other);
        }
    }

    /** The threads created by the wrapped factories (like those of Util, with the name set inside) come out with the right priority. */
    @Test
    void wrappedFactoriesSetThePriority() throws Exception {
        FIX.setModeForTests(Mode.ON);
        ForkJoinPool.ForkJoinWorkerThreadFactory vanillaFactory = pool -> {
            ForkJoinWorkerThread thread = ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool);
            thread.setName("Worker-Main-" + thread.getId());
            thread.setPriority(4); // what ModernFix leaves inside
            return thread;
        };
        ForkJoinPool pool = new ForkJoinPool(2, ThreadPriorities.wrap(vanillaFactory), null, true);
        try {
            assertEquals(1, (int) pool.submit(() -> Thread.currentThread().getPriority()).get(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        ThreadFactory ioFactory = runnable -> {
            Thread thread = new Thread(runnable);
            thread.setName("IO-Worker-" + thread.getId());
            thread.setPriority(8); // what vanilla inherits from the integrated server: the test only passes if the wrapper changes it
            return thread;
        };
        ExecutorService executor = Executors.newCachedThreadPool(ThreadPriorities.wrap(ioFactory));
        try {
            assertEquals(3, (int) executor.submit(() -> Thread.currentThread().getPriority()).get(10, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
        // a ForkJoinPool may create one or two workers for a task: at least one per factory
        assertTrue(FIX.runs.sum() >= 2, "runs " + FIX.runs.sum());
    }

    @Test
    void offTouchesNothing() {
        FIX.setModeForTests(Mode.OFF);
        Thread thread = new Thread(() -> {}, "Worker-Main-7");
        thread.setPriority(4);
        assertFalse(ThreadPriorities.adjust(thread, true));
        assertEquals(4, thread.getPriority());
        assertEquals(0, FIX.runs.sum());
    }

    @Test
    void tallySeesWhatLacksItsPriorityAndDoesNotExposeForeignNames() {
        List<ThreadPriorities.Seen> threads = List.of(new ThreadPriorities.Seen("Worker-Main-1", 1), new ThreadPriorities.Seen("Worker-Main-2", 4),
                new ThreadPriorities.Seen("IO-Worker-9", 3), new ThreadPriorities.Seen("IO-Worker-10", 1), new ThreadPriorities.Seen("IO-Worker-11", 5),
                new ThreadPriorities.Seen("Server thread", 5), new ThreadPriorities.Seen("Render thread", 5),
                new ThreadPriorities.Seen("A mod's thread with a name", 7));
        ThreadPriorities.Tally tally = ThreadPriorities.count(threads, true);
        assertEquals(7, tally.withTarget());
        assertEquals(List.of("Worker-Main-2: priority 4, should be 1", "IO-Worker-10: priority 1, should be 3", "IO-Worker-11: priority 5, should be 3"),
                tally.mismatches(), "an IO-Worker at 1 (0.1.8) or at 5 (0.1.9) is a mismatch since 0.1.10");
        assertEquals(1, tally.byGroup().get("others").get(7));
        assertNull(tally.byGroup().get("A mod's thread with a name"));
        assertEquals(2, tally.byGroup().get("Worker-Main").values().stream().mapToInt(Integer::intValue).sum());
    }

    /** Negative control: in CHECK mode with the control, the fix deliberately sets target + 2 and the tally counts it on every thread. */
    @Test
    void negativeControlTallySeesTheWrongPriority() {
        FIX.setModeForTests(Mode.CHECK);
        ThreadPriorities.setControlForTests(true);
        Thread worker = new Thread(() -> {}, "Worker-Main-3"), server = new Thread(() -> {}, "Server thread"), io = new Thread(() -> {}, "IO-Worker-4");
        assertTrue(ThreadPriorities.adjust(worker, true));
        assertTrue(ThreadPriorities.adjust(server, true));
        assertTrue(ThreadPriorities.adjust(io, true));
        assertEquals(3, worker.getPriority());
        assertEquals(7, server.getPriority());
        assertEquals(5, io.getPriority(), "with the control, the IO-Worker ends up at 3 + 2 = 5 (the 0.1.9 value) and the tally has to see it");
        ThreadPriorities.Tally tally = ThreadPriorities.count(List.of(new ThreadPriorities.Seen(worker.getName(), worker.getPriority()),
                new ThreadPriorities.Seen(server.getName(), server.getPriority()), new ThreadPriorities.Seen(io.getName(), io.getPriority())), true);
        assertEquals(3, tally.mismatches().size(), tally.mismatches().toString());
        // without the control, in CHECK mode it sets the right values and the tally sees nothing
        ThreadPriorities.setControlForTests(false);
        assertTrue(ThreadPriorities.adjust(worker, true));
        assertTrue(ThreadPriorities.adjust(server, true));
        assertTrue(ThreadPriorities.adjust(io, true));
        assertEquals(List.of(), ThreadPriorities.count(List.of(new ThreadPriorities.Seen(worker.getName(), worker.getPriority()),
                new ThreadPriorities.Seen(server.getName(), server.getPriority()), new ThreadPriorities.Seen(io.getName(), io.getPriority())), true)
                .mismatches());
    }
}
