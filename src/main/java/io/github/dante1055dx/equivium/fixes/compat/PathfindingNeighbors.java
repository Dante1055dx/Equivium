package io.github.dante1055dx.equivium.fixes.compat;

import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import io.github.dante1055dx.equivium.fixes.OverrideClassifier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraftforge.common.extensions.IForgeBlock;
import net.minecraftforge.common.extensions.IForgeFluid;

import javax.annotation.Nullable;

/**
 * Vanilla: for every tile that can be walked on, pathfinding looks at its 24 neighbours in case there is fire, cactus, water… with about ten queries per
 * neighbour (2026-12-16: 8% of the server thread with 160 zombies). Almost none of them matter, and that depends only on the block: it is
 * worked out once per state, with vanilla's own code (and whatever other mods add to it) on a world made only of that block. If all 24 are neutral, the
 * tile stays as it was; if one is not, or its block decides based on position, the whole original code runs.
 */
public final class PathfindingNeighbors {
    private static final Fix FIX = Fixes.PATHFINDING_NEIGHBOR_SKIP;
    private static final OverrideClassifier BLOCK = new OverrideClassifier(IForgeBlock.class, "getAdjacentBlockPathType", c -> {}, BlockState.class, BlockGetter.class,
            BlockPos.class, Mob.class, BlockPathTypes.class);
    private static final OverrideClassifier FLUID = new OverrideClassifier(IForgeFluid.class, "getAdjacentBlockPathType", c -> {}, FluidState.class, BlockGetter.class,
            BlockPos.class, Mob.class, BlockPathTypes.class);
    private static final ThreadLocal<Boolean> ORIGINAL = ThreadLocal.withInitial(() -> false);
    /** Changes with every tag reload: what was worked out before is no longer valid. */
    private static volatile int generation = 1;

    /** What the block state mixin stores: generation × 2, plus 1 if neutral. 0: not worked out yet. */
    public interface PathNeighbor {
        int equivium$pathNeighbor();

        void equivium$pathNeighbor(int v);
    }

    /** A world made only of that block. */
    private record SingleBlockView(BlockState state) implements BlockGetter {
        @Override
        @Nullable
        public BlockEntity getBlockEntity(BlockPos p) { return null; }

        @Override
        public BlockState getBlockState(BlockPos p) { return state; }

        @Override
        public FluidState getFluidState(BlockPos p) { return state.getFluidState(); }

        @Override
        public int getHeight() { return 384; }

        @Override
        public int getMinBuildHeight() { return -64; }
    }

    private PathfindingNeighbors() {}

    public static void tagsReloaded() { generation++; }

    private static boolean neutral(BlockState state) {
        int v = ((PathNeighbor) state).equivium$pathNeighbor(), g = generation;
        if (v >> 1 == g) return (v & 1) != 0;
        boolean n = workOut(state);
        ((PathNeighbor) state).equivium$pathNeighbor(g << 1 | (n ? 1 : 0));
        return n;
    }

    private static boolean workOut(BlockState state) {
        if (BLOCK.overrides(state.getBlock().getClass()) || FLUID.overrides(state.getFluidState().getType().getClass())) return false;
        boolean before = ORIGINAL.get();
        ORIGINAL.set(true);
        try {
            SingleBlockView world = new SingleBlockView(state);
            for (BlockPathTypes t : new BlockPathTypes[] {BlockPathTypes.WALKABLE, BlockPathTypes.BLOCKED})
                if (WalkNodeEvaluator.checkNeighbourBlocks(world, new BlockPos.MutableBlockPos(0, 64, 0), t) != t) return false;
            return true;
        } catch (RuntimeException e) {
            return false;
        } finally {
            ORIGINAL.set(before);
        }
    }

    private static boolean allNeutral(BlockGetter world, int x, int y, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = -1; i <= 1; i++)
            for (int j = -1; j <= 1; j++)
                for (int k = -1; k <= 1; k++)
                    if ((i != 0 || k != 0) && !neutral(world.getBlockState(p.set(x + i, y + j, z + k)))) return false;
        return true;
    }

    /** null: let the original continue. The position is left where the original leaves it (on the last neighbour): Burnt looks there afterwards. */
    @Nullable
    public static BlockPathTypes neighbors(BlockGetter world, BlockPos.MutableBlockPos pos, BlockPathTypes type) {
        Mode mode = FIX.mode();
        if (mode == Mode.OFF || ORIGINAL.get()) return null;
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        FIX.runs.increment();
        boolean all = FIX.control() || allNeutral(world, x, y, z);
        if (mode == Mode.CHECK) {
            ORIGINAL.set(true);
            BlockPathTypes original;
            try {
                original = WalkNodeEvaluator.checkNeighbourBlocks(world, pos, type);
            } finally {
                ORIGINAL.set(false);
            }
            FIX.comparisons.increment();
            if (all && (original != type || pos.getX() != x + 1 || pos.getY() != y + 1 || pos.getZ() != z + 1))
                FIX.mismatch("original " + original + " at " + pos.toShortString() + ", new " + type + " from " + x + ", " + y + ", " + z);
            return original;
        }
        if (!all) return null;
        FIX.skips.increment();
        pos.set(x + 1, y + 1, z + 1);
        return type;
    }
}
