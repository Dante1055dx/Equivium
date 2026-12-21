package io.github.dante1055dx.equivium.fixes;

import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;

/**
 * Own threads that answer yes/no questions ahead of time, independent of one another, in the order in which someone is going to ask for them
 * ({@link Lookahead}). Each question is computed at most ONCE and its answer is left in its slot: {@link #YES} or {@link #NO}; if it throws,
 * {@link #ERROR} and the first exception is kept. The requester uses only YES and NO: everything else it computes by its usual path. No game
 * classes: the JUnit tests exercise it as is.
 */
public final class ParallelAnswers {
    /** Slots: not taken; answered yes or no; threw; being computed by one of our threads; kept by the requester; left behind by the requester. */
    public static final int PENDING = 0, YES = 1, NO = 2, ERROR = 3, IN_PROGRESS = 4, REQUESTER = 5, SKIPPED = 6;
    /** The longest a waiter sleeps before looking again (the threads signal when each question finishes). */
    private static final long WAIT_NS = TimeUnit.MILLISECONDS.toNanos(2);

    @FunctionalInterface
    public interface Question {
        boolean answer() throws Exception;
    }

    private final ThreadPoolExecutor threads;
    private final int threadCount;
    /** Tests only: a deliberately injected fault (question 0 is stored inverted) to check that their checks see it. */
    static volatile boolean invertedControl;

    public ParallelAnswers(String name, int threadCount) {
        if (threadCount < 1) throw new IllegalArgumentException("threadCount < 1: " + threadCount);
        this.threadCount = threadCount;
        AtomicInteger counter = new AtomicInteger(1);
        threads = new ThreadPoolExecutor(threadCount, threadCount, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), runnable -> {
            Thread thread = new Thread(runnable, name + "-" + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        });
        threads.allowCoreThreadTimeOut(true);
    }

    public int threads() { return threadCount; }

    /** A new lookahead over these questions (the list must not change afterwards); it computes nothing until the first {@link Lookahead#request}. */
    public Lookahead lookahead(List<? extends Question> questions) { return new Lookahead(questions); }

    public void close() { threads.shutdownNow(); }

    /**
     * Questions in the order in which a single thread (the "requester") is going to ask for them. The own threads answer them ahead of time, in the
     * background and never beyond the cap that the requester sets with {@link #request}: the question it asks for plus a window. The requester does not
     * wait for extra work: it keeps the question if nobody has started it ({@link #claim}) or waits only for the one already in progress
     * ({@link #await}). The ones the requester left behind without asking for them are computed by nobody.
     */
    public final class Lookahead {
        private final List<? extends Question> questions;
        private final AtomicIntegerArray slots;
        private final AtomicInteger next = new AtomicInteger(), working = new AtomicInteger(), done = new AtomicInteger();
        private final AtomicReference<Throwable> firstError = new AtomicReference<>();
        private final LongAdder ns = new LongAdder();
        /** Written only by the requester (and it only goes up). */
        private volatile int cap;
        private volatile boolean closed;

        private Lookahead(List<? extends Question> questions) {
            this.questions = questions;
            this.slots = new AtomicIntegerArray(questions.size());
        }

        public int size() { return slots.length(); }

        public int slot(int i) { return slots.get(i); }

        public Throwable firstError() { return firstError.get(); }

        /** How many the own threads have answered (or that threw) so far. */
        public int done() { return done.get(); }

        /** How many the own threads are computing right now. */
        public int inProgress() {
            int count = 0;
            for (int i = 0; i < slots.length(); i++) if (slots.get(i) == IN_PROGRESS) count++;
            return count;
        }

        /** How long the own threads took on their questions, summed. */
        public long ns() { return ns.sum(); }

        /**
         * The requester is going for question {@code i}: the threads leave undone the earlier ones that nobody took (the requester has already passed
         * them) and work ahead up to {@code i + window} without going past the end. It starts the threads that are missing, at most those of the engine.
         */
        public void request(int i, int window) {
            int size = slots.length();
            if (closed || i < 0 || i >= size) return;
            // First what is past is left behind and then the cap goes up: a thread that sees the new cap also sees the new "next" (its CAS fails
            // if it was on an earlier one), and never computes something the requester already left behind. What is left behind is marked SKIPPED: this
            // way, a PENDING one behind "next" can only be one that a thread is taking (see willBeTaken).
            int previous = next.getAndAccumulate(i, Math::max);
            for (int j = previous; j < i; j++) slots.compareAndSet(j, PENDING, SKIPPED);
            int until = (int) Math.min(size, (long) i + Math.max(1, window));
            if (until > cap) cap = until;
            launch();
        }

        /** Starts the threads that are missing for what lies between "next" and the cap, at most those of the engine. */
        private void launch() {
            int wanted = Math.min(threadCount, cap - next.get());
            for (int current = working.get(); current < wanted; current = working.get()) {
                if (!working.compareAndSet(current, current + 1)) continue;
                try {
                    threads.execute(this::work);
                } catch (RejectedExecutionException e) {
                    working.decrementAndGet(); // engine closed: whatever is not done is resolved by the requester
                    return;
                }
            }
        }

        /** The requester keeps question {@code i} if no thread started it (it resolves it by its own path): true if it is now its own. */
        public boolean claim(int i) {
            return slots.compareAndSet(i, PENDING, REQUESTER) || slots.compareAndSet(i, SKIPPED, REQUESTER);
        }

        /**
         * The slot of {@code i} as soon as it stops being IN_PROGRESS (or PENDING with a thread that is going to take it); if {@code limitNanos}
         * pass, whatever is there. A PENDING that nobody is going to take returns right away.
         */
        public int await(int i, long limitNanos) {
            long deadline = System.nanoTime() + limitNanos;
            synchronized (this) {
                while (true) {
                    int state = slots.get(i);
                    if (state != IN_PROGRESS && !(state == PENDING && willBeTaken(i))) return state;
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0) return state;
                    try {
                        TimeUnit.NANOSECONDS.timedWait(this, Math.min(remaining, WAIT_NS));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return slots.get(i);
                    }
                }
            }
        }

        /** The threads take no more; those in progress finish. */
        public void close() {
            closed = true;
            signalWaiters();
        }

        /** Waits until no thread is still working on this lookahead (to then inspect everything that was left); false if the limit passed. */
        public boolean awaitThreads(long limitNanos) {
            long deadline = System.nanoTime() + limitNanos;
            synchronized (this) {
                while (working.get() > 0 && !threads.isShutdown()) {
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0) return false;
                    try {
                        TimeUnit.NANOSECONDS.timedWait(this, Math.min(remaining, WAIT_NS));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                }
            }
            return true;
        }

        /**
         * A PENDING that a thread is going to take: one a thread has already passed (what the requester left behind is SKIPPED, so this one is being
         * taken: between its two CAS operations), or one within the cap with the engine open; if no thread is left working, one is started.
         * <p>
         * Without looking at {@code working} after {@link #launch} (2026-12-20): a thread that runs out of work drops it to 0 an instant before
         * raising it again and carrying on, and a waiter that read it in that gap returned with PENDING and computed the question at the same time as
         * the thread. Within the cap and with the engine open, some thread is going to take it: those that exist or the one {@code launch} starts. If
         * the engine closes in the meantime, the next iteration of {@link #await} sees it.
         */
        private boolean willBeTaken(int i) {
            if (i < next.get()) return true;
            if (closed || i >= cap || threads.isShutdown()) return false;
            launch();
            return true;
        }

        private void work() {
            while (true) {
                for (int i = take(); i >= 0; i = take()) {
                    long start = System.nanoTime();
                    int result;
                    try {
                        result = questions.get(i).answer() ? YES : NO;
                        if (invertedControl && i == 0) result = result == YES ? NO : YES;
                    } catch (Throwable e) {
                        firstError.compareAndSet(null, e);
                        result = ERROR;
                    }
                    ns.add(System.nanoTime() - start);
                    slots.set(i, result);
                    done.incrementAndGet();
                    signalWaiters();
                }
                working.decrementAndGet();
                signalWaiters();
                // The requester may have raised the cap just after this thread found nothing: if there is work now and room for one more thread, carry on.
                if (!hasWork()) return;
                if (working.incrementAndGet() > threadCount) {
                    working.decrementAndGet();
                    return;
                }
            }
        }

        /** The next untaken question below the cap (this thread keeps it), or -1. */
        private int take() {
            while (!closed) {
                int i = next.get();
                if (i >= cap) return -1;
                if (next.compareAndSet(i, i + 1) && slots.compareAndSet(i, PENDING, IN_PROGRESS)) return i;
            }
            return -1;
        }

        private boolean hasWork() { return !closed && next.get() < cap; }

        private void signalWaiters() {
            synchronized (this) {
                notifyAll();
            }
        }
    }
}
