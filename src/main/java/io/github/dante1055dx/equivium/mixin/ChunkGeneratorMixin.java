package io.github.dante1055dx.equivium.mixin;

import com.mojang.datafixers.util.Pair;
import io.github.dante1055dx.equivium.fixes.StructureSearch;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;

/**
 * structure_search_metrics and parallel_structure_search ({@link StructureSearch}): the start and the end of each structure search, the start of each
 * ring of the random-spread placement (where the computations are brought forward) and vanilla's chunk load to see whether the structure starts there.
 */
@Mixin(ChunkGenerator.class)
public abstract class ChunkGeneratorMixin {
    @Inject(method = "findNearestMapStructure", at = @At("HEAD"))
    private void equivium$begin(ServerLevel level, HolderSet<Structure> structureSet, BlockPos origin, int radius, boolean skipKnownStructures,
                                CallbackInfoReturnable<Pair<BlockPos, Holder<Structure>>> cir) {
        StructureSearch.begin(level, structureSet, origin, radius, skipKnownStructures);
    }

    @Inject(method = "findNearestMapStructure", at = @At("RETURN"))
    private void equivium$finish(ServerLevel level, HolderSet<Structure> structureSet, BlockPos origin, int radius, boolean skipKnownStructures,
                                 CallbackInfoReturnable<Pair<BlockPos, Holder<Structure>>> cir) {
        StructureSearch.finish(cir.getReturnValue());
    }

    @Inject(method = "getNearestGeneratedStructure(Ljava/util/Set;Lnet/minecraft/world/level/LevelReader;"
            + "Lnet/minecraft/world/level/StructureManager;IIIZJ"
            + "Lnet/minecraft/world/level/levelgen/structure/placement/RandomSpreadStructurePlacement;)Lcom/mojang/datafixers/util/Pair;", at = @At("HEAD"))
    private static void equivium$ring(Set<Holder<Structure>> structures, LevelReader level, StructureManager structureManager, int centerX, int centerZ, int ring,
                                      boolean skipKnownStructures, long seed, RandomSpreadStructurePlacement placement,
                                      CallbackInfoReturnable<Pair<BlockPos, Holder<Structure>>> cir) {
        StructureSearch.ring(structures, level, structureManager, centerX, centerZ, ring, seed, placement);
    }

    @Inject(method = "getStructureGeneratingAt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/LevelReader;getChunk(IILnet/minecraft/world/level/chunk/ChunkStatus;)"
            + "Lnet/minecraft/world/level/chunk/ChunkAccess;"))
    private static void equivium$beforeLoad(Set<Holder<Structure>> structures, LevelReader level, StructureManager structureManager, boolean skipKnownStructures,
                                            StructurePlacement placement, ChunkPos pos, CallbackInfoReturnable<Pair<BlockPos, Holder<Structure>>> cir) {
        StructureSearch.beforeLoad();
    }

    @Inject(method = "getStructureGeneratingAt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/LevelReader;getChunk(IILnet/minecraft/world/level/chunk/ChunkStatus;)"
            + "Lnet/minecraft/world/level/chunk/ChunkAccess;", shift = At.Shift.AFTER))
    private static void equivium$afterLoad(Set<Holder<Structure>> structures, LevelReader level, StructureManager structureManager, boolean skipKnownStructures,
                                           StructurePlacement placement, ChunkPos pos, CallbackInfoReturnable<Pair<BlockPos, Holder<Structure>>> cir) {
        StructureSearch.afterLoad();
    }
}
