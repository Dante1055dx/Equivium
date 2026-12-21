package io.github.dante1055dx.equivium.fixes;

import java.util.function.Consumer;

/**
 * Does a class change (override) a public method of its base? It is checked by reflection on the already loaded class, that is, with the mixins of
 * all mods applied, and cached once per class ({@link ClassValue}). On any error it answers yes: the caller then takes the long path, which is
 * vanilla's. No game classes: it is tested with made-up classes.
 */
public final class OverrideClassifier {
    private final Class<?> base;
    private final String method;
    private final Class<?>[] parameters;
    private final Consumer<Class<?>> onOverride;
    private final ClassValue<Boolean> perClass = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            boolean overridden = overrides(type, base, method, parameters);
            if (overridden) onOverride.accept(type);
            return overridden;
        }
    };

    /** @param onOverride notified once for each class that does change it (for the summary). */
    public OverrideClassifier(Class<?> base, String method, Consumer<Class<?>> onOverride, Class<?>... parameters) {
        this.base = base;
        this.method = method;
        this.parameters = parameters.clone();
        this.onOverride = onOverride;
    }

    public boolean overrides(Class<?> type) { return perClass.get(type); }

    static boolean overrides(Class<?> type, Class<?> base, String method, Class<?>... parameters) {
        try {
            return type.getMethod(method, parameters).getDeclaringClass() != base;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return true;
        }
    }
}
