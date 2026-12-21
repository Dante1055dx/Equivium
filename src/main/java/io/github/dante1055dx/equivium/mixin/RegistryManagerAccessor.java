package io.github.dante1055dx.equivium.mixin;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.RegistryManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Set;

/** The registries that {@code RegistryManager.takeSnapshot(true)} walks: the ones saved to disk (registry_snapshot_reuse). */
@Mixin(value = RegistryManager.class, remap = false)
public interface RegistryManagerAccessor {
    @Accessor("persisted")
    Set<ResourceLocation> equivium$persisted();
}
