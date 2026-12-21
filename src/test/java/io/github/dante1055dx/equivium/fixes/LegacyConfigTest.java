package io.github.dante1055dx.equivium.fixes;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is kept from a Cadence installation: its configuration and its launch arguments. */
class LegacyConfigTest {
    @Test
    void cadenceConfigurationCarriesOverAndIsLeftUntouched(@TempDir Path dir) throws IOException {
        Path own = dir.resolve(FixConfig.FILE_NAME), cadence = dir.resolve("cadence-common.toml");
        assertEquals("equivium-common.toml", FixConfig.FILE_NAME);
        assertEquals(own, FixConfig.withCadenceFallback(own));
        String theirs = "[arreglos]\nreparto_bus = \"apagado\"\nclic_lan = \"fábrica\"\n";
        Files.writeString(cadence, theirs);
        List<String> warnings = new ArrayList<>();
        Map<String, String> v = FixConfig.read(FixConfig.withCadenceFallback(own), warnings);
        assertEquals("apagado", v.get("reparto_bus"));
        String r = FixConfig.complete(own, Fixes.all(), v, warnings);
        assertTrue(r.contains("2 values carried over"), r);
        assertEquals(theirs, Files.readString(cadence));
        assertEquals(own, FixConfig.withCadenceFallback(own));
        Map<String, String> now = FixConfig.read(own, warnings);
        assertEquals("off", now.get("event_bus_direct_dispatch"), "migrated to the current name without losing the preference");
        assertEquals(FixConfig.DEFAULT, now.get("lan_double_click_fix"));
        assertNull(now.get("reparto_bus"));
        assertEquals(Fixes.all().size(), now.size());
        assertTrue(warnings.isEmpty(), warnings.toString());
        assertNull(FixConfig.withCadenceFallback(null));
    }

    @Test
    void cadenceArgumentsWorkAndEquiviumOnesWin() {
        try {
            assertNull(SystemProperties.get("test.x"));
            assertEquals(7, SystemProperties.number("test.x", 7));
            System.setProperty("cadence.test.x", "3");
            assertEquals(3, SystemProperties.number("test.x", 7));
            assertFalse(SystemProperties.flag("test.x"));
            System.setProperty("equivium.test.x", "true");
            assertTrue(SystemProperties.flag("test.x"));
            assertEquals(7, SystemProperties.number("test.x", 7));
        } finally {
            System.clearProperty("cadence.test.x");
            System.clearProperty("equivium.test.x");
        }
    }
}
