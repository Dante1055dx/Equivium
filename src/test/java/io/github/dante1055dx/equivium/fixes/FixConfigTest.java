package io.github.dante1055dx.equivium.fixes;

import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * config/equivium-common.toml: the reader understands what Equivium writes and what a person usually writes (quotes, upper case, comments, BOM);
 * -D wins over the file and the file over the default; what is not understood keeps the default with a warning; complete creates the file, adds
 * what is missing without touching the rest and does not rewrite a complete one. {@code default} follows the default of the running version.
 * Files from before 0.1.0-alpha.1 (Spanish table, names and values) are migrated without losing any preference.
 */
class FixConfigTest {
    private static final String NAME = "config_test", PROPERTY = "equivium.fix." + NAME;

    @AfterEach
    void cleanUp() {
        System.clearProperty(PROPERTY);
        FixConfig.setForTests(Map.of());
    }

    @Test
    void understandsWhatAPersonWrites() {
        List<String> warnings = new ArrayList<>();
        Map<String, String> v = FixConfig.parse(List.of(
                "\uFEFF# comment",
                "",
                "[fixes]",
                "thread_priorities = \"off\"   # on the same line",
                "Event_Bus_Direct_Dispatch='CHECK'",
                "  no_empty_region_files =   on  ",
                "entity_collision_section_skip = \"on # inside quotes it is not a comment\"",
                "this has no equals sign",
                "[other]",
                "registry_snapshot_reuse = \"off\""), warnings);
        assertEquals("off", v.get("thread_priorities"));
        assertEquals("CHECK", v.get("event_bus_direct_dispatch"), "the key in lower case; the value as it is");
        assertEquals("on", v.get("no_empty_region_files"));
        assertEquals("on # inside quotes it is not a comment", v.get("entity_collision_section_skip"));
        assertNull(v.get("registry_snapshot_reuse"), "another table is not Equivium's");
        assertEquals(4, v.size());
        assertEquals(2, warnings.size(), "the line without an equals sign and the [other] table: " + warnings);
    }

    @Test
    void theLegacyTableIsReadToo() {
        List<String> warnings = new ArrayList<>();
        Map<String, String> v = FixConfig.parse(List.of("[arreglos]", "prioridades_hilos = \"apagado\""), warnings);
        assertEquals("apagado", v.get("prioridades_hilos"));
        assertEquals(List.of(), warnings);
    }

    @Test
    void argumentWinsThenFileThenDefault() {
        Fix f = new Fix(NAME, "test", Mode.ON);
        assertEquals(Mode.ON, f.mode());
        assertEquals("default", f.source());

        FixConfig.setForTests(Map.of(NAME, "off"));
        f = new Fix(NAME, "test", Mode.ON);
        assertEquals(Mode.OFF, f.mode(), "the file wins over the default");
        assertEquals("file", f.source());

        System.setProperty(PROPERTY, "check");
        f = new Fix(NAME, "test", Mode.ON);
        assertEquals(Mode.CHECK, f.mode(), "-D wins over the file (benchmark and tester)");
        assertEquals("argument", f.source());
        assertEquals("argument", f.fields().get("source"), "fixes.jsonl says where the mode came from");
    }

    @Test
    void whatIsNotUnderstoodKeepsTheDefaultAndWarns() {
        FixConfig.setForTests(Map.of(NAME, "maybe"));
        Fix f = new Fix(NAME, "test", Mode.ON);
        assertEquals(Mode.ON, f.mode());
        assertEquals("default", f.source());
        assertEquals(1, FixConfig.warnings().size(), FixConfig.warnings().toString());

        FixConfig.setForTests(Map.of(NAME, "false"));
        assertEquals(Mode.OFF, new Fix(NAME, "test", Mode.ON).mode(), "true and false are accepted too");
        FixConfig.setForTests(Map.of(NAME, " Apagado "));
        assertEquals(Mode.OFF, new Fix(NAME, "test", Mode.ON).mode(), "and the legacy Spanish values");
    }

    /** {@code default} does not freeze a mode: each version sets its own (here one that starts in CHECK and one in ON), without warnings. */
    @Test
    void defaultFollowsEachVersion() {
        for (String v : new String[] {"fábrica", "Fabrica", " default ", "DEFECTO"}) {
            FixConfig.setForTests(Map.of(NAME, v));
            Fix inCheck = new Fix(NAME, "test", Mode.CHECK);
            assertEquals(Mode.CHECK, inCheck.mode(), v);
            assertEquals("default", inCheck.source(), v);
            Fix inOn = new Fix(NAME, "test", Mode.ON);
            assertEquals(Mode.ON, inOn.mode(), v);
            assertEquals("default", inOn.source(), "with «" + v + "» the mode does not come «from the file»");
            assertEquals(List.of(), FixConfig.warnings(), v);
        }
    }

    @Test
    void completeCreatesTheFileAndReadsItBack(@TempDir Path dir) throws Exception {
        Path file = dir.resolve("config").resolve(FixConfig.FILE_NAME);
        List<String> warnings = new ArrayList<>();
        String r = FixConfig.complete(file, Fixes.all(), Map.of(), warnings);
        assertTrue(r.contains("created"), r);
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertTrue(lines.contains("[fixes]"), "the current table");
        Map<String, String> read = FixConfig.parse(lines, warnings);
        assertEquals(Fixes.all().size(), read.size());
        for (Fix f : Fixes.all()) {
            assertEquals(FixConfig.DEFAULT, read.get(f.name), f.name + ": created with «default», not with the explicit mode");
            assertTrue(lines.contains("# Default: \"" + Fixes.label(f.defaultMode) + "\"."), f.name);
        }
        assertEquals(List.of(), warnings);
        for (String l : lines) assertTrue(l.length() <= 2 + 120 || !l.startsWith("#"), "comment too long: " + l);
    }

    @Test
    void completeAddsWhatIsMissingAndKeepsTheRest(@TempDir Path dir) throws Exception {
        Path file = dir.resolve(FixConfig.FILE_NAME);
        Files.writeString(file, "[arreglos]\nprioridades_hilos = \"apagado\"\none_that_no_longer_exists = \"on\"\n", StandardCharsets.UTF_8);
        List<String> warnings = new ArrayList<>();
        String r = FixConfig.complete(file, Fixes.all(), FixConfig.read(file, warnings), warnings);
        assertTrue(r.contains("added") && r.contains("prioridades_hilos -> thread_priorities"), r);
        Map<String, String> now = FixConfig.parse(Files.readAllLines(file, StandardCharsets.UTF_8), new ArrayList<>());
        assertEquals("off", now.get("thread_priorities"), "what the person set stays, with the current name and the value in English");
        assertNull(now.get("prioridades_hilos"), "the old name is gone");
        assertEquals(FixConfig.DEFAULT, now.get("event_bus_direct_dispatch"), "what was missing, with «default»");
        assertNull(now.get("one_that_no_longer_exists"));
        assertEquals(1, warnings.size(), "the key that is no fix: " + warnings);
    }

    @Test
    void aCompleteFileIsNotRewritten(@TempDir Path dir) throws Exception {
        Path file = dir.resolve(FixConfig.FILE_NAME);
        FixConfig.complete(file, Fixes.all(), Map.of(), new ArrayList<>());
        String before = Files.readString(file, StandardCharsets.UTF_8) + "# a line the person added\n";
        Files.writeString(file, before, StandardCharsets.UTF_8);
        String r = FixConfig.complete(file, Fixes.all(), FixConfig.read(file, new ArrayList<>()), new ArrayList<>());
        assertTrue(r.contains("values read"), r);
        assertEquals(before, Files.readString(file, StandardCharsets.UTF_8));
    }

    /** A file with every current name but the legacy table header is rewritten once with [fixes], keeping every value. */
    @Test
    void theLegacyTableHeaderIsRewritten(@TempDir Path dir) throws Exception {
        Path file = dir.resolve(FixConfig.FILE_NAME);
        FixConfig.complete(file, Fixes.all(), Map.of("thread_priorities", "off"), new ArrayList<>());
        Files.writeString(file, Files.readString(file, StandardCharsets.UTF_8).replace("[fixes]", "[arreglos]"), StandardCharsets.UTF_8);
        String r = FixConfig.complete(file, Fixes.all(), FixConfig.read(file, new ArrayList<>()), new ArrayList<>());
        assertTrue(r.contains("rewritten with the current names"), r);
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertTrue(lines.contains("[fixes]") && !lines.contains("[arreglos]"), lines.toString());
        assertEquals("off", FixConfig.parse(lines, new ArrayList<>()).get("thread_priorities"));
    }

    /** Current and legacy names together: with different values the current one wins and a warning is left; with the same mode, no warning. */
    @Test
    void withCurrentAndLegacyNamesTheCurrentOneWins(@TempDir Path dir) throws Exception {
        Path file = dir.resolve(FixConfig.FILE_NAME);
        Files.write(file, List.of("[fixes]", "thread_priorities = \"on\"", "prioridades_hilos = \"apagado\"",
                "event_bus_direct_dispatch = \"off\"", "reparto_bus = \"apagado\""), StandardCharsets.UTF_8);
        List<String> warnings = new ArrayList<>();
        Map<String, String> read = FixConfig.read(file, warnings);
        assertEquals("on", FixConfig.value(read, "thread_priorities", "prioridades_hilos", warnings));
        assertEquals(1, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).contains("thread_priorities = \"on\" wins"), warnings.toString());
        assertEquals("off", FixConfig.value(read, "event_bus_direct_dispatch", "reparto_bus", warnings));
        assertEquals(1, warnings.size(), "off and apagado are the same: no warning");
        FixConfig.complete(file, Fixes.all(), read, new ArrayList<>());
        Map<String, String> now = FixConfig.parse(Files.readAllLines(file, StandardCharsets.UTF_8), new ArrayList<>());
        assertEquals("on", now.get("thread_priorities"));
        assertEquals("off", now.get("event_bus_direct_dispatch"));
        assertNull(now.get("prioridades_hilos"));
        assertNull(now.get("reparto_bus"));
    }

    /** Codex review (2026-12-21): a blank current name counts as missing; the legacy one applies and its value is written, not the blank. */
    @Test
    void aBlankCurrentNameDoesNotHideTheLegacyOne(@TempDir Path dir) throws Exception {
        Path file = dir.resolve(FixConfig.FILE_NAME);
        Files.write(file, List.of("[arreglos]", "thread_priorities = \"\"", "prioridades_hilos = \"apagado\"",
                "event_bus_direct_dispatch = \"   \"", "reparto_bus = \"maybe\"", "lan_double_click_fix = \" \""), StandardCharsets.UTF_8);
        List<String> warnings = new ArrayList<>();
        Map<String, String> read = FixConfig.read(file, warnings);
        assertEquals("apagado", FixConfig.value(read, "thread_priorities", "prioridades_hilos", warnings));
        assertEquals("maybe", FixConfig.value(read, "event_bus_direct_dispatch", "reparto_bus", warnings));
        assertNull(FixConfig.value(read, "lan_double_click_fix", "clic_lan", warnings));
        assertTrue(warnings.stream().noneMatch(w -> w.contains("wins")), "a blank is not a conflict: " + warnings);
        FixConfig.complete(file, Fixes.all(), read, new ArrayList<>());
        Map<String, String> now = FixConfig.parse(Files.readAllLines(file, StandardCharsets.UTF_8), new ArrayList<>());
        assertEquals("off", now.get("thread_priorities"));
        assertEquals("maybe", now.get("event_bus_direct_dispatch"), "what is not understood is kept so that the user sees it");
        assertEquals(FixConfig.DEFAULT, now.get("lan_double_click_fix"));
        assertNull(now.get("prioridades_hilos"));
    }

    /** Codex review (2026-12-21): in a [fixes] file that is otherwise complete, a blank value is missing too, so it is rewritten as "default". */
    @Test
    void aBlankValueInACompleteFileIsWrittenAsDefault(@TempDir Path dir) throws Exception {
        Path file = dir.resolve(FixConfig.FILE_NAME);
        FixConfig.complete(file, Fixes.all(), Map.of("event_bus_direct_dispatch", "off"), new ArrayList<>());
        String full = Files.readString(file, StandardCharsets.UTF_8);
        assertTrue(full.contains("thread_priorities = \"default\""), full);
        Files.writeString(file, full.replace("thread_priorities = \"default\"", "thread_priorities = \"\""), StandardCharsets.UTF_8);
        List<String> warnings = new ArrayList<>();
        String r = FixConfig.complete(file, Fixes.all(), FixConfig.read(file, warnings), warnings);
        assertTrue(r.contains("added thread_priorities (default)"), r);
        Map<String, String> now = FixConfig.parse(Files.readAllLines(file, StandardCharsets.UTF_8), new ArrayList<>());
        assertEquals(FixConfig.DEFAULT, now.get("thread_priorities"));
        assertEquals("off", now.get("event_bus_direct_dispatch"), "the rest is kept");
        assertTrue(warnings.isEmpty(), warnings.toString());
    }

    /** A whole file with legacy names and values (Cadence's or an earlier version's) is migrated without losing any preference. */
    @Test
    void aLegacyFileIsMigratedWhole(@TempDir Path dir) throws Exception {
        Path file = dir.resolve(FixConfig.FILE_NAME);
        List<String> old = new ArrayList<>(List.of("[arreglos]"));
        String[] values = {"activo", "apagado", "comprobar", "fábrica", "quizás"};
        int i = 0;
        Map<String, String> expected = new LinkedHashMap<>();
        for (Fix f : Fixes.all()) {
            String v = values[i++ % values.length];
            old.add((f.legacyName != null ? f.legacyName : f.name) + " = \"" + v + "\"");
            expected.put(f.name, FixConfig.normalize(v));
        }
        Files.write(file, old, StandardCharsets.UTF_8);
        List<String> warnings = new ArrayList<>();
        String r = FixConfig.complete(file, Fixes.all(), FixConfig.read(file, warnings), warnings);
        assertTrue(r.contains("migrated"), r);
        assertEquals(List.of(), warnings, "legacy names are not unknown keys");
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        assertTrue(lines.contains("[fixes]"));
        assertEquals(expected, FixConfig.parse(lines, new ArrayList<>()));
        assertTrue(expected.containsValue("quizás"), "a value that is not understood is kept as it is, for the person to see");
        String r2 = FixConfig.complete(file, Fixes.all(), FixConfig.read(file, new ArrayList<>()), new ArrayList<>());
        assertTrue(r2.contains("values read"), "once migrated, it is not written again: " + r2);
    }

    /** Public names: unique, lower-case ASCII with underscores, and none collides with another fix's legacy name. */
    @Test
    void namesAreUniqueAndDoNotCollideWithLegacyNames() {
        Set<String> names = new HashSet<>(), legacy = new HashSet<>();
        for (Fix f : Fixes.all()) {
            assertTrue(f.name.matches("[a-z0-9_]+"), f.name);
            assertTrue(names.add(f.name), "repeated: " + f.name);
            if (f.legacyName != null) legacy.add(f.legacyName);
        }
        for (String n : names) assertFalse(legacy.contains(n), "collides with a legacy name: " + n);
    }

    @Test
    void splitDoesNotExceedTheWidthExceptForALongWord() {
        List<String> l = FixConfig.split("one two three four " + "x".repeat(30) + " five", 13);
        assertEquals(List.of("one two three", "four", "x".repeat(30), "five"), l);
    }

    @Test
    void outsideTheGameThereIsNoFile() {
        assertNull(FixConfig.path(), "tests have no game config folder: every fix keeps its default");
    }
}
