package io.github.dante1055dx.equivium;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionTest {
    @Test
    void jarSaysWhatItIs() {
        Map<String, Object> v = Version.fields();
        assertEquals("1.20.1", v.get("minecraft"));
        assertEquals("forge", v.get("loader"));
        assertTrue(v.get("product").toString().matches("[0-9]+[.][0-9]+[.][0-9]+(-[a-z]+[.][0-9]+)?([+]completo)?"), v.toString());
        assertTrue(v.get("commit").toString().matches("[0-9a-f]{12}([+]modified)?|no_git"), v.toString());
        assertEquals(8, v.get("config_fingerprint").toString().length());
    }
}
