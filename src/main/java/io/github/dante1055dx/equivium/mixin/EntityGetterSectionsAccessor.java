package io.github.dante1055dx.equivium.mixin;

import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.LevelEntityGetterAdapter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** entity_collision_section_skip: the section storage behind vanilla's {@code LevelEntityGetter} (the same one that {@code get(AABB, ...)} walks). */
@Mixin(LevelEntityGetterAdapter.class)
public interface EntityGetterSectionsAccessor {
    @Accessor("sectionStorage")
    EntitySectionStorage<?> equivium$sections();
}
