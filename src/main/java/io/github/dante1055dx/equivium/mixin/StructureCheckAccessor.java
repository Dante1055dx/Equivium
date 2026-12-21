package io.github.dante1055dx.equivium.mixin;

import it.unimi.dsi.fastutil.longs.Long2BooleanMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.Map;

/**
 * parallel_structure_search: vanilla's answer cache ({@code featureChecks}), the chunks whose structures it already knows ({@code loadedChunks})
 * and the question itself ({@code canCreateStructure}), which is called from Equivium's threads.
 */
@Mixin(StructureCheck.class)
public interface StructureCheckAccessor {
    @Accessor("featureChecks")
    Map<Structure, Long2BooleanMap> equivium$featureChecks();

    @Accessor("loadedChunks")
    Long2ObjectMap<Object2IntMap<Structure>> equivium$loadedChunks();

    @Invoker("canCreateStructure")
    boolean equivium$canCreateStructure(ChunkPos pos, Structure structure);
}
