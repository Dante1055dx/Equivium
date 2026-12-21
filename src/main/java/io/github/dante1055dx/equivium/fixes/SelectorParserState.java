package io.github.dante1055dx.equivium.fixes;

import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;

import javax.annotation.Nullable;

/**
 * What the {@code EntitySelectorParser} mixin adds: whether the selector is an {@code @e}, how many options it has read so far, the type tag of the
 * first option if it was one (selector_type_index) and the objectives of its {@code scores=} if it was the first option (selector_score_index).
 */
public interface SelectorParserState {
    boolean equivium$isAtE();

    /** Adds one option and returns how many there were before it. */
    int equivium$nextOption();

    void equivium$typeTagFirst(TagKey<EntityType<?>> tag);

    @Nullable
    TagKey<EntityType<?>> equivium$typeTagFirst();

    void equivium$scoresFirst(String[] objectives);

    @Nullable
    String[] equivium$scoresFirst();
}
