package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.EntityBoxIndex;
import io.github.dante1055dx.equivium.fixes.EntityStripIndex;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;

/**
 * entity_box_index ({@link EntityBoxIndex}): the entity notifies its section when its box changes and at the very moment it is mounted or dismounted
 * (while mounted, its box is queried every time).
 */
@Mixin(Entity.class)
public abstract class EntityMixin implements EntityStripIndex.Indexed {
    @Shadow private AABB bb;
    @Shadow private Entity vehicle;

    @Unique private EntityStripIndex<?> equivium$stripIndex;
    @Unique private int equivium$slot;

    @Override
    @Nullable
    public EntityStripIndex<?> equivium$stripIndex() { return this.equivium$stripIndex; }

    @Override
    public int equivium$slot() { return this.equivium$slot; }

    @Override
    public void equivium$place(@Nullable EntityStripIndex<?> index, int slot) {
        this.equivium$stripIndex = index;
        this.equivium$slot = slot;
    }

    @Override
    @Nullable
    public AABB equivium$cachedBox() {
        return this.vehicle != null || EntityBoxIndex.boxChanged((Entity) (Object) this) ? null : this.bb;
    }

    @Inject(method = "setBoundingBox", at = @At("RETURN"))
    private void equivium$onBoxChanged(AABB box, CallbackInfo ci) {
        if (this.equivium$stripIndex != null && !EntityBoxIndex.withoutTrackingMoves()) this.equivium$stripIndex.update(this);
    }

    @Inject(method = "startRiding(Lnet/minecraft/world/entity/Entity;Z)Z",
            at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/Entity;vehicle:Lnet/minecraft/world/entity/Entity;", opcode = Opcodes.PUTFIELD,
                    shift = At.Shift.AFTER))
    private void equivium$onMounted(Entity newVehicle, boolean force, CallbackInfoReturnable<Boolean> cir) {
        if (this.equivium$stripIndex != null) this.equivium$stripIndex.update(this);
    }

    @Inject(method = "removeVehicle",
            at = @At(value = "FIELD", target = "Lnet/minecraft/world/entity/Entity;vehicle:Lnet/minecraft/world/entity/Entity;", opcode = Opcodes.PUTFIELD,
                    shift = At.Shift.AFTER))
    private void equivium$onDismounted(CallbackInfo ci) {
        if (this.equivium$stripIndex != null) this.equivium$stripIndex.update(this);
    }
}
