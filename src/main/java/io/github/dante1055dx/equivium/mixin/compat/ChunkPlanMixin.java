package io.github.dante1055dx.equivium.mixin.compat;

import io.github.dante1055dx.equivium.fixes.compat.ChunkPlanCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** lostcities_chunk_plan_cache ({@link ChunkPlanCache}). */
@Pseudo
@Mixin(targets = "mcjty.lostcities.worldgen.plan.ChunkPlan", remap = false)
public abstract class ChunkPlanMixin {
    @Unique
    private final ChunkPlanCache.Memory equivium$memoria = new ChunkPlanCache.Memory();

    @Inject(method = "characteristics", remap = false, cancellable = true, at = @At("HEAD"))
    private void equivium$rasgos(CallbackInfoReturnable<Object> cir) {
        Object v = this.equivium$memoria.lookup(false);
        if (v != null) cir.setReturnValue(v);
    }

    @Inject(method = "characteristics", remap = false, at = @At("RETURN"))
    private void equivium$rasgosListos(CallbackInfoReturnable<Object> cir) { this.equivium$memoria.answered(false, cir.getReturnValue()); }

    @Inject(method = "buildingInfo", remap = false, cancellable = true, at = @At("HEAD"))
    private void equivium$edificio(CallbackInfoReturnable<Object> cir) {
        Object v = this.equivium$memoria.lookup(true);
        if (v != null) cir.setReturnValue(v);
    }

    @Inject(method = "buildingInfo", remap = false, at = @At("RETURN"))
    private void equivium$edificioListo(CallbackInfoReturnable<Object> cir) { this.equivium$memoria.answered(true, cir.getReturnValue()); }
}
