package io.github.dante1055dx.equivium.bootstrap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.dante1055dx.equivium.bootstrap.FixSpecs.FixSpec;
import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FixSpecsTest {
    @Test
    void everyFixHasItsSpec() {
        Set<Fix> withSpec = new HashSet<>();
        for (FixSpec f : FixSpecs.all()) {
            withSpec.add(f.fix);
            assertTrue(f.capability.matches("[a-z]+[.][a-z_]+"), f.fix.name);
            assertFalse(f.evidence.isBlank(), f.fix.name);
        }
        assertEquals(new HashSet<>(Fixes.all()), withSpec);
    }

    /** Not a single mixin in the json without a spec (it would be applied with nobody deciding it), nor a spec with a mixin that does not exist. */
    @Test
    void jsonMixinsAreTheSpecMixins() throws IOException {
        JsonObject j = JsonParser.parseString(Files.readString(Path.of("src/main/resources/equivium.mixins.json"))).getAsJsonObject();
        Set<String> fromJson = new TreeSet<>(), fromSpecs = new TreeSet<>();
        for (String list : new String[] {"mixins", "client"}) for (JsonElement e : j.getAsJsonArray(list)) assertTrue(fromJson.add(e.getAsString()), "duplicate: " + e);
        for (FixSpec f : FixSpecs.all()) {
            fromSpecs.addAll(f.mixins());
            fromSpecs.addAll(f.supportMixins());
        }
        assertEquals(fromJson, fromSpecs);
    }

    @Test
    void yieldsToUntestedModsUnlessAsked() {
        FixSpec collisions = FixSpecs.of(Fixes.ENTITY_COLLISION_SECTION_SKIP);
        assertEquals("", EquiviumMixinPlugin.findProblem(collisions, m -> false));
        assertTrue(EquiviumMixinPlugin.findProblem(collisions, "radium"::equals).contains("radium"));
        assertTrue(EquiviumMixinPlugin.findProblem(FixSpecs.of(Fixes.PATHFINDING_NEIGHBOR_SKIP), "radium"::equals).contains("radium"));
        assertEquals("", EquiviumMixinPlugin.findProblem(collisions, "embeddium"::equals));
        System.setProperty("cadence.arreglo.colisiones_entidades", "activo");
        try {
            Fixes.ENTITY_COLLISION_SECTION_SKIP.reread();
            assertEquals("argument", Fixes.ENTITY_COLLISION_SECTION_SKIP.source());
            assertEquals("", EquiviumMixinPlugin.findProblem(collisions, "radium"::equals));
        } finally {
            System.clearProperty("cadence.arreglo.colisiones_entidades");
        }
    }

    @Test
    void withoutWhatItNeedsItDoesNotRun() {
        FixSpec f = FixSpecs.of(Fixes.SELECTOR_SCORE_INDEX);
        assertNotNull(f.needs());
        assertEquals("", EquiviumMixinPlugin.findProblem(f, m -> false));
        System.setProperty("equivium.arreglo.selectores_por_tipo", "apagado");
        try {
            Fixes.SELECTOR_TYPE_INDEX.reread();
            assertTrue(EquiviumMixinPlugin.findProblem(f, m -> false).startsWith("needs selector_type_index"));
        } finally {
            System.setProperty("equivium.arreglo.selectores_por_tipo", "activo");
            Fixes.SELECTOR_TYPE_INDEX.reread();
            System.clearProperty("equivium.arreglo.selectores_por_tipo");
        }
    }
}
