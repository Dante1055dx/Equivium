package io.github.dante1055dx.equivium.fixes;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The engine of parallel_structure_search ({@link ParallelAnswers.Lookahead}): each question is computed at most once and its answer is left in ITS slot;
 * the threads do not go past the cap nor compute what the requester left behind; what the requester keeps is touched by no thread; an error stays in its
 * slot without touching the others; the requester does not get stuck waiting for a question nobody is going to take; closing stops the threads.
 */
class ParallelAnswersTest {
    private static final long LONG_WAIT = TimeUnit.SECONDS.toNanos(30);

    @AfterEach
    void withoutControl() { ParallelAnswers.invertedControl = false; }

    private static boolean answerTo(int i) { return i % 3 == 0; }

    private static int slotFor(boolean yes) { return yes ? ParallelAnswers.YES : ParallelAnswers.NO; }

    /** Questions that count how many times they ran; they can sleep and one of them can throw. */
    private static List<ParallelAnswers.Question> questions(int n, AtomicIntegerArray runs, long sleepMs, int throwing) {
        List<ParallelAnswers.Question> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int index = i;
            list.add(() -> {
                runs.incrementAndGet(index);
                if (sleepMs > 0) Thread.sleep(sleepMs);
                if (index == throwing) throw new IllegalStateException("on purpose " + index);
                return answerTo(index);
            });
        }
        return list;
    }

    /** What the requester did in one walk: the answer it got on each request and which ones it kept. */
    private record Walk(ParallelAnswers.Lookahead lookahead, int[] obtained, boolean[] own) {}

    /**
     * The requester walks {@code requested} (in increasing order) like vanilla: with {@code claiming}, it keeps the ones no thread started and
     * resolves them itself (as in ON mode); without, it waits for the threads' answer (as in CHECK mode). At the end it closes and waits for the threads.
     */
    private static Walk walk(ParallelAnswers engine, List<ParallelAnswers.Question> questions, int[] requested, int window, boolean claiming) {
        ParallelAnswers.Lookahead lookahead = engine.lookahead(questions);
        int[] obtained = new int[questions.size()];
        boolean[] own = new boolean[questions.size()];
        for (int i : requested) {
            boolean mine = claiming && lookahead.claim(i);
            lookahead.request(i, window);
            if (mine) {
                own[i] = true;
                obtained[i] = slotFor(answerTo(i));
            } else {
                obtained[i] = lookahead.await(i, LONG_WAIT);
            }
        }
        lookahead.close();
        assertTrue(lookahead.awaitThreads(LONG_WAIT), "the threads did not finish");
        return new Walk(lookahead, obtained, own);
    }

    /** What is expected of a walk. Empty list if everything is fine. */
    private static List<String> problems(Walk walk, AtomicIntegerArray runs, int[] requested, int window) {
        List<String> problems = new ArrayList<>();
        ParallelAnswers.Lookahead lookahead = walk.lookahead();
        if (lookahead.firstError() != null) problems.add("error " + lookahead.firstError());
        BitSet inWindow = new BitSet();
        for (int r : requested) inWindow.set(r, Math.min(lookahead.size(), r + window));
        int executed = 0;
        for (int i = 0; i < lookahead.size(); i++) {
            int slot = lookahead.slot(i);
            if (runs.get(i) > 1) problems.add("question " + i + " ran " + runs.get(i) + " times");
            if (runs.get(i) == 1) {
                executed++;
                if (slot != slotFor(answerTo(i))) problems.add("slot " + i + " = " + slot);
                if (!inWindow.get(i)) problems.add("question " + i + " ran outside every window");
            } else if (slot != ParallelAnswers.PENDING && slot != ParallelAnswers.REQUESTER && slot != ParallelAnswers.SKIPPED) {
                problems.add("slot " + i + " = " + slot + " without running the question");
            }
            if (walk.own()[i] && runs.get(i) != 0) problems.add("question " + i + " of the requester ran on a thread");
        }
        for (int r : requested) {
            if (walk.obtained()[r] != slotFor(answerTo(r))) problems.add("request " + r + " got " + walk.obtained()[r]);
        }
        if (lookahead.done() != executed) problems.add("done " + lookahead.done() + ", executed " + executed);
        return problems;
    }

    @Test
    void eachQuestionAtMostOnceAndInItsSlot() {
        ParallelAnswers engine = new ParallelAnswers("Test", 4);
        try {
            for (int n : new int[] {1, 2, 7, 100, 1000}) {
                for (int window : new int[] {1, 3, 14}) {
                    for (boolean claiming : new boolean[] {true, false}) {
                        AtomicIntegerArray runs = new AtomicIntegerArray(n);
                        int[] all = IntStream.range(0, n).toArray();
                        Walk walk = walk(engine, questions(n, runs, 0, -1), all, window, claiming);
                        assertEquals(List.of(), problems(walk, runs, all, window), "n " + n + ", window " + window + ", claiming " + claiming);
                        if (!claiming) assertEquals(n, walk.lookahead().done(), "without claiming, the threads compute all of them");
                    }
                }
            }
        } finally {
            engine.close();
        }
    }

    /** What vanilla passed without asking for (it was on disk, another mod discarded it) is computed by nobody. */
    @Test
    void whatTheRequesterLeavesBehindIsComputedByNobody() {
        ParallelAnswers engine = new ParallelAnswers("Test", 4);
        try {
            int n = 300, window = 5;
            int[] requested = {0, 50, 51, 120, 299};
            AtomicIntegerArray runs = new AtomicIntegerArray(n);
            Walk walk = walk(engine, questions(n, runs, 1, -1), requested, window, true);
            assertEquals(List.of(), problems(walk, runs, requested, window));
            for (int i = 5; i < 50; i++) assertEquals(0, runs.get(i), "question " + i);
        } finally {
            engine.close();
        }
    }

    @Test
    void anErrorStaysInItsSlotAndTheOthersCarryOn() {
        ParallelAnswers engine = new ParallelAnswers("Test", 3);
        try {
            int n = 20;
            AtomicIntegerArray runs = new AtomicIntegerArray(n);
            ParallelAnswers.Lookahead lookahead = engine.lookahead(questions(n, runs, 0, 7));
            for (int i = 0; i < n; i++) {
                lookahead.request(i, 6);
                assertEquals(i == 7 ? ParallelAnswers.ERROR : slotFor(answerTo(i)), lookahead.await(i, LONG_WAIT), "question " + i);
            }
            assertTrue(lookahead.firstError() instanceof IllegalStateException, String.valueOf(lookahead.firstError()));
            assertEquals(n, lookahead.done());
        } finally {
            engine.close();
        }
    }

    @Test
    void awaitDoesNotGetStuckOnOneNobodyWillTake() {
        ParallelAnswers engine = new ParallelAnswers("Test", 2);
        try {
            AtomicIntegerArray runs = new AtomicIntegerArray(10);
            ParallelAnswers.Lookahead lookahead = engine.lookahead(questions(10, runs, 0, -1));
            long start = System.nanoTime();
            assertEquals(ParallelAnswers.PENDING, lookahead.await(5, LONG_WAIT), "nothing requested");
            lookahead.request(0, 2);
            assertEquals(ParallelAnswers.YES, lookahead.await(0, LONG_WAIT));
            assertEquals(ParallelAnswers.PENDING, lookahead.await(5, LONG_WAIT), "beyond the cap");
            lookahead.request(3, 1);
            assertEquals(ParallelAnswers.YES, lookahead.await(3, LONG_WAIT));
            assertEquals(ParallelAnswers.SKIPPED, lookahead.await(2, LONG_WAIT), "left behind");
            assertTrue(lookahead.claim(2), "what was left behind can be resolved by the requester if it ends up asking for it");
            lookahead.close();
            assertEquals(ParallelAnswers.PENDING, lookahead.await(4, LONG_WAIT), "closed");
            assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(5), "it waited for the limit");
            assertEquals(0, runs.get(2));
        } finally {
            engine.close();
        }
    }

    @Test
    void withTheEngineClosedTheRequesterResolvesIt() {
        ParallelAnswers engine = new ParallelAnswers("Test", 2);
        engine.close();
        AtomicIntegerArray runs = new AtomicIntegerArray(5);
        ParallelAnswers.Lookahead lookahead = engine.lookahead(questions(5, runs, 0, -1));
        long start = System.nanoTime();
        lookahead.request(0, 5);
        assertEquals(ParallelAnswers.PENDING, lookahead.await(1, LONG_WAIT));
        assertTrue(lookahead.claim(1));
        assertTrue(lookahead.awaitThreads(LONG_WAIT));
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(5), "it waited for the limit");
        for (int i = 0; i < 5; i++) assertEquals(0, runs.get(i), "question " + i);
    }

    @Test
    void closingStopsTheThreads() throws InterruptedException {
        ParallelAnswers engine = new ParallelAnswers("Test", 3);
        try {
            int n = 200;
            AtomicIntegerArray runs = new AtomicIntegerArray(n);
            ParallelAnswers.Lookahead lookahead = engine.lookahead(questions(n, runs, 10, -1));
            lookahead.request(0, n);
            Thread.sleep(35);
            lookahead.close();
            assertTrue(lookahead.awaitThreads(LONG_WAIT));
            int done = lookahead.done();
            assertTrue(done > 0 && done < n, "done " + done);
            for (int i = 0; i < n; i++) assertTrue(lookahead.slot(i) != ParallelAnswers.IN_PROGRESS, "slot " + i + " in progress");
            Thread.sleep(50);
            assertEquals(done, lookahead.done(), "a thread started another one after closing");
        } finally {
            engine.close();
        }
    }

    /** Many random walks (size, window, what is requested, whether it claims), with the threads competing: always the same rules. */
    @Test
    void manyRandomWalks() {
        Random random = new Random(20261205L);
        ParallelAnswers engine = new ParallelAnswers("Test", 6);
        try {
            for (int round = 0; round < 300; round++) {
                int n = 1 + random.nextInt(300), window = 1 + random.nextInt(20);
                int[] requested = IntStream.range(0, n).filter(i -> random.nextInt(4) == 0).toArray();
                boolean claiming = random.nextBoolean();
                AtomicIntegerArray runs = new AtomicIntegerArray(n);
                Walk walk = walk(engine, questions(n, runs, 0, -1), requested, window, claiming);
                assertEquals(List.of(), problems(walk, runs, requested, window), "round " + round);
            }
        } finally {
            engine.close();
        }
    }

    /**
     * The same with the processor busy with foreign threads (2026-12-20): that is how, in the public build, a request that came back PENDING without
     * running out of time was seen. A thread that ran out of work dropped "working" to 0 right before raising it again, and a waiter read it in that gap.
     */
    @Test
    void manyRandomWalksWithTheProcessorBusy() throws InterruptedException {
        Random random = new Random(20261220L);
        ParallelAnswers engine = new ParallelAnswers("Test", 4);
        java.util.concurrent.atomic.AtomicBoolean keepGoing = new java.util.concurrent.atomic.AtomicBoolean(true);
        List<Thread> busyThreads = new ArrayList<>();
        for (int k = 0; k < 2 * Runtime.getRuntime().availableProcessors(); k++) {
            Thread thread = new Thread(() -> {
                long x = 0;
                while (keepGoing.get()) x += System.nanoTime() % 7;
                if (x == 42) System.out.print("");
            });
            thread.setDaemon(true);
            thread.start();
            busyThreads.add(thread);
        }
        try {
            for (int round = 0; round < 10000; round++) {
                int n = 1 + random.nextInt(40), window = 1 + random.nextInt(2);
                int[] requested = IntStream.range(0, n).filter(i -> random.nextInt(3) == 0).toArray();
                AtomicIntegerArray runs = new AtomicIntegerArray(n);
                Walk walk = walk(engine, questions(n, runs, 0, -1), requested, window, false);
                assertEquals(List.of(), problems(walk, runs, requested, window), "round " + round);
            }
        } finally {
            keepGoing.set(false);
            for (Thread thread : busyThreads) thread.join();
            engine.close();
        }
    }

    /** Negative control: with question 0 deliberately stored inverted, the checks above must see it, and only that. */
    @Test
    void negativeControlChecksSeeTheChangedAnswer() {
        ParallelAnswers.invertedControl = true;
        ParallelAnswers engine = new ParallelAnswers("Test", 4);
        try {
            int n = 50, window = 7;
            AtomicIntegerArray runs = new AtomicIntegerArray(n);
            int[] all = IntStream.range(0, n).toArray();
            Walk walk = walk(engine, questions(n, runs, 0, -1), all, window, false);
            assertEquals(List.of("slot 0 = 2", "request 0 got 2"), problems(walk, runs, all, window));
        } finally {
            engine.close();
        }
    }
}
