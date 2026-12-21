package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.TagLookup;
import net.minecraft.tags.TagKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** direct_tag_lookup ({@link TagLookup}): the number of each tag. */
@Mixin(TagKey.class)
public abstract class TagKeyMixin implements TagLookup.IndexedTag {
    @Unique
    private int equivium$index;

    @Override
    public int equivium$index() { return equivium$index; }

    @Override
    public void equivium$index(int index) { equivium$index = index; }
}
