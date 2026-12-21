package io.github.dante1055dx.equivium.mixin.compat;

import io.github.dante1055dx.equivium.fixes.compat.ChunkPlanCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** lostcities_chunk_plan_cache ({@link ChunkPlanCache}): the city of a chunk, from start to finish (inside, the mod catches its own errors). */
@Pseudo
@Mixin(targets = "mcjty.lostcities.worldgen.LostCityFeature", remap = false)
public abstract class LostCityFeatureMixin {
    @Inject(method = "m_142674_", remap = false, at = @At("HEAD"))
    private void equivium$empieza(CallbackInfoReturnable<Boolean> cir) { ChunkPlanCache.begin(); }

    @Inject(method = "m_142674_", remap = false, at = @At("RETURN"))
    private void equivium$termina(CallbackInfoReturnable<Boolean> cir) { ChunkPlanCache.finish(); }
}
