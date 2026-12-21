package io.github.dante1055dx.equivium.fixes.eventbus;

import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import net.minecraftforge.eventbus.BusBuilderImpl;
import net.minecraftforge.eventbus.EventBus;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.IEventListener;

/**
 * Forge's bus ({@code MinecraftForge.EVENT_BUS}) with the dispatch of {@link DirectDispatch}. It is an {@link EventBus} (code that casts it to
 * EventBus or reads its fields keeps working) built with the same builder; only {@link #post(Event)} changes. With the fix OFF (switched
 * while running), with a different fingerprint, or with no compiled dispatch for the list at that moment, {@code post} is vanilla's.
 */
public final class EquiviumEventBus extends EventBus {
    final int busId;
    final boolean phases, checkTypes;
    final Class<?> baseType;
    final net.minecraftforge.eventbus.api.IEventExceptionHandler errors;

    public EquiviumEventBus(BusBuilderImpl builder) {
        super(builder);
        EventBusFields c = EventBusFields.of(this);
        busId = c.busId();
        phases = c.phases();
        checkTypes = c.checkTypes();
        baseType = c.baseType();
        errors = c.errors();
    }

    /**
     * Vanilla (6.2.33): if shut down, false; if it checks types and the event is not of the base type, exception; takes the event's listener list
     * for this bus and iterates it; returns {@code isCanceled()}. Here: the same, with the list iterated through its compiled dispatch.
     */
    @Override
    public boolean post(Event event) {
        Mode mode = DirectDispatch.FIX.mode();
        if (mode == Mode.OFF || EventBusFields.shutdown(this) || checkTypes && !baseType.isInstance(event)) return super.post(event);
        IEventListener[] listeners = event.getListenerList().getListeners(busId);
        if (mode == Mode.CHECK) return DirectDispatch.check(this, event, listeners);
        Dispatcher d = DirectDispatch.dispatcher(this, event, listeners);
        if (d == null) return super.post(event);
        d.dispatch(event, this, listeners);
        return event.isCanceled();
    }

    /** For CHECK: vanilla's post with our own dispatcher. */
    boolean postVanilla(Event event, net.minecraftforge.eventbus.api.IEventBusInvokeDispatcher dispatcher) {
        return super.post(event, dispatcher);
    }
}
