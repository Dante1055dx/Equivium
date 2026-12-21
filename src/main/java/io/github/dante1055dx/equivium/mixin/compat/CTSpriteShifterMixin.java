package io.github.dante1055dx.equivium.mixin.compat;

import io.github.dante1055dx.equivium.fixes.compat.CreateTextureRaces;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Map;

/** create_texture_race_fix ({@link CreateTextureRaces}). */
@Pseudo
@Mixin(targets = "com.simibubi.create.foundation.block.connected.CTSpriteShifter", remap = false)
public abstract class CTSpriteShifterMixin {
    @Redirect(method = "getCT", remap = false, at = @At(value = "INVOKE", remap = false, target = "Ljava/util/Map;containsKey(Ljava/lang/Object;)Z"))
    private static boolean equivium$esta(Map<Object, Object> table, Object key) {
        synchronized (CreateTextureRaces.LOCK) {
            return table.containsKey(key);
        }
    }

    @Redirect(method = "getCT", remap = false, at = @At(value = "INVOKE", remap = false, target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;"))
    private static Object equivium$leer(Map<Object, Object> table, Object key) {
        synchronized (CreateTextureRaces.LOCK) {
            return table.get(key);
        }
    }

    @Redirect(method = "getCT", remap = false, at = @At(value = "INVOKE", remap = false, target = "Ljava/util/Map;put(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"))
    private static Object equivium$guardar(Map<Object, Object> table, Object key, Object value) {
        synchronized (CreateTextureRaces.LOCK) {
            return table.put(key, value);
        }
    }
}
