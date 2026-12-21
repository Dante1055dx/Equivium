package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.SelectorTypeIndex;
import net.minecraft.core.Holder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collection;

/**
 * selector_type_index ({@link SelectorTypeIndex.TagCache}): {@code bindTags} is the only thing that changes the tags of a {@code Holder.Reference}
 * (it assigns an immutable Set; Forge 47.4.4 sources, Holder.java:206), and with that the answer of {@code EntityType.is(tag)}. When it finishes, it raises
 * the tag generation and the per-tag type lists already stored stop being valid. It happens when loading and reloading data, not on every tick.
 */
@Mixin(Holder.Reference.class)
public abstract class HolderReferenceTagUpdateMixin {
    @Inject(method = "bindTags", at = @At("RETURN"))
    private void equivium$onTagsBound(Collection<?> tags, CallbackInfo ci) {
        SelectorTypeIndex.tagsChanged();
    }
}
