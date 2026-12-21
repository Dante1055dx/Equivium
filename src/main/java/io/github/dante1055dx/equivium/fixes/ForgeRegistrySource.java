package io.github.dante1055dx.equivium.fixes;

import io.github.dante1055dx.equivium.mixin.ForgeRegistryAccessor;
import io.github.dante1055dx.equivium.mixin.RegistryManagerAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.RegistryManager;

import java.util.Map;
import java.util.Set;

/** {@link RegistrySnapshots.Source} backed by Forge's real fields, through Mixin accessors. */
public final class ForgeRegistrySource implements RegistrySnapshots.Source {
    private final RegistryManager registries;

    private ForgeRegistrySource(RegistryManager registries) { this.registries = registries; }

    public static ForgeRegistrySource of(RegistryManager registries) { return new ForgeRegistrySource(registries); }

    @Override
    public Iterable<ResourceLocation> persisted() { return ((RegistryManagerAccessor) registries).equivium$persisted(); }

    @Override
    public Object registry(ResourceLocation name) { return registries.getRegistry(name); }

    @Override
    public Map<Integer, ?> ids(Object registry) { return ((ForgeRegistryAccessor) registry).equivium$ids(); }

    @Override
    public Map<?, ?> names(Object registry) { return ((ForgeRegistryAccessor) registry).equivium$names(); }

    @Override
    public Map<?, ?> aliases(Object registry) { return ((ForgeRegistryAccessor) registry).equivium$aliases(); }

    @Override
    public Set<Integer> blocked(Object registry) { return ((ForgeRegistryAccessor) registry).equivium$blocked(); }

    @Override
    public Map<?, String> overrides(Object registry) { return ((ForgeRegistryAccessor) registry).equivium$overrideOwners(); }
}
