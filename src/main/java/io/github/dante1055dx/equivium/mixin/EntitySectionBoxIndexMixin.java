package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.EntityBoxIndex;
import io.github.dante1055dx.equivium.fixes.EntityStripIndex;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * entity_box_index ({@link EntityBoxIndex}): the section keeps the dimensions of its entities. {@code add} and {@code remove} are the only things that
 * change what it stores. Client sections do not keep them: that is known from the first entity that enters.
 */
@Mixin(EntitySection.class)
public abstract class EntitySectionBoxIndexMixin implements EntityBoxIndex.IndexedSection {
    @Shadow @Final private ClassInstanceMultiMap<EntityAccess> storage;

    @Unique private EntityStripIndex<Entity> equivium$boxIndex;

    @Override
    @SuppressWarnings("unchecked")
    public Iterable<Entity> equivium$list() { return (Iterable<Entity>) (Iterable<?>) this.storage; }

    @Override
    public int equivium$size() { return this.storage.size(); }

    @Inject(method = "add", at = @At("RETURN"))
    private void equivium$onEnter(EntityAccess entity, CallbackInfo ci) {
        if (!(entity instanceof Entity e) || e.level().isClientSide) return;
        if (this.equivium$boxIndex == null) {
            if (this.storage.size() != 1) return;
            this.equivium$boxIndex = EntityBoxIndex.create();
        }
        this.equivium$boxIndex.add(e);
    }

    @Inject(method = "remove", at = @At("RETURN"))
    private void equivium$onLeave(EntityAccess entity, CallbackInfoReturnable<Boolean> cir) {
        if (this.equivium$boxIndex != null && cir.getReturnValueZ()) this.equivium$boxIndex.remove(entity);
    }

    @Inject(method = "getEntities(Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)Lnet/minecraft/util/AbortableIterationConsumer$Continuation;",
            at = @At("HEAD"), cancellable = true)
    @SuppressWarnings("unchecked")
    private void equivium$find(AABB box, AbortableIterationConsumer<?> consumer, CallbackInfoReturnable<AbortableIterationConsumer.Continuation> cir) {
        var result = EntityBoxIndex.find(this, this.equivium$boxIndex, box, (AbortableIterationConsumer<Entity>) consumer);
        if (result != null) cir.setReturnValue(result);
    }

    @Inject(method = "getEntities(Lnet/minecraft/world/level/entity/EntityTypeTest;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/util/AbortableIterationConsumer;)Lnet/minecraft/util/AbortableIterationConsumer$Continuation;",
            at = @At("HEAD"), cancellable = true)
    @SuppressWarnings("unchecked")
    private void equivium$findByType(EntityTypeTest<?, ?> type, AABB box, AbortableIterationConsumer<?> consumer,
                                     CallbackInfoReturnable<AbortableIterationConsumer.Continuation> cir) {
        var result = EntityBoxIndex.find(this, this.equivium$boxIndex, (EntityTypeTest<Entity, Entity>) type, box, (AbortableIterationConsumer<Entity>) consumer);
        if (result != null) cir.setReturnValue(result);
    }
}
