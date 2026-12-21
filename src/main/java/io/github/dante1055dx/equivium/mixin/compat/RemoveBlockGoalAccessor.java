package io.github.dante1055dx.equivium.mixin.compat;

import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.RemoveBlockGoal;
import net.minecraft.world.level.block.Block;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** For turtle_egg_search_skip. */
@Mixin(RemoveBlockGoal.class)
public interface RemoveBlockGoalAccessor {
    @Accessor("blockToRemove")
    Block equivium$blockToRemove();

    @Accessor("removerMob")
    Mob equivium$removerMob();
}
