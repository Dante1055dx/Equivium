package io.github.dante1055dx.equivium.mixin;

import com.mojang.brigadier.StringReader;
import io.github.dante1055dx.equivium.fixes.SelectorParserState;
import io.github.dante1055dx.equivium.fixes.IndexedSelector;
import io.github.dante1055dx.equivium.fixes.SelectorTypeIndex;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;

/**
 * selector_type_index ({@link SelectorTypeIndex}): whether the selector is an {@code @e} (on entering {@code parseSelector} the reader is at the
 * letter; Forge's own selectors exit earlier and do not pass through here), how many options it carries and the type tag of the first one, which is passed
 * on to the {@code EntitySelector} that {@code getSelector} builds; also the objectives of a {@code scores=} that is the first option (selector_score_index).
 * Pehkui and Fabric API also put mixins here: only their own fields and new options.
 */
@Mixin(EntitySelectorParser.class)
public abstract class EntitySelectorParserMixin implements SelectorParserState {
    @Shadow
    @Final
    private StringReader reader;
    @Unique
    private boolean equivium$atESelector;
    @Unique
    private int equivium$optionCount;
    @Unique
    @Nullable
    private TagKey<EntityType<?>> equivium$tag;
    @Unique
    @Nullable
    private String[] equivium$scoresFirstObjectives;

    @Inject(method = "parseSelector", at = @At("HEAD"))
    private void equivium$detectAtE(CallbackInfo ci) {
        this.equivium$atESelector = this.reader.canRead() && this.reader.peek() == 'e';
    }

    @Inject(method = "getSelector", at = @At("RETURN"))
    private void equivium$onBuilt(CallbackInfoReturnable<EntitySelector> cir) {
        if (!(cir.getReturnValue() instanceof IndexedSelector s)) return;
        if (this.equivium$tag != null) s.equivium$typeTag(this.equivium$tag);
        if (this.equivium$scoresFirstObjectives != null) s.equivium$scoreObjectives(this.equivium$scoresFirstObjectives);
    }

    @Override
    public boolean equivium$isAtE() { return this.equivium$atESelector; }

    @Override
    public int equivium$nextOption() { return this.equivium$optionCount++; }

    @Override
    public void equivium$typeTagFirst(TagKey<EntityType<?>> tag) { this.equivium$tag = tag; }

    @Override
    @Nullable
    public TagKey<EntityType<?>> equivium$typeTagFirst() { return this.equivium$tag; }

    @Override
    public void equivium$scoresFirst(String[] objectives) { this.equivium$scoresFirstObjectives = objectives; }

    @Override
    @Nullable
    public String[] equivium$scoresFirst() { return this.equivium$scoresFirstObjectives; }
}
