package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.IndexedSelector;
import io.github.dante1055dx.equivium.fixes.SelectorScoreIndex;
import io.github.dante1055dx.equivium.fixes.SelectorTypeIndex;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.Predicate;

/**
 * selector_type_index ({@link SelectorTypeIndex}): {@code addEntities} without a box (no distance or volume) searches through the type index. With a
 * box, vanilla keeps control (it walks by sections; that is where Pehkui changes each entity's box). The parser sets the tag when it builds the selector.
 * selector_score_index ({@link SelectorScoreIndex}): with no type (the type test is the one that accepts everything) and no tag, and with {@code scores=}
 * as the first option, it searches through the score owners of its objective.
 */
@Mixin(EntitySelector.class)
public abstract class EntitySelectorMixin implements IndexedSelector {
    @Shadow
    @Final
    private static EntityTypeTest<Entity, ?> ANY_TYPE;
    @Shadow
    @Final
    @Nullable
    private AABB aabb;
    @Shadow
    @Final
    private EntityTypeTest<Entity, ?> type;
    @Unique
    @Nullable
    private TagKey<EntityType<?>> equivium$typeTag;
    @Unique
    @Nullable
    private String[] equivium$scoreObjectives;

    @Shadow
    private int getResultLimit() { throw new AssertionError(); }

    @Inject(method = "addEntities", at = @At("HEAD"), cancellable = true)
    private void equivium$byType(List<Entity> entities, ServerLevel level, Vec3 position, Predicate<Entity> filter, CallbackInfo ci) {
        if (this.aabb != null) return;
        int limit = this.getResultLimit();
        if (SelectorTypeIndex.add(this.type, this.equivium$typeTag, entities, level, filter, limit)
                || (this.equivium$scoreObjectives != null && this.equivium$typeTag == null && this.type == ANY_TYPE
                && SelectorScoreIndex.add(this.equivium$scoreObjectives, entities, level, filter, limit))) ci.cancel();
    }

    @Override
    public void equivium$typeTag(@Nullable TagKey<EntityType<?>> tag) { this.equivium$typeTag = tag; }

    @Override
    @Nullable
    public TagKey<EntityType<?>> equivium$typeTag() { return this.equivium$typeTag; }

    @Override
    public void equivium$scoreObjectives(@Nullable String[] objectives) { this.equivium$scoreObjectives = objectives; }

    @Override
    @Nullable
    public String[] equivium$scoreObjectives() { return this.equivium$scoreObjectives; }
}
