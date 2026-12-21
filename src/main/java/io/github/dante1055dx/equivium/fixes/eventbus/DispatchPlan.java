package io.github.dante1055dx.equivium.fixes.eventbus;

import net.minecraftforge.eventbus.ASMEventHandler;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventListener;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

/**
 * What vanilla's loop does with each position of a listener list (eventbus 6.2.33, EventBus.post and ASMEventHandler.invoke, read
 * with javap on 2026-12-04):
 * <ul>
 *   <li>A priority marker ({@code getClass() == EventPriority.class}) with the bus not tracking phases: skipped.</li>
 *   <li>An {@code ASMEventHandler} (the exact class, not subclasses): if the event is canceled and the method does not receive canceled events, nothing; if it
 *   has a generic filter and the generic type of the event is not that one (same identity), nothing; otherwise, {@code handler.invoke(event)}. The three
 *   fields are {@code final} and are read when the plan is built.</li>
 *   <li>Any other listener (markers with phases, the lambdas of addListener, named wrappers): {@code listener.invoke(event)}.</li>
 * </ul>
 * The same plan is used by the compiler (ON) and by CHECK, which compares it with what vanilla really calls.
 */
public final class DispatchPlan {
    public enum Kind { SKIP, CALL, ASM }

    /** A position in the list. In ASM: handler, receivesCanceled and filter are the fields of the ASMEventHandler. */
    public record Step(int index, Kind kind, IEventListener listener, IEventListener handler, boolean receivesCanceled, Type filter) {}

    private static final VarHandle HANDLER, SUBSCRIPTION, FILTER;

    static {
        try {
            MethodHandles.Lookup l = MethodHandles.privateLookupIn(ASMEventHandler.class, MethodHandles.lookup());
            HANDLER = l.findVarHandle(ASMEventHandler.class, "handler", IEventListener.class);
            SUBSCRIPTION = l.findVarHandle(ASMEventHandler.class, "subInfo", SubscribeEvent.class);
            FILTER = l.findVarHandle(ASMEventHandler.class, "filter", Type.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private DispatchPlan() {}

    /** The steps of the list, one per position, in order. {@code withAsm}: false if the fingerprint of ASMEventHandler is not the known one. */
    public static List<Step> build(IEventListener[] listeners, boolean phases, boolean withAsm) {
        List<Step> steps = new ArrayList<>(listeners.length);
        for (int i = 0; i < listeners.length; i++) {
            IEventListener o = listeners[i];
            Class<?> c = o.getClass();
            if (!phases && c == EventPriority.class) steps.add(new Step(i, Kind.SKIP, o, null, false, null));
            else if (withAsm && c == ASMEventHandler.class) steps.add(new Step(i, Kind.ASM, o, handler(o), receivesCanceled(o), filter(o)));
            else steps.add(new Step(i, Kind.CALL, o, null, false, null));
        }
        return steps;
    }

    public static IEventListener handler(IEventListener asm) { return (IEventListener) HANDLER.get((ASMEventHandler) asm); }

    public static boolean receivesCanceled(IEventListener asm) { return ((SubscribeEvent) SUBSCRIPTION.get((ASMEventHandler) asm)).receiveCanceled(); }

    public static Type filter(IEventListener asm) { return (Type) FILTER.get((ASMEventHandler) asm); }

    /** Listeners that are really called (without the skipped markers): what decides whether compiling is worth it. */
    public static int callables(List<Step> steps) {
        int n = 0;
        for (Step p : steps) if (p.kind() != Kind.SKIP) n++;
        return n;
    }
}
