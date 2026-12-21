package io.github.dante1055dx.equivium.mixin.compat;

import io.github.dante1055dx.equivium.fixes.compat.StreetPlanCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** lostcities_street_plan_cache ({@link StreetPlanCache}). */
@Pseudo
@Mixin(targets = "mcjty.lostcities.worldgen.street.HierarchicalStreetPlanner", remap = false)
public abstract class HierarchicalStreetPlannerMixin {
    @Unique
    private final StreetPlanCache equivium$manzanas = new StreetPlanCache();

    @Inject(method = "getBlockLayout", remap = false, cancellable = true, at = @At("HEAD"))
    private void equivium$buscar(int x, int z, CallbackInfoReturnable<Object> cir) {
        Object layout = this.equivium$manzanas.lookup(x, z);
        if (layout != null) cir.setReturnValue(layout);
    }

    @Inject(method = "getBlockLayout", remap = false, at = @At("RETURN"))
    private void equivium$guardar(int x, int z, CallbackInfoReturnable<Object> cir) { this.equivium$manzanas.computed(x, z, cir.getReturnValue()); }
}
