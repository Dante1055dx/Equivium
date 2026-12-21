package io.github.dante1055dx.equivium.mixin.compat;

import io.github.dante1055dx.equivium.fixes.compat.PathfindingNeighbors;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** pathfinding_neighbor_skip ({@link PathfindingNeighbors}). */
@Mixin(WalkNodeEvaluator.class)
public abstract class WalkNodeEvaluatorMixin {
    @Inject(method = "checkNeighbourBlocks", at = @At("HEAD"), cancellable = true)
    private static void equivium$vecinas(BlockGetter level, BlockPos.MutableBlockPos pos, BlockPathTypes type, CallbackInfoReturnable<BlockPathTypes> cir) {
        BlockPathTypes result = PathfindingNeighbors.neighbors(level, pos, type);
        if (result != null) cir.setReturnValue(result);
    }
}
