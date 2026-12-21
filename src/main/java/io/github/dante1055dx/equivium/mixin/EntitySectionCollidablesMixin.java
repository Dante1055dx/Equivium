package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.EntityCollisions;
import io.github.dante1055dx.equivium.fixes.CollidableSection;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * entity_collision_section_skip ({@link EntityCollisions}): each section counts how many of its entities can end up being collided with. {@code add} and
 * {@code remove} are the only things that change what the section stores (javap); a removal only counts if {@code remove} removed something. No mixin in the
 * pack cancels either of them (Radium and Pehkui, checked 2026-12-04). It always counts, even if the mode changes at runtime.
 */
@Mixin(EntitySection.class)
public abstract class EntitySectionCollidablesMixin implements CollidableSection {
    @Unique
    private int equivium$collidables;

    @Override
    public int equivium$collidables() { return this.equivium$collidables; }

    @Inject(method = "add", at = @At("RETURN"))
    private void equivium$onAdd(EntityAccess entity, CallbackInfo ci) {
        if (entity instanceof Entity e && EntityCollisions.canBeCollided(e)) this.equivium$collidables++;
    }

    @Inject(method = "remove", at = @At("RETURN"))
    private void equivium$onRemove(EntityAccess entity, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && entity instanceof Entity e && EntityCollisions.canBeCollided(e)) this.equivium$collidables--;
    }
}
