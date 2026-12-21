package io.github.dante1055dx.equivium.mixin.compat;

import io.github.dante1055dx.equivium.fixes.compat.CreateTextureRaces;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** create_texture_race_fix ({@link CreateTextureRaces}). */
@Pseudo
@Mixin(targets = "net.createmod.catnip.render.StitchedSprite", remap = false)
public abstract class StitchedSpriteMixin {
    @Redirect(method = "<init>", remap = false, at = @At(value = "INVOKE", remap = false, target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"))
    private Object equivium$lista(Map<Object, Object> all, Object atlas, Function<Object, Object> factory) {
        CreateTextureRaces.count();
        synchronized (CreateTextureRaces.LOCK) {
            return all.computeIfAbsent(atlas, factory);
        }
    }

    @Redirect(method = "<init>", remap = false, at = @At(value = "INVOKE", remap = false, target = "Ljava/util/List;add(Ljava/lang/Object;)Z"))
    private boolean equivium$anotar(List<Object> list, Object texture) {
        synchronized (CreateTextureRaces.LOCK) {
            return list.add(texture);
        }
    }
}
