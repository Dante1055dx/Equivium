package io.github.dante1055dx.equivium.fixes;

import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;

import javax.annotation.Nullable;

/**
 * What the {@code EntitySelector} mixin adds: the type tag of its first option, if it was one (selector_type_index), and the objectives of its
 * {@code scores=} if it was the first option (selector_score_index).
 */
public interface IndexedSelector {
    void equivium$typeTag(@Nullable TagKey<EntityType<?>> tag);

    @Nullable
    TagKey<EntityType<?>> equivium$typeTag();

    void equivium$scoreObjectives(@Nullable String[] objectives);

    @Nullable
    String[] equivium$scoreObjectives();
}
