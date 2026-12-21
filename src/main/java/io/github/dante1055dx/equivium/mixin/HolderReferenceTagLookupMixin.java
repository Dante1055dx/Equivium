package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.TagLookup;
import net.minecraft.core.Holder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** direct_tag_lookup ({@link TagLookup}): the table of each holder; the code that uses it is put in place by {@code ModPatches.tagLookup}. */
@Mixin(Holder.Reference.class)
public abstract class HolderReferenceTagLookupMixin implements TagLookup.TagHolder {
    @Unique
    private TagLookup.TagTable equivium$tagTable;

    @Override
    public TagLookup.TagTable equivium$tagTable() { return equivium$tagTable; }

    @Override
    public void equivium$tagTable(TagLookup.TagTable table) { equivium$tagTable = table; }
}
