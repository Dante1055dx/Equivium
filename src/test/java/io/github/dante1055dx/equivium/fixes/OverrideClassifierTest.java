package io.github.dante1055dx.equivium.fixes;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link OverrideClassifier} with made-up classes that imitate Entity: the base says "cannot be collided with"; a boat changes that; a zombie does not.
 * It is the rule behind entity_collision_section_skip, used to know which entities count in each section and which entities go entirely through vanilla.
 */
class OverrideClassifierTest {
    public static class Base {
        public boolean canBeCollided() { return false; }

        public boolean collidesWith(Base other) { return other.canBeCollided(); }
    }

    public static class Boat extends Base {
        @Override
        public boolean canBeCollided() { return true; }

        @Override
        public boolean collidesWith(Base other) { return true; }
    }

    public static class LargeBoat extends Boat {}

    public static class Zombie extends Base {}

    /** Like a mixin that adds the method to a class even if it returns the same thing: it counts as changing it (the safe side). */
    public static class ZombieWithMixin extends Zombie {
        @Override
        public boolean canBeCollided() { return super.canBeCollided(); }
    }

    @Test
    void knowsWhichClassesChangeTheMethod() {
        assertTrue(OverrideClassifier.overrides(Boat.class, Base.class, "canBeCollided"));
        assertTrue(OverrideClassifier.overrides(LargeBoat.class, Base.class, "canBeCollided"), "it inherits it from a class that changes it");
        assertTrue(OverrideClassifier.overrides(ZombieWithMixin.class, Base.class, "canBeCollided"), "overriding it counts even if it returns the same thing");
        assertFalse(OverrideClassifier.overrides(Zombie.class, Base.class, "canBeCollided"));
        assertFalse(OverrideClassifier.overrides(Base.class, Base.class, "canBeCollided"));
    }

    @Test
    void withParameters() {
        assertTrue(OverrideClassifier.overrides(Boat.class, Base.class, "collidesWith", Base.class));
        assertFalse(OverrideClassifier.overrides(Zombie.class, Base.class, "collidesWith", Base.class));
        assertFalse(OverrideClassifier.overrides(ZombieWithMixin.class, Base.class, "collidesWith", Base.class));
    }

    @Test
    void whenInDoubtSaysYes() {
        assertTrue(OverrideClassifier.overrides(Zombie.class, Base.class, "doesNotExist"), "a method that is not there: long path (vanilla's)");
        assertTrue(OverrideClassifier.overrides(Zombie.class, Base.class, "collidesWith", String.class), "other parameters: it is not there either");
    }

    @Test
    void notifiesOncePerClassThatSaysYes() {
        List<Class<?>> notified = new ArrayList<>();
        OverrideClassifier classifier = new OverrideClassifier(Base.class, "canBeCollided", notified::add);
        for (int i = 0; i < 3; i++) {
            assertTrue(classifier.overrides(Boat.class));
            assertFalse(classifier.overrides(Zombie.class));
            assertTrue(classifier.overrides(LargeBoat.class));
        }
        assertEquals(List.of(Boat.class, LargeBoat.class), notified, "once per class, and only those that change it");
    }
}
