package io.github.dante1055dx.equivium.fixes.eventbus;

import io.github.dante1055dx.equivium.fixes.Fixes;
import net.minecraftforge.eventbus.BusBuilderImpl;
import net.minecraftforge.eventbus.api.BusBuilder;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.GenericEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.eventbus.api.IEventExceptionHandler;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * event_bus_direct_dispatch against the game's real eventbus (6.2.33, first on the test classpath; build.gradle): the same script on a vanilla bus
 * and on an EquiviumEventBus must leave the same journal (whom it calls, in what order, with what phase and canceled state, what post
 * returns, what exception comes out and with what index the error handler sees it). And the EquiviumEventBus must have used compiled dispatches.
 */
class DirectDispatchTest {
    /** The journal of the script in progress (static listeners and lambdas have no instance of their own). */
    static final ThreadLocal<List<String>> JOURNAL = new ThreadLocal<>();

    static void record(String s) { JOURNAL.get().add(s); }

    public static class EventA extends Event {
        public final int n;
        public EventA(int n) { this.n = n; }
        public EventA() { this(0); }
    }

    public static class ChildEvent extends EventA {
        public ChildEvent(int n) { super(n); }
        public ChildEvent() { this(0); }
    }

    @Cancelable
    public static class EventC extends Event {
        public final int n;
        public EventC(int n) { this.n = n; }
        public EventC() { this(0); }
    }

    public static class EventG<T> extends GenericEvent<T> {
        public EventG(Class<T> t) { super(t); }
        public EventG() { super(); }
    }

    /**
     * The race seen on 2026-12-16, provoked: just before the second read of the list, someone registers.
     */
    public static class RaceEvent extends Event {
        Runnable onSecondListRequest;
        private int requests;
        public RaceEvent() {}

        @Override
        public net.minecraftforge.eventbus.ListenerList getListenerList() {
            if (++requests == 2 && onSecondListRequest != null) onSecondListRequest.run();
            return super.getListenerList();
        }
    }

    /** Instance listeners: eventbus wraps the methods in ASMEventHandler. */
    public static class Listeners {
        final String name;
        final IEventBus bus;

        public Listeners(String name, IEventBus bus) {
            this.name = name;
            this.bus = bus;
        }

        private void log(String who, Event e, int n) { record(name + "." + who + " n=" + n + " phase=" + e.getPhase()); }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void a1(EventA e) { log("a1", e, e.n); }

        @SubscribeEvent
        public void a2(EventA e) {
            log("a2", e, e.n);
            if (e.n == 5) record("  reentry -> " + bus.post(new EventC(101)));
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void a3(EventA e) {
            log("a3", e, e.n);
            if (e.n == 7) throw new IllegalStateException(name + ".a3 throws with n=7");
        }

        @SubscribeEvent(priority = EventPriority.HIGH)
        public void c1(EventC e) {
            log("c1", e, e.n);
            if (e.n % 2 == 1) e.setCanceled(true);
        }

        @SubscribeEvent
        public void c2(EventC e) { log("c2 canceled=" + e.isCanceled(), e, e.n); }

        @SubscribeEvent(priority = EventPriority.LOW, receiveCanceled = true)
        public void c3(EventC e) {
            log("c3 canceled=" + e.isCanceled(), e, e.n);
            if (e.n == 3) e.setCanceled(false);
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void c4(EventC e) { log("c4 canceled=" + e.isCanceled(), e, e.n); }

        @SubscribeEvent
        public void g1(EventG<String> e) { log("g1 " + e.getGenericType(), e, 0); }

        @SubscribeEvent(priority = EventPriority.HIGH)
        public void g2(EventG<Integer> e) { log("g2 " + e.getGenericType(), e, 0); }

        @SubscribeEvent(priority = EventPriority.LOW)
        public void g3(EventG<?> e) { log("g3 " + e.getGenericType(), e, 0); }

        @SubscribeEvent
        public void h1(ChildEvent e) { log("h1", e, e.n); }

        @Override
        public String toString() { return name; }
    }

    public static class StaticListeners {
        @SubscribeEvent(priority = EventPriority.HIGH)
        public static void s1(EventA e) { record("s1 n=" + e.n + " phase=" + e.getPhase()); }

        @SubscribeEvent(priority = EventPriority.LOW, receiveCanceled = true)
        public static void s2(EventC e) { record("s2 n=" + e.n + " canceled=" + e.isCanceled()); }
    }

    /** The error handler records index and message (not the listener: in each bus it is a different object). */
    static IEventExceptionHandler errors() {
        return (bus, event, list, index, t) -> record("handler: index " + index + " of " + list.length + ": " + t.getMessage());
    }

    static void post(IEventBus bus, Event e, String what) {
        try {
            record("post " + what + " -> " + bus.post(e));
        } catch (RuntimeException x) {
            record("post " + what + " threw " + x.getClass().getSimpleName() + ": " + x.getMessage());
        }
    }

    /** The script: registrations, posts, canceled events, generics, inheritance, error, reentry, removals, another registration, shutdown and restart. */
    static List<String> script(Function<BusBuilder, IEventBus> build, boolean phases, int rounds) {
        List<String> d = new ArrayList<>();
        JOURNAL.set(d);
        IEventBus bus = build.apply(BusBuilder.builder().setExceptionHandler(errors()).setTrackPhases(phases));
        Listeners one = new Listeners("one", bus);
        bus.register(one);
        bus.register(StaticListeners.class);
        bus.addListener(EventPriority.HIGH, false, EventA.class, e -> record("l1 n=" + e.n + " phase=" + e.getPhase()));
        bus.addListener(EventPriority.LOW, true, EventC.class, e -> record("l2 n=" + e.n + " canceled=" + e.isCanceled()));
        bus.addListener(EventPriority.NORMAL, false, EventC.class, e -> record("l3 n=" + e.n));
        bus.<EventG<String>, String>addGenericListener(String.class, EventPriority.NORMAL, false, castG(), e -> record("lg " + e.getGenericType()));
        for (int v = 0; v < rounds; v++) {
            record("round " + v);
            for (int n = 0; n < 10; n++) post(bus, new EventA(n), "A" + n);
            for (int n = 0; n < 6; n++) post(bus, new EventC(n), "C" + n);
            post(bus, new EventG<>(String.class), "G<String>");
            post(bus, new EventG<>(Integer.class), "G<Integer>");
            post(bus, new EventG<>(Long.class), "G<Long>");
            for (int n = 0; n < 3; n++) post(bus, new ChildEvent(n), "Child" + n);
        }
        bus.unregister(one);
        record("removal of one");
        for (int v = 0; v < rounds; v++) {
            post(bus, new EventA(1), "A1 without one");
            post(bus, new EventC(1), "C1 without one");
        }
        Listeners two = new Listeners("two", bus);
        bus.register(two);
        record("registration of two");
        for (int v = 0; v < rounds; v++) {
            post(bus, new EventA(7), "A7 with two");
            post(bus, new EventC(3), "C3 with two");
        }
        bus.shutdown();
        post(bus, new EventA(2), "A2 shut down");
        bus.start();
        post(bus, new EventA(2), "A2 started");
        JOURNAL.remove();
        return d;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    static Class<EventG<String>> castG() { return (Class) EventG.class; }

    static IEventBus vanilla(BusBuilder b) { return b.build(); }

    static IEventBus equivium(BusBuilder b) { return new EquiviumEventBus((BusBuilderImpl) b); }

    @BeforeEach
    void setUp() {
        System.setProperty("equivium.fix.event_bus_direct_dispatch", "on");
        System.clearProperty("equivium.control.event_bus_direct_dispatch");
        DirectDispatch.reread();
        DirectDispatch.setThresholdForTests(1);
    }

    @AfterEach
    void tearDown() {
        System.clearProperty("equivium.fix.event_bus_direct_dispatch");
        System.clearProperty("equivium.control.event_bus_direct_dispatch");
        DirectDispatch.reread();
        DirectDispatch.setThresholdForTests(64);
    }

    @Test
    void fingerprintOf6233() throws Exception {
        String text = EventBusFingerprint.normalized();
        Path p = Path.of(System.getProperty("equivium.root", "build/tmp"), "eventbus_fingerprint.txt");
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
        String h = EventBusFingerprint.sha256(text);
        System.out.println("eventbus fingerprint: " + h + " (text in " + p + ")");
        assertEquals(EventBusFingerprint.KNOWN, h, "the eventbus 6.2.33 fingerprint changed: review the text and the plan before touching KNOWN");
        EventBusFingerprint.forget();
        assertNull(EventBusFingerprint.problem());
    }

    @Test
    void onMatchesVanillaWithPhases() throws Exception {
        long before = DirectDispatch.compiled();
        List<String> v = script(DirectDispatchTest::vanilla, true, 2);
        List<String> c = script(DirectDispatchTest::equivium, true, 2);
        Path p = Path.of(System.getProperty("equivium.root", "build/tmp"), "script_journal_vanilla.txt");
        Files.createDirectories(p.getParent());
        Files.write(p, v);
        assertEquals(v, c);
        assertNull(DirectDispatch.FIX.failure());
        assertTrue(DirectDispatch.compiled() > before, "the EquiviumEventBus did not compile any dispatch");
        assertTrue(v.stream().anyMatch(s -> s.startsWith("handler: index")), "the script has to go through the error handler");
        assertTrue(v.stream().anyMatch(s -> s.contains("reentry")), "the script has to reenter");
    }

    /** 30 instances of Listeners (4 EventA methods each) and 30 lambdas in the same list: several chunks of 24; the error falls in the middle. */
    static List<String> manyListenersScript(Function<BusBuilder, IEventBus> build) {
        List<String> d = new ArrayList<>();
        JOURNAL.set(d);
        IEventBus bus = build.apply(BusBuilder.builder().setExceptionHandler(errors()));
        for (int i = 0; i < 30; i++) {
            bus.register(new Listeners("o" + i, bus));
            int k = i;
            bus.addListener(EventPriority.values()[i % 5], i % 2 == 0, EventA.class, e -> record("lambda" + k + " n=" + e.n + " phase=" + e.getPhase()));
            bus.addListener(EventPriority.values()[i % 5], i % 3 == 0, EventC.class, e -> record("lambdaC" + k + " canceled=" + e.isCanceled()));
        }
        for (int v = 0; v < 3; v++) {
            for (int n = 0; n < 9; n++) post(bus, new EventA(n), "A" + n);
            for (int n = 0; n < 4; n++) post(bus, new EventC(n), "C" + n);
        }
        JOURNAL.remove();
        return d;
    }

    @Test
    void onWithManyListenersInSeveralChunks() throws Exception {
        long before = DirectDispatch.compiled();
        List<String> v = manyListenersScript(DirectDispatchTest::vanilla);
        List<String> c = manyListenersScript(DirectDispatchTest::equivium);
        Path p = Path.of(System.getProperty("equivium.root", "build/tmp"), "many_listeners_journal_vanilla.txt");
        Files.createDirectories(p.getParent());
        Files.write(p, v);
        assertEquals(v, c);
        assertTrue(DirectDispatch.compiled() > before);
        assertTrue(v.size() > 3000, "the many-listeners script came out too short: " + v.size());
    }

    @Test
    void onMatchesVanillaWithoutPhases() {
        long before = DirectDispatch.compiled();
        List<String> v = script(DirectDispatchTest::vanilla, false, 2);
        List<String> c = script(DirectDispatchTest::equivium, false, 2);
        assertEquals(v, c);
        assertTrue(DirectDispatch.compiled() > before);
    }

    /** With threshold 3 every list goes first through vanilla and then through the compiled dispatch, within the same script. */
    @Test
    void onWithThresholdMixesVanillaAndCompiled() {
        DirectDispatch.setThresholdForTests(3);
        long before = DirectDispatch.compiled();
        List<String> v = script(DirectDispatchTest::vanilla, true, 4);
        List<String> c = script(DirectDispatchTest::equivium, true, 4);
        assertEquals(v, c);
        assertTrue(DirectDispatch.compiled() > before);
    }

    @Test
    void checkHasNoMismatchesAndNegativeControlSeesThem() {
        System.setProperty("equivium.fix.event_bus_direct_dispatch", "check");
        DirectDispatch.reread();
        long checks = DirectDispatch.FIX.comparisons.sum(), mismatches = DirectDispatch.FIX.mismatches.sum();
        long uncontrolled = DirectDispatch.uncontrolledMismatches();
        List<String> v = script(DirectDispatchTest::vanilla, true, 2);
        List<String> c = script(DirectDispatchTest::equivium, true, 2);
        assertEquals(v, c);
        assertTrue(DirectDispatch.FIX.comparisons.sum() > checks);
        assertEquals(mismatches, DirectDispatch.FIX.mismatches.sum(), "CHECK found mismatches without the negative control");
        assertEquals(uncontrolled, DirectDispatch.uncontrolledMismatches());

        System.setProperty("equivium.control.event_bus_direct_dispatch", "true");
        DirectDispatch.reread();
        List<String> c2 = script(DirectDispatchTest::equivium, true, 1);
        List<String> v2 = script(DirectDispatchTest::vanilla, true, 1);
        assertEquals(v2, c2, "CHECK always returns vanilla's result, also with the negative control");
        assertTrue(DirectDispatch.FIX.mismatches.sum() > mismatches, "the negative control has to produce mismatches");
        // 0.1.5: those of the negative control do not count as real mismatches (466 of them fell into the next phase).
        assertEquals(uncontrolled, DirectDispatch.uncontrolledMismatches(), "the negative control's mismatches do not go to uncontrolled_mismatches");
        assertTrue(DirectDispatch.extra().containsKey("uncontrolled_mismatches"));
    }

    @Test
    void checkDoesNotCountListChangedMidwayAsMismatch() {
        System.setProperty("equivium.fix.event_bus_direct_dispatch", "check");
        DirectDispatch.reread();
        List<String> d = new ArrayList<>();
        JOURNAL.set(d);
        IEventBus bus = equivium(BusBuilder.builder().setExceptionHandler(errors()));
        bus.addListener(EventPriority.NORMAL, false, RaceEvent.class, e -> record("first"));
        bus.addListener(EventPriority.LOWEST, false, RaceEvent.class, e -> record("last"));
        long mismatches = DirectDispatch.FIX.mismatches.sum(), changed = DirectDispatch.changedLists();
        RaceEvent e = new RaceEvent();
        e.onSecondListRequest = () -> bus.addListener(EventPriority.NORMAL, false, RaceEvent.class, x -> record("new"));
        bus.post(e);
        assertEquals(List.of("first", "new", "last"), d, "vanilla uses the list from its own read");
        assertEquals(mismatches, DirectDispatch.FIX.mismatches.sum(), "the list changed between the two reads: it is not a dispatch mismatch");
        assertEquals(changed + 1, DirectDispatch.changedLists());

        // With the negative control, the same race is still counted: the explanation must not hide a wrong plan.
        System.setProperty("equivium.control.event_bus_direct_dispatch", "true");
        DirectDispatch.reread();
        RaceEvent e2 = new RaceEvent();
        e2.onSecondListRequest = () -> bus.addListener(EventPriority.NORMAL, false, RaceEvent.class, x -> record("other"));
        bus.post(e2);
        assertEquals(mismatches + 1, DirectDispatch.FIX.mismatches.sum());
        assertEquals(changed + 1, DirectDispatch.changedLists());
        JOURNAL.remove();
    }

    /** ON reads the list only once, like vanilla: whoever registers during the post enters in the next one. */
    @Test
    void onWithListChangedDuringPost() {
        for (Function<BusBuilder, IEventBus> build : List.<Function<BusBuilder, IEventBus>>of(DirectDispatchTest::vanilla, DirectDispatchTest::equivium)) {
            List<String> d = new ArrayList<>();
            JOURNAL.set(d);
            IEventBus bus = build.apply(BusBuilder.builder().setExceptionHandler(errors()));
            boolean[] done = {false};
            bus.addListener(EventPriority.HIGH, false, RaceEvent.class, e -> {
                record("first");
                if (!done[0]) bus.addListener(EventPriority.NORMAL, false, RaceEvent.class, x -> record("new"));
                done[0] = true;
            });
            bus.addListener(EventPriority.LOWEST, false, RaceEvent.class, e -> record("last"));
            bus.post(new RaceEvent());
            bus.post(new RaceEvent());
            assertEquals(List.of("first", "last", "first", "new", "last"), d);
        }
        JOURNAL.remove();
    }

    @Test
    void hotSwitchedOffIsVanilla() {
        System.setProperty("equivium.fix.event_bus_direct_dispatch", "off");
        DirectDispatch.reread();
        long before = DirectDispatch.compiled();
        List<String> v = script(DirectDispatchTest::vanilla, true, 1);
        List<String> c = script(DirectDispatchTest::equivium, true, 1);
        assertEquals(v, c);
        assertEquals(before, DirectDispatch.compiled());
        assertEquals(Fixes.Mode.OFF, DirectDispatch.FIX.mode());
    }
}
