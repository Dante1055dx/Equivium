package io.github.dante1055dx.equivium.mixin;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Optional;

/** parallel_structure_search: with a named start piece, the computation reads {@code StructureTemplate.Palette.cache} (a HashMap): it cannot run in parallel. */
@Mixin(JigsawStructure.class)
public interface JigsawStructureAccessor {
    @Accessor("startJigsawName")
    Optional<ResourceLocation> equivium$startJigsawName();
}
