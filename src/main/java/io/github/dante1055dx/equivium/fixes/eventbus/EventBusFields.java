package io.github.dante1055dx.equivium.fixes.eventbus;

import net.minecraftforge.eventbus.EventBus;
import net.minecraftforge.eventbus.api.IEventExceptionHandler;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;

/**
 * The private fields of {@link EventBus} that the dispatch uses (eventbus 6.2.33; the module is open, so they can be read). All of them are
 * {@code final} except {@code shutdown}, which is {@code volatile} and is read on every post like in vanilla.
 */
record EventBusFields(int busId, boolean phases, boolean checkTypes, Class<?> baseType, IEventExceptionHandler errors) {
    private static final VarHandle BUS_ID, PHASES, CHECK_TYPES, BASE_TYPE, ERRORS, SHUTDOWN;

    static {
        try {
            MethodHandles.Lookup l = MethodHandles.privateLookupIn(EventBus.class, MethodHandles.lookup());
            BUS_ID = l.findVarHandle(EventBus.class, "busID", int.class);
            PHASES = l.findVarHandle(EventBus.class, "trackPhases", boolean.class);
            CHECK_TYPES = l.findVarHandle(EventBus.class, "checkTypesOnDispatch", boolean.class);
            BASE_TYPE = l.findVarHandle(EventBus.class, "baseType", Class.class);
            ERRORS = l.findVarHandle(EventBus.class, "exceptionHandler", IEventExceptionHandler.class);
            SHUTDOWN = l.findVarHandle(EventBus.class, "shutdown", boolean.class);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    static EventBusFields of(EventBus b) {
        return new EventBusFields((int) BUS_ID.get(b), (boolean) PHASES.get(b), (boolean) CHECK_TYPES.get(b), (Class<?>) BASE_TYPE.get(b),
                (IEventExceptionHandler) ERRORS.get(b));
    }

    static boolean shutdown(EventBus b) { return (boolean) SHUTDOWN.getVolatile(b); }
}
