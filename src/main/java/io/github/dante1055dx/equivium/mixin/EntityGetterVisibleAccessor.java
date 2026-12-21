package io.github.dante1055dx.equivium.mixin;

import net.minecraft.world.level.entity.EntityLookup;
import net.minecraft.world.level.entity.LevelEntityGetterAdapter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * selector_type_index: the {@code EntityLookup} of the visible entities behind vanilla's {@code LevelEntityGetter} (the same one that
 * {@code get(EntityTypeTest, ...)} walks). Separate from the entity_collision_section_skip accessor: each fix can be turned off at startup without the other.
 */
@Mixin(LevelEntityGetterAdapter.class)
public interface EntityGetterVisibleAccessor {
    @Accessor("visibleEntities")
    EntityLookup<?> equivium$visibleEntities();
}
