package io.github.dante1055dx.equivium.fixes;

/**
 * What the {@code EntitySection} mixin adds to each section (entity_collision_section_skip): how many of its entities can possibly be collided with,
 * that is, belong to a class that overrides {@code Entity.canBeCollidedWith()}. It is maintained in {@code add} and {@code remove}, the only methods
 * that change what the section stores.
 */
public interface CollidableSection {
    int equivium$collidables();
}
