package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.RegistrySnapshots;
import io.github.dante1055dx.equivium.fixes.ForgeRegistrySource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.RegistryManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/**
 * registry_snapshot_reuse: the snapshot of Forge's registries in each level.dat, built once and reused as long as no registry changes
 * ({@link RegistrySnapshots}). It only changes the two calls in {@code writeAdditionalLevelSaveData}; the rest of the method stays the same.
 *
 */
@Mixin(value = ForgeHooks.class, remap = false)
public abstract class ForgeHooksMixin {
    @Redirect(method = "writeAdditionalLevelSaveData", at = @At(value = "INVOKE",
            target = "Lnet/minecraftforge/registries/RegistryManager;takeSnapshot(Z)Ljava/util/Map;"))
    private static Map<ResourceLocation, ForgeRegistry.Snapshot> equivium$reuseSnapshot(RegistryManager registries, boolean toDisk) {
        ForgeRegistrySource source;
        try {
            source = ForgeRegistrySource.of(registries);
        } catch (RuntimeException | LinkageError e) {
            Fixes.REGISTRY_SNAPSHOT_REUSE.recordFailure(e);
            return registries.takeSnapshot(toDisk);
        }
        return RegistrySnapshots.snapshot(source, () -> registries.takeSnapshot(toDisk));
    }

    @Redirect(method = "writeAdditionalLevelSaveData", at = @At(value = "INVOKE",
            target = "Lnet/minecraftforge/registries/ForgeRegistry$Snapshot;write()Lnet/minecraft/nbt/CompoundTag;"))
    private static CompoundTag equivium$writeSnapshot(ForgeRegistry.Snapshot snapshot) {
        return RegistrySnapshots.write(snapshot, snapshot::write);
    }

    @Inject(method = "writeAdditionalLevelSaveData", at = @At("RETURN"))
    private static void equivium$finish(CallbackInfo ci) {
        RegistrySnapshots.finish();
    }
}
