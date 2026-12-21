package io.github.dante1055dx.equivium.fixes.eventbus;

import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.SystemProperties;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import io.github.dante1055dx.equivium.fixes.eventbus.DispatchPlan.Step;
import io.github.dante1055dx.equivium.fixes.eventbus.DispatchPlan.Kind;
import net.minecraftforge.eventbus.BusBuilderImpl;
import net.minecraftforge.eventbus.api.BusBuilder;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.IEventBusInvokeDispatcher;
import net.minecraftforge.eventbus.api.IEventListener;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;

/**
 * event_bus_direct_dispatch: Forge's bus calls its listeners through a compiled dispatch instead of the generic loop.
 *
 * <p>What it costs (PROVEN, JFR CPU samples, which do not wait for a safepoint): the part that JFR sees
 * of the bus's own dispatch (leaf in EventBus.post, ASMEventHandler.invoke, the {@code __Class_method_Event.invoke} bridges, doCastFilter or
 * the lists) is 3.1-3.4% of the server thread (base and arena of 200) and 1.4-1.9% of the render thread. That falls short: with
 * vanilla (A), JFR recorded 27.1 CPU samples per second of the server in the arena and with this dispatch (B) 31.0 (base: 27.5 and 29.9), and the
 * server CPU per tick dropped 13% in the arena (INFERRED: the time in the stubs of the megamorphic calls, which JFR cannot walk).
 * In vanilla every listener costs two megamorphic calls ({@code IEventListener.invoke} from the loop and {@code handler.invoke} from
 * ASMEventHandler) that the JIT cannot inline. The methods of the hidden class do not show up in stacks (neither in JFR nor in
 * {@code Thread.getStackTrace}): their time is charged to {@code EquiviumEventBus.post}.
 *
 * <p>How it works: the listener list of an event never changes (eventbus builds a new list every time someone registers or leaves), so
 * for every list that is used a lot ({@link #threshold} times in a row) a hidden class is compiled with the listeners as constants
 * ({@link DispatchCompiler}) following the {@link DispatchPlan}. On every post the vanilla list is taken and, if it is the same one (identity) as
 * the compiled one, its dispatch is used; otherwise, vanilla.
 *
 * <p>Equivalence: the plan copies the loop of EventBus.post and ASMEventHandler.invoke from eventbus 6.2.33, and is only compiled if the bytecode of
 * those methods is that one ({@link EventBusFingerprint}). CHECK dispatches through vanilla with a dispatcher that records whom vanilla calls and compares it
 * with the plan, position by position (same listener; for an ASMEventHandler, same handler, same subscription and same filter), and also
 * compiles (without using it) every dispatch, to exercise the compiler with the real lists. With {@code -Dequivium.control.event_bus_direct_dispatch=true} the last
 * listener is removed from the plan used in the comparison and CHECK has to count mismatches. Since 0.1.5 the mismatches of the posts
 * compared WITHOUT the negative control are counted separately ({@code uncontrolled_mismatches}, with the first one): in s145 the control was switched off between
 * two reads of the counters and 466 of its mismatches fell into the next phase; this way they are not confused.
 */
public final class DirectDispatch {
    public static final Fix FIX = Fixes.EVENT_BUS_DIRECT_DISPATCH;
    /** Consecutive posts with the same list before compiling it: rare events keep going through vanilla. */
    static volatile int threshold = (int) SystemProperties.number("event_bus_direct_dispatch.threshold", 64);
    /** Per event class: if its list changes more times than this, it stays with vanilla (it is not compiled endlessly). */
    static final int MAX_COMPILATIONS = 16;
    /** With fewer listeners than this nothing is gained. */
    static final int MIN_CALLABLES = 2;
    private static volatile boolean negativeControl;

    private static final LongAdder COMPILED = new LongAdder(), CHECKED_POSTS = new LongAdder(), CHECKED_CALLS = new LongAdder(),
            UNCONTROLLED_MISMATCHES = new LongAdder(), CHANGED_LISTS = new LongAdder();
    /** The first mismatch of a post compared without the negative control (null: none). */
    private static volatile String firstUncontrolled;
    private static final Map<String, Slot> SLOTS_BY_NAME = new java.util.concurrent.ConcurrentHashMap<>();
    private static final ClassValue<Slot> SLOTS = new ClassValue<>() {
        @Override
        protected Slot computeValue(Class<?> c) {
            Slot r = new Slot();
            SLOTS_BY_NAME.put(c.getName(), r);
            return r;
        }
    };

    /** What {@link #build} built: the summary says whether EVENT_BUS is an EquiviumEventBus. */
    private static volatile String bus = "not built (the mixin did not run)";

    static {
        FIX.extra(DirectDispatch::extra);
    }

    private DirectDispatch() {}

    /** What was compiled (or the decision not to compile) for ONE list of ONE bus. dispatcher null: that list goes through vanilla. */
    record Compiled(EquiviumEventBus bus, IEventListener[] listeners, List<Step> plan, Dispatcher dispatcher) {}

    /** Per event class. The non-volatile fields are only used to decide when to compile: a race costs, at most, compiling later. */
    static final class Slot {
        volatile Compiled current;
        IEventListener[] lastList;
        int seen, compilations;
    }

    /**
     * The constructor of Forge's bus ({@code MinecraftForge.<clinit>}, through BusForgeMixin): the same one vanilla builds with
     * {@code builder.build()}, but an EquiviumEventBus. If anything fails, vanilla's.
     */
    public static IEventBus build(BusBuilder builder) {
        if (FIX.mode() == Mode.OFF || !(builder instanceof BusBuilderImpl impl)) {
            bus = "vanilla (" + (FIX.mode() == Mode.OFF ? "OFF" : "builder " + builder.getClass().getName()) + ")";
            return builder.build();
        }
        try {
            EquiviumEventBus b = new EquiviumEventBus(impl);
            bus = "EquiviumEventBus (bus " + b.busId + ")";
            return b;
        } catch (Throwable t) {
            FIX.recordFailure(t);
            bus = "vanilla (failed: " + t + ")";
            return builder.build();
        }
    }

    /** Once per tick (Equivium): the mode and the negative control, which the tester changes while running. */
    public static void reread() {
        FIX.reread();
        negativeControl = SystemProperties.flag("control.event_bus_direct_dispatch");
    }

    /** ON: the compiled dispatch of this list, or null to go through vanilla. */
    static Dispatcher dispatcher(EquiviumEventBus bus, Event event, IEventListener[] listeners) {
        Slot r = SLOTS.get(event.getClass());
        Compiled c = r.current;
        if (c != null && c.listeners == listeners && c.bus == bus) return c.dispatcher;
        // 0.1.5: the list changed (someone registered or left). The old plan is no longer valid and retains its listeners (the one that left, for example
        // a screen): it is released now, not when the new list gets compiled (which may never happen if the event is rare).
        if (c != null) r.current = null;
        if (r.lastList != listeners) {
            r.lastList = listeners;
            r.seen = 0;
        }
        if (++r.seen < threshold) return null;
        c = prepare(r, bus, listeners);
        return c == null ? null : c.dispatcher;
    }

    /** Builds the plan of the list and, if it is worth it, compiles it. null if the fix failed. */
    private static Compiled prepare(Slot r, EquiviumEventBus bus, IEventListener[] listeners) {
        synchronized (r) {
            Compiled c = r.current;
            if (c != null && c.listeners == listeners && c.bus == bus) return c;
            boolean fingerprintOk = EventBusFingerprint.problem() == null;
            List<Step> plan = DispatchPlan.build(listeners, bus.phases, fingerprintOk);
            Dispatcher d = null;
            if (fingerprintOk && DispatchPlan.callables(plan) >= MIN_CALLABLES && r.compilations < MAX_COMPILATIONS) {
                r.compilations++;
                try {
                    d = DispatchCompiler.compile(plan, bus.errors);
                    COMPILED.increment();
                } catch (Throwable t) {
                    FIX.recordFailure(t);
                    return null;
                }
            }
            c = new Compiled(bus, listeners, plan, d);
            r.current = c;
            return c;
        }
    }

    /**
     * CHECK: dispatches through vanilla (EventBus.post with a dispatcher that records) and compares whom it calls with the plan of the list. Always
     * returns vanilla's result.
     */
    static boolean check(EquiviumEventBus bus, Event event, IEventListener[] listeners) {
        Slot r = SLOTS.get(event.getClass());
        Compiled c = r.current;
        if (c == null || c.listeners != listeners || c.bus != bus) c = prepare(r, bus, listeners);
        if (c == null) return bus.postVanilla(event, IEventListener::invoke);
        boolean control = negativeControl;
        List<Step> called = calledSteps(c.plan, control);
        Recorder g = new Recorder(called, listeners);
        boolean finished = false;
        try {
            boolean canceled = bus.postVanilla(event, g);
            finished = true;
            return canceled;
        } finally {
            if (g.mismatch == null && finished && g.k != called.size())
                g.mismatch = "vanilla called " + g.k + " listeners and the plan has " + called.size();
            if (g.mismatch != null && finished && listChangedMidway(bus, event, listeners, g.seen, control)) {
                CHANGED_LISTS.increment();
                g.mismatch = null;
            }
            CHECKED_POSTS.increment();
            CHECKED_CALLS.add(g.k);
            FIX.comparisons.increment();
            if (g.mismatch != null) {
                String d = event.getClass().getName() + ": " + g.mismatch;
                FIX.mismatch(d);
                if (!control) {
                    UNCONTROLLED_MISMATCHES.increment();
                    if (firstUncontrolled == null) firstUncontrolled = d;
                }
            }
        }
    }

    /** The steps of the plan that are really called; with the negative control, without the last one. */
    private static List<Step> calledSteps(List<Step> plan, boolean control) {
        List<Step> l = new ArrayList<>(plan.size());
        for (Step p : plan) if (p.kind() != Kind.SKIP) l.add(p);
        if (control && !l.isEmpty()) l.remove(l.size() - 1);
        return l;
    }

    /**
     * CHECK reads the list twice (here, for the plan, and inside EventBus.post). If another thread registers or removes a listener between the two,
     * the old plan is compared with the new list and a mismatch shows up that is not the dispatch's fault (2 in 14 runs).
     * ON reads the list only once, like vanilla, and does not have that race. It is only accepted if the current list is a different one and vanilla called
     * exactly, from start to finish, what the plan of that list says; anything else is still a mismatch.
     */
    private static boolean listChangedMidway(EquiviumEventBus bus, Event event, IEventListener[] listeners, List<IEventListener> seenListeners, boolean control) {
        IEventListener[] fresh = event.getListenerList().getListeners(bus.busId);
        if (fresh == listeners) return false;
        List<Step> plan = calledSteps(DispatchPlan.build(fresh, bus.phases, EventBusFingerprint.problem() == null), control);
        if (plan.size() != seenListeners.size()) return false;
        for (int i = 0; i < plan.size(); i++) if (plan.get(i).listener() != seenListeners.get(i)) return false;
        return true;
    }

    /** The CHECK dispatcher: the same as vanilla's ({@code listener.invoke(event)}) and, before that, the comparison with the plan. */
    private static final class Recorder implements IEventBusInvokeDispatcher {
        final List<Step> called;
        final IEventListener[] list;
        final List<IEventListener> seen;
        int k;
        String mismatch;

        Recorder(List<Step> called, IEventListener[] listeners) {
            this.called = called;
            this.list = listeners;
            this.seen = new ArrayList<>(listeners.length);
        }

        @Override
        public void invoke(IEventListener listener, Event event) {
            if (mismatch == null) {
                if (k >= called.size()) mismatch = "vanilla calls one more listener than the plan (call position " + k + ")";
                else {
                    Step p = called.get(k);
                    if (p.listener() != listener || list[p.index()] != listener) mismatch = "position " + p.index() + ": different listener";
                    else if (p.kind() == Kind.ASM && (DispatchPlan.handler(listener) != p.handler() || DispatchPlan.filter(listener) != p.filter()
                            || DispatchPlan.receivesCanceled(listener) != p.receivesCanceled()))
                        mismatch = "position " + p.index() + ": the ASMEventHandler changed";
                }
            }
            k++;
            seen.add(listener);
            listener.invoke(event);
        }
    }

    static Map<String, Object> extra() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bus", bus);
        String h = EventBusFingerprint.problem();
        m.put("fingerprint", h == null ? "eventbus 6.2.33" : h);
        int withDispatch = 0, vanilla = 0, recompiled = 0;
        for (Slot r : SLOTS_BY_NAME.values()) {
            Compiled c = r.current;
            if (c == null) continue;
            if (c.dispatcher != null) withDispatch++;
            else vanilla++;
            recompiled += Math.max(0, r.compilations - 1);
        }
        m.put("compiled_classes", COMPILED.sum());
        m.put("events_with_dispatch", withDispatch);
        m.put("events_via_vanilla", vanilla);
        m.put("recompilations", recompiled);
        m.put("checked_posts", CHECKED_POSTS.sum());
        m.put("checked_calls", CHECKED_CALLS.sum());
        m.put("uncontrolled_mismatches", UNCONTROLLED_MISMATCHES.sum());
        m.put("lists_changed_while_checking", CHANGED_LISTS.sum());
        String p = firstUncontrolled;
        if (p != null) m.put("first_uncontrolled_mismatch", p);
        return m;
    }

    /** For tests only: CHECK mismatches counted without the negative control. */
    static long uncontrolledMismatches() { return UNCONTROLLED_MISMATCHES.sum(); }

    /** For tests only. */
    static long changedLists() { return CHANGED_LISTS.sum(); }

    /** For tests only. */
    static void setThresholdForTests(int u) { threshold = u; }

    /** For tests only: how many dispatch classes have been compiled since the JVM started. */
    static long compiled() { return COMPILED.sum(); }

    /** For tests only. */
    static void negativeControlForTests(boolean v) { negativeControl = v; }
}
