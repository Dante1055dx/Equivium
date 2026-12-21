package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.StructureSearch;
import io.github.dante1055dx.equivium.fixes.ParallelAnswers;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import net.minecraft.world.level.levelgen.structure.StructureCheckResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * structure_search_metrics and parallel_structure_search ({@link StructureSearch}): counts the candidates vanilla looks at and measures its disk read and
 * its "does it fit?" computation; in ON mode, when the answer to that computation has already been computed in parallel, {@code canCreateStructure}
 * returns it instead of computing it (vanilla stores it in its cache through its own path); in CHECK mode, it compares each vanilla answer with the one
 * computed in parallel. Outside a search (or on another thread) it does nothing. No mod in the tested profile hooks into
 * {@code canCreateStructure} (2026-12-05: neither its name nor {@code m_226755_} appears in their jars).
 */
@Mixin(StructureCheck.class)
public abstract class StructureCheckMixin {
    @Inject(method = "checkStart", at = @At("HEAD"))
    private void equivium$candidate(ChunkPos pos, Structure structure, boolean skipKnownStructures, CallbackInfoReturnable<StructureCheckResult> cir) {
        StructureSearch.candidate();
    }

    @Inject(method = "tryLoadFromStorage", at = @At("HEAD"))
    private void equivium$beforeDisk(ChunkPos pos, Structure structure, boolean skipKnownStructures, long key, CallbackInfoReturnable<StructureCheckResult> cir) {
        StructureSearch.beforeDisk();
    }

    @Inject(method = "tryLoadFromStorage", at = @At("RETURN"))
    private void equivium$afterDisk(ChunkPos pos, Structure structure, boolean skipKnownStructures, long key,
                                     CallbackInfoReturnable<StructureCheckResult> cir) {
        StructureSearch.afterDisk();
    }

    @Inject(method = "canCreateStructure", at = @At("HEAD"), cancellable = true)
    private void equivium$beforeCompute(ChunkPos pos, Structure structure, CallbackInfoReturnable<Boolean> cir) {
        int precomputed = StructureSearch.beforeCompute(pos, structure);
        if (precomputed != 0) cir.setReturnValue(precomputed == ParallelAnswers.YES);
    }

    @Inject(method = "canCreateStructure", at = @At("RETURN"))
    private void equivium$afterCompute(ChunkPos pos, Structure structure, CallbackInfoReturnable<Boolean> cir) {
        StructureSearch.afterCompute(pos, structure, cir.getReturnValueZ());
    }
}
