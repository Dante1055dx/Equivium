package io.github.dante1055dx.equivium.fixes;

import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * {@code config/equivium-common.toml}: the mode of each fix is set there, without touching the Java arguments. Precedence:
 * {@code -Dequivium.fix.<name>} (used by the benchmark and the tester), this file and the default. It is read BEFORE the first fix is created (the
 * first time {@link Fixes} asks, from the mixin plugin: with OFF at startup the mixin is not even applied), so it cannot use ForgeConfigSpec
 * (Forge loads its configs later) nor game classes: it reads and writes only the part of TOML this file uses (a {@code [fixes]} table with
 * {@code name = "value"} lines and comments). If the file does not exist or a fix is missing (a new one from another version),
 * {@link #complete} writes it with what was read and, for what is missing, {@code "default"}; it never writes what comes from {@code -D}.
 * <p>
 * {@code "default"} follows the default of the running version: if a new version changes it (e.g. a fix that starts in CHECK and moves to ON),
 * the file follows it. A file that stored the explicit mode would freeze every fix at the value it had when the file was created.
 * <p>
 * Files written before 0.1.0-alpha.1 used Spanish names (the {@code [arreglos]} table, the old fix names and the values activo, comprobar,
 * apagado and fábrica). They are read as they are and rewritten with the current names, keeping every value ({@link LegacyNames}).
 */
public final class FixConfig {
    public static final String FILE_NAME = "equivium-common.toml";
    /** The value that follows each version's default (written in English); «fábrica», «fabrica» and «defecto» are understood too. */
    public static final String DEFAULT = "default";
    /** The table the file uses. */
    public static final String TABLE = "fixes";
    private static final int WIDTH = 120;
    private static final List<String> WARNINGS = new CopyOnWriteArrayList<>();
    private static final Path PATH = path();
    private static volatile Map<String, String> values = read(withCadenceFallback(PATH), WARNINGS);

    private FixConfig() {}

    /** Where the file is: {@code -Dequivium.config=<path>} (or «none»), or the game's config folder; null outside the game (tests). */
    static Path path() {
        String p = SystemProperties.get("config");
        if (p != null && !p.isBlank()) {
            String v = p.strip();
            return "none".equalsIgnoreCase(v) || "ninguno".equalsIgnoreCase(v) ? null : Path.of(v);
        }
        try {
            Path dir = net.minecraftforge.fml.loading.FMLPaths.CONFIGDIR.get();
            return dir == null ? null : dir.resolve(FILE_NAME);
        } catch (LinkageError | RuntimeException e) {
            return null;
        }
    }

    /** The first time, the values of Cadence's file, which is left as it is; afterwards, always Equivium's own. */
    static Path withCadenceFallback(Path own) {
        if (own == null || Files.isRegularFile(own)) return own;
        Path cadence = own.resolveSibling("cadence-common.toml");
        return Files.isRegularFile(cadence) ? cadence : own;
    }

    /** The values in the file (name → text, without quotes); empty if it does not exist or could not be read (a warning says so). */
    static Map<String, String> read(Path file, List<String> warnings) {
        if (file == null || !Files.isRegularFile(file)) return Map.of();
        try {
            return parse(Files.readAllLines(file, StandardCharsets.UTF_8), warnings);
        } catch (IOException | RuntimeException e) {
            warnings.add("could not read " + file + " (" + e + "): every fix keeps its default");
            return Map.of();
        }
    }

    /** The keys of the {@code [fixes]} table (or of the legacy {@code [arreglos]} one, or before any table), lower case, with unquoted values. */
    static Map<String, String> parse(List<String> lines, List<String> warnings) {
        Map<String, String> v = new LinkedHashMap<>();
        Set<String> otherTables = new LinkedHashSet<>();
        String table = "";
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (i == 0 && l.startsWith("\uFEFF")) l = l.substring(1);
            l = withoutComment(l).strip();
            if (l.isEmpty()) continue;
            if (l.startsWith("[")) {
                if (!l.endsWith("]")) {
                    warnings.add("line " + (i + 1) + " of " + FILE_NAME + " is not understood: ignored");
                    continue;
                }
                table = tableName(l);
                continue;
            }
            int equals = l.indexOf('=');
            if (equals <= 0) {
                warnings.add("line " + (i + 1) + " of " + FILE_NAME + " is not understood: ignored");
                continue;
            }
            if (!table.isEmpty() && !isOwnTable(table)) {
                otherTables.add(table);
                continue;
            }
            String key = unquoted(l.substring(0, equals).strip()).toLowerCase(Locale.ROOT);
            if (v.put(key, unquoted(l.substring(equals + 1).strip())) != null) {
                warnings.add(key + " appears more than once in " + FILE_NAME + ": the last one wins");
            }
        }
        for (String t : otherTables) warnings.add("table [" + t + "] in " + FILE_NAME + " is not Equivium's: ignored");
        return v;
    }

    private static String tableName(String line) { return line.replace("[", "").replace("]", "").strip(); }

    private static boolean isOwnTable(String table) { return table.equals(TABLE) || table.equals(LegacyNames.CONFIG_TABLE); }

    /** The line without its comment: the first {@code #} outside quotes. */
    static String withoutComment(String l) {
        char quote = 0;
        for (int i = 0; i < l.length(); i++) {
            char c = l.charAt(i);
            if (quote != 0) {
                if (c == quote) quote = 0;
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '#') {
                return l.substring(0, i);
            }
        }
        return l;
    }

    static String unquoted(String s) {
        if (s.length() >= 2 && (s.charAt(0) == '"' || s.charAt(0) == '\'') && s.charAt(s.length() - 1) == s.charAt(0)) {
            return s.substring(1, s.length() - 1).strip();
        }
        return s;
    }

    /** True if the value asks for this version's default ({@link #DEFAULT} and its legacy Spanish forms). */
    static boolean isDefault(String v) {
        String s = v == null ? "" : v.strip().toLowerCase(Locale.ROOT);
        return s.equals(DEFAULT) || s.equals("fábrica") || s.equals("fabrica") || s.equals("defecto");
    }

    /**
     * The mode the file gives a fix, or null if it says nothing, asks for the default ({@link #DEFAULT}) or says something that is not
     * understood (which leaves a warning).
     */
    static Mode mode(String name, String legacyName) {
        String v = value(values, name, legacyName, WARNINGS);
        if (v == null || isDefault(v)) return null;
        Mode m = Fixes.modeOf(v);
        if (m == null) WARNINGS.add(name + " = \"" + v + "\" in " + FILE_NAME + " is not understood (default, on, check or off): the default stays");
        return m;
    }

    /**
     * The value of a fix: the one under its current name or, if missing, under its legacy name (Cadence and the versions with Spanish names).
     * A blank value counts as missing: {@code "default"} is the explicit way to ask for the default. With both present and different, the current
     * name wins, and a warning says so (if a list is given).
     */
    static String value(Map<String, String> read, String name, String legacyName, List<String> warnings) {
        String current = present(read.get(name)), legacy = legacyName == null ? null : present(read.get(legacyName));
        if (current != null && legacy != null && !normalize(current).equals(normalize(legacy)) && warnings != null) {
            warnings.add(name + " and its old name " + legacyName + " are both in " + FILE_NAME + " with different values: " + name + " = \"" + current
                    + "\" wins");
        }
        return current != null ? current : legacy;
    }

    private static String present(String v) { return v == null || v.isBlank() ? null : v; }

    /** The value as written when migrating: the mode in English if understood, {@code default} if it asks for the default, otherwise as it is. */
    static String normalize(String v) {
        if (isDefault(v)) return DEFAULT;
        Mode m = Fixes.modeOf(v);
        return m != null ? Fixes.label(m) : v;
    }

    /** What had to be reported while reading (values or lines not understood, unknown keys); the game log writes it. */
    public static List<String> warnings() { return List.copyOf(WARNINGS); }

    /**
     * After the fixes are created: if the file does not exist, lacks a fix or still uses legacy names, it is written. Returns what happened, for the
     * log. A key that is no fix of this version leaves a warning (and is not kept if the file has to be rewritten).
     */
    public static String complete(Collection<Fix> fixes) {
        return complete(PATH, fixes, values, WARNINGS);
    }

    static synchronized String complete(Path file, Collection<Fix> fixes, Map<String, String> read, List<String> warnings) {
        if (file == null) return "no file (outside the game)";
        Set<String> names = new LinkedHashSet<>(), legacyNames = new LinkedHashSet<>();
        for (Fix f : fixes) {
            names.add(f.name);
            if (f.legacyName != null) legacyNames.add(f.legacyName);
        }
        List<String> missing = new ArrayList<>(), migrated = new ArrayList<>();
        for (Fix f : fixes) {
            if (present(read.get(f.name)) != null) continue;
            if (f.legacyName != null && present(read.get(f.legacyName)) != null) migrated.add(f.legacyName + " -> " + f.name);
            else missing.add(f.name);
        }
        boolean legacyKeys = false;
        for (String k : read.keySet()) legacyKeys |= legacyNames.contains(k);
        boolean exists = Files.isRegularFile(file);
        boolean rewrite = !exists || !missing.isEmpty() || legacyKeys || usesLegacyTable(file);
        for (String key : read.keySet()) {
            if (!names.contains(key) && !legacyNames.contains(key)) {
                warnings.add(key + " in " + FILE_NAME + " is not a fix of this version: it does nothing"
                        + (exists && rewrite ? " (removed when the file is rewritten)" : ""));
            }
        }
        if (!rewrite) return file + ": " + read.size() + " values read";
        try {
            write(file, render(fixes, read));
        } catch (IOException | RuntimeException e) {
            warnings.add("could not write " + file + " (" + e + ")");
            return file + ": could not write";
        }
        String migration = migrated.isEmpty() ? "" : "; old names migrated with their values: " + String.join(", ", migrated);
        if (exists && missing.isEmpty()) return file + ": rewritten with the current names" + migration;
        return exists ? file + ": added " + String.join(", ", missing) + " (default)" + migration + "; the rest unchanged"
                : read.isEmpty() ? file + ": created with the defaults"
                : file + ": created with " + read.size() + " values carried over from cadence-common.toml";
    }

    /** True if the file still has the legacy {@code [arreglos]} table header. */
    static boolean usesLegacyTable(Path file) {
        try {
            for (String l : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String s = withoutComment(l).strip();
                if (s.startsWith("[") && s.endsWith("]") && tableName(s).equals(LegacyNames.CONFIG_TABLE)) return true;
            }
        } catch (IOException | RuntimeException e) {
            return false;
        }
        return false;
    }

    /** The whole file: header, and for each fix its description, its default and the value read (or {@link #DEFAULT} if missing). */
    static String render(Collection<Fix> fixes, Map<String, String> read) {
        StringBuilder s = new StringBuilder();
        for (String l : new String[] {
                "Equivium: the mode of each fix. Values:",
                "  \"default\" the default of this version (shown as Default under each fix); if a new version",
                "            changes it, the file follows. This is what a new file contains;",
                "  \"on\"      the fix works;",
                "  \"check\"   computes both the vanilla path and the fix, counts the differences and",
                "            ALWAYS uses the vanilla result (for testing);",
                "  \"off\"     plain vanilla; with \"off\" at startup, the fix's mixins are not even applied.",
                "Changes take effect after restarting the game. A Java argument",
                "-Dequivium.fix.<name>=... overrides this file.",
                "A value that is not understood keeps the default and is reported in latest.log.",
                "If a fix is missing (a new one from another version), Equivium adds it with \"default\"",
                "and leaves the rest unchanged."}) {
            s.append("# ").append(l).append('\n');
        }
        s.append("\n[").append(TABLE).append("]\n");
        for (Fix f : fixes) {
            s.append('\n');
            for (String l : split(f.description, WIDTH)) s.append("# ").append(l).append('\n');
            s.append("# Default: \"").append(Fixes.label(f.defaultMode)).append("\".\n");
            String value = value(read, f.name, f.legacyName, null);
            String v = (value == null ? DEFAULT : normalize(value)).replace("\"", "");
            s.append(f.name).append(" = \"").append(v).append("\"\n");
        }
        return s.toString();
    }

    /** Splits a text into lines of at most {@code width} characters, at spaces (a longer word goes on its own). */
    static List<String> split(String text, int width) {
        List<String> l = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.strip().split("\\s+")) {
            if (line.length() > 0 && line.length() + 1 + word.length() > width) {
                l.add(line.toString());
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(word);
        }
        if (line.length() > 0) l.add(line.toString());
        return l;
    }

    /** Writes to a sibling file and moves it over the original: a reader never sees a half-written file. */
    static void write(Path file, String text) throws IOException {
        Path dir = file.toAbsolutePath().getParent();
        if (dir != null) Files.createDirectories(dir);
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        try {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** Tests only: the values as if read from the file, and no warnings. */
    static void setForTests(Map<String, String> v) {
        values = Map.copyOf(v);
        WARNINGS.clear();
    }
}
