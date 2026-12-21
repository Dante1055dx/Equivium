package io.github.dante1055dx.equivium.mixin;

import com.google.common.collect.BiMap;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Map;

/** What the snapshot of a Forge registry reads ({@code ForgeRegistry.makeSnapshot}), to check without building it that nothing changed (registry_snapshot_reuse). */
@Mixin(value = ForgeRegistry.class, remap = false)
public interface ForgeRegistryAccessor {
    @Accessor("ids")
    BiMap<Integer, Object> equivium$ids();

    @Accessor("names")
    BiMap<ResourceLocation, Object> equivium$names();

    @Accessor("aliases")
    Map<ResourceLocation, ResourceLocation> equivium$aliases();

    @Accessor("blocked")
    IntSet equivium$blocked();

    @Invoker("getOverrideOwners")
    Map<ResourceLocation, String> equivium$overrideOwners();
}
