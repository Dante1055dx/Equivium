package io.github.dante1055dx.equivium.mixin.compat;

import io.github.dante1055dx.equivium.fixes.compat.PathfindingNeighbors;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** pathfinding_neighbor_skip: what has been worked out for each block state. */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateBaseMixin implements PathfindingNeighbors.PathNeighbor {
    @Unique
    private int equivium$pathNeighbor;

    @Override
    public int equivium$pathNeighbor() { return this.equivium$pathNeighbor; }

    @Override
    public void equivium$pathNeighbor(int value) { this.equivium$pathNeighbor = value; }
}
