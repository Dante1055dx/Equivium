package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.SelectorTypeIndex;
import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import net.minecraft.commands.arguments.selector.options.EntitySelectorOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * selector_type_index ({@link SelectorTypeIndex}): {@code parseOptions} asks {@code get} for each option by name and then reads it; when {@code get}
 * returns (the option exists and can be used) it is counted and, if it is "type", its value is inspected in a copy of the reader. It changes nothing of
 * what vanilla does. Pehkui only adds options and touches the "nbt" filter; nobody else puts mixins in {@code get} (refmaps, 2026-12-04).
 */
@Mixin(EntitySelectorOptions.class)
public abstract class EntitySelectorOptionsMixin {
    @Inject(method = "get", at = @At("RETURN"))
    private static void equivium$onRequested(EntitySelectorParser parser, String name, int cursor,
                                        CallbackInfoReturnable<EntitySelectorOptions.Modifier> cir) {
        SelectorTypeIndex.onOptionRequested(parser, name);
    }
}
