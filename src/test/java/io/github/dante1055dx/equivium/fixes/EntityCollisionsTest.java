package io.github.dante1055dx.equivium.fixes;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The CHECK comparator of entity_collision_section_skip: "same list" means the same objects in the same order (by identity, like entities).
 * The text of a difference carries classes and never the {@code toString} of the objects (for a player entity that would be their name).
 */
class EntityCollisionsTest {
    /** Imitates an entity: two different ones can be "equal" and its text carries a name. */
    static final class Thing {
        final String name;

        Thing(String name) { this.name = name; }

        @Override
        public boolean equals(Object o) { return o instanceof Thing c && c.name.equals(name); }

        @Override
        public int hashCode() { return name.hashCode(); }

        @Override
        public String toString() { return "Thing['" + name + "']"; }
    }

    private static final Thing A = new Thing("Name1"), B = new Thing("Name2"), C = new Thing("Name3");

    @Test
    void sameListMeansSameObjectsInSameOrder() {
        assertNull(EntityCollisions.compareByIdentity(List.of(), List.of()));
        assertNull(EntityCollisions.compareByIdentity(List.of(A, B, C), new ArrayList<>(List.of(A, B, C))));
    }

    @Test
    void negativeControlSeesEveryDifference() {
        // The comparator must see what the shortcut would get wrong: losing one, an extra one, a changed order or an equal-but-different one.
        assertNotNull(EntityCollisions.compareByIdentity(List.of(A, B), List.of(A)), "one missing");
        assertNotNull(EntityCollisions.compareByIdentity(List.of(A), List.of(A, B)), "one extra");
        assertNotNull(EntityCollisions.compareByIdentity(List.of(A, B), List.of()), "the shortcut saw nothing");
        assertNotNull(EntityCollisions.compareByIdentity(List.of(A, B), List.of(B, A)), "different order");
        assertNotNull(EntityCollisions.compareByIdentity(List.of(A), List.of(new Thing("Name1"))), "equal but not the same");
    }

    @Test
    void textCarriesNoNames() {
        for (String t : new String[] {
                EntityCollisions.compareByIdentity(List.of(A, B), List.of(A)),
                EntityCollisions.compareByIdentity(List.of(A), List.of(A, C)),
                EntityCollisions.compareByIdentity(List.of(A, B), List.of(B, A))}) {
            assertTrue(t.contains("Thing"), t);
            assertFalse(t.contains("Name"), "never the toString: " + t);
        }
    }
}
