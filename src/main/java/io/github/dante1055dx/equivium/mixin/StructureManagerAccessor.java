package io.github.dante1055dx.equivium.mixin;

import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** parallel_structure_search: the world's {@code StructureCheck}, where vanilla stores its answers to "does the structure fit?". */
@Mixin(StructureManager.class)
public interface StructureManagerAccessor {
    @Accessor("structureCheck")
    StructureCheck equivium$structureCheck();
}
