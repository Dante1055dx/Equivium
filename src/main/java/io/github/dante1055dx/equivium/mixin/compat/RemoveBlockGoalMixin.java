package io.github.dante1055dx.equivium.mixin.compat;

import io.github.dante1055dx.equivium.fixes.compat.TurtleEggSearch;
import net.minecraft.world.entity.ai.goal.RemoveBlockGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** turtle_egg_search_skip ({@link TurtleEggSearch}). */
@Mixin(RemoveBlockGoal.class)
public abstract class RemoveBlockGoalMixin {
    @Redirect(method = "canUse", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/goal/RemoveBlockGoal;findNearestBlock()Z"))
    private boolean equivium$buscar(RemoveBlockGoal goal) { return TurtleEggSearch.search(goal); }
}
