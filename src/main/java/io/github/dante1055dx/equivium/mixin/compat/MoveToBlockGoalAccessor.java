package io.github.dante1055dx.equivium.mixin.compat;

import net.minecraft.world.entity.ai.goal.MoveToBlockGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** For turtle_egg_search_skip. */
@Mixin(MoveToBlockGoal.class)
public interface MoveToBlockGoalAccessor {
    @Accessor("searchRange")
    int equivium$searchRange();

    @Accessor("verticalSearchRange")
    int equivium$verticalSearchRange();

    @Accessor("verticalSearchStart")
    int equivium$verticalSearchStart();

    @Invoker("findNearestBlock")
    boolean equivium$findNearestBlock();
}
