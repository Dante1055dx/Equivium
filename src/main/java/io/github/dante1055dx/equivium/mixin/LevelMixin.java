package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.EntityCollisions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import javax.annotation.Nullable;
import java.util.List;

/**
 * entity_collision_section_skip ({@link EntityCollisions}): Level does not declare {@code getEntityCollisions}; it inherits the default one from
 * EntityGetter (via CommonLevelAccessor). This mixin adds it to Level; ServerLevel inherits it and ClientLevel overrides it with its own (Flerovium). It
 * implements LevelAccessor so that reobfuscation renames it to its SRG name ({@code m_183134_}), as Radium does with {@code noCollision}.
 */
@Mixin(Level.class)
public abstract class LevelMixin implements LevelAccessor {
    @Shadow
    protected abstract LevelEntityGetter<Entity> getEntities();

    @Override
    public List<VoxelShape> getEntityCollisions(@Nullable Entity entity, AABB box) {
        return EntityCollisions.collisions((Level) (Object) this, this.getEntities(), entity, box);
    }
}
