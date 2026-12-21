package io.github.dante1055dx.equivium.fixes;

/**
 * The {@code -Dequivium.*} system properties. Equivium grew out of Cadence: when a property is missing, the {@code -Dcadence.*} one with the
 * same name is used, and then the name it had before ({@link LegacyNames#property}). A blank value counts as missing.
 */
public final class SystemProperties {
    private SystemProperties() {}

    public static String get(String name) {
        String v = read(name);
        if (v != null) return v;
        String old = LegacyNames.property(name);
        return old != null ? read(old) : null;
    }

    private static String read(String name) {
        String v = System.getProperty("equivium." + name);
        if (v == null || v.isBlank()) v = System.getProperty("cadence." + name);
        return v == null || v.isBlank() ? null : v;
    }

    public static boolean flag(String name) { return Boolean.parseBoolean(get(name)); }

    public static long number(String name, long defaultValue) {
        try {
            String v = get(name);
            return v == null ? defaultValue : Long.decode(v);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
