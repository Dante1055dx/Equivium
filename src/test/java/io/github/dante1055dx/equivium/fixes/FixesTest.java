package io.github.dante1055dx.equivium.fixes;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code Fix.reread()}: the tester switches the mode with the property between saves; without the property (or with an odd value) it does not
 * change. Also the accepted mode values and the legacy property names.
 */
class FixesTest {
    private static final String PROPERTY = "equivium.fix.registry_snapshot_reuse";

    @AfterEach
    void restore() {
        System.clearProperty(PROPERTY);
        Fixes.REGISTRY_SNAPSHOT_REUSE.setModeForTests(Fixes.REGISTRY_SNAPSHOT_REUSE.defaultMode);
        Fixes.REGISTRY_SNAPSHOT_REUSE.resetForTests();
    }

    @Test
    void rereadsThePropertyIfSet() {
        Fixes.Fix f = Fixes.REGISTRY_SNAPSHOT_REUSE;
        f.setModeForTests(Fixes.Mode.ON);
        f.reread();
        assertEquals(Fixes.Mode.ON, f.mode(), "without the property nothing changes");
        System.setProperty(PROPERTY, "off");
        f.reread();
        assertEquals(Fixes.Mode.OFF, f.mode());
        System.setProperty(PROPERTY, "CHECK");
        f.reread();
        assertEquals(Fixes.Mode.CHECK, f.mode());
        System.setProperty(PROPERTY, "anything");
        f.reread();
        assertEquals(Fixes.Mode.CHECK, f.mode(), "a value that is not understood leaves the mode as it was");
        System.setProperty(PROPERTY, "on");
        f.reread();
        assertEquals(Fixes.Mode.ON, f.mode());
    }

    /** Since 0.1.0-alpha.1 the file is written in English (on, check, off); the Spanish values written before are still understood. */
    @Test
    void modesAreUnderstoodInEnglishAndInLegacySpanish() {
        for (String v : new String[] {"on", "ON", "true", "active", "enabled", "activo", "ACTIVO"}) assertEquals(Fixes.Mode.ON, Fixes.modeOf(v), v);
        for (String v : new String[] {"check", "Check", "comprobar"}) assertEquals(Fixes.Mode.CHECK, Fixes.modeOf(v), v);
        for (String v : new String[] {"off", "false", "disabled", "apagado", " OFF "}) assertEquals(Fixes.Mode.OFF, Fixes.modeOf(v), v);
        for (String v : new String[] {"", "default", "fábrica", "yes", "1"}) assertNull(Fixes.modeOf(v), v);
        for (Fixes.Mode m : Fixes.Mode.values()) assertEquals(m, Fixes.modeOf(Fixes.label(m)), m.name());
    }

    /**
     * -Dequivium.fix.<name> and the legacy -Dequivium.arreglo.<old name> (and -Dcadence.arreglo.<old name>) are all accepted; with several, the
     * current name wins.
     */
    @Test
    void thePropertyWorksWithTheCurrentAndTheLegacyName() {
        String[] all = {"equivium.arreglo.prioridades_hilos", "cadence.arreglo.prioridades_hilos", "equivium.fix.thread_priorities"};
        try {
            System.setProperty("cadence.arreglo.prioridades_hilos", "on");
            assertEquals(Fixes.Mode.ON, Fixes.property("thread_priorities"));
            System.setProperty("equivium.arreglo.prioridades_hilos", "check");
            assertEquals(Fixes.Mode.CHECK, Fixes.property("thread_priorities"));
            System.setProperty("equivium.fix.thread_priorities", "off");
            assertEquals(Fixes.Mode.OFF, Fixes.property("thread_priorities"));
            System.setProperty("equivium.fix.thread_priorities", " ");
            assertEquals(Fixes.Mode.CHECK, Fixes.property("thread_priorities"), "a blank value counts as missing");
        } finally {
            for (String p : all) System.clearProperty(p);
        }
    }

    /** The other properties that had Spanish names keep working under them. */
    @Test
    void legacyPropertyNamesAreStillRead() {
        try {
            System.setProperty("equivium.localizar.hilos", "3");
            assertEquals(3, SystemProperties.number("structure_search.threads", 1));
            System.setProperty("equivium.structure_search.threads", "5");
            assertEquals(5, SystemProperties.number("structure_search.threads", 1), "the current name wins");
            System.setProperty("cadence.registro", "true");
            assertTrue(SystemProperties.flag("log"));
        } finally {
            System.clearProperty("equivium.localizar.hilos");
            System.clearProperty("equivium.structure_search.threads");
            System.clearProperty("cadence.registro");
        }
    }

    /** Codex review (2026-12-21): the negative control is requested with the public name or with the legacy one; the summary names the public one. */
    @Test
    void controlAndSummaryUseThePublicName() {
        for (String property : new String[] {"equivium.control.thread_priorities", "equivium.control.prioridades_hilos", "cadence.control.prioridades_hilos"}) {
            try {
                System.setProperty(property, "true");
                System.setProperty("equivium.fix.thread_priorities", "check");
                Fixes.Fix f = new Fixes.Fix("thread_priorities", "test", Fixes.Mode.OFF);
                assertTrue(f.control(), property);
                assertEquals("thread_priorities", f.fields().get("fix"));
                assertEquals("prioridades_hilos", f.legacyName);
            } finally {
                System.clearProperty(property);
                System.clearProperty("equivium.fix.thread_priorities");
            }
        }
        assertFalse(new Fixes.Fix("thread_priorities", "test", Fixes.Mode.CHECK).control(), "no control without the property");
    }

    @Test
    void aFailureWinsOverTheProperty() {
        Fixes.Fix f = Fixes.REGISTRY_SNAPSHOT_REUSE;
        f.recordFailure(new IllegalStateException("test"));
        System.setProperty(PROPERTY, "on");
        f.reread();
        assertEquals(Fixes.Mode.OFF, f.mode(), "after a failure it stays OFF until the game closes");
    }
}
