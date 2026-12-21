package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.SelectorScoreIndex;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;

/**
 * selector_score_index ({@link SelectorScoreIndex}): the two ways in which vanilla deletes scores ({@code resetPlayerScore}, which {@code entityRemoved}
 * also uses, and {@code removeObjective}); on return, the owner leaves the sets where it no longer has a score. It only cleans up: if something deletes
 * through another path, the name is left over and vanilla's filter discards it.
 */
@Mixin(Scoreboard.class)
public abstract class ScoreboardMixin {
    @Inject(method = "resetPlayerScore", at = @At("RETURN"))
    private void equivium$onReset(String owner, @Nullable Objective objective, CallbackInfo ci) {
        SelectorScoreIndex.onRemoved((Scoreboard) (Object) this, owner, objective);
    }

    @Inject(method = "removeObjective", at = @At("RETURN"))
    private void equivium$onObjectiveRemoved(Objective objective, CallbackInfo ci) {
        SelectorScoreIndex.onObjectiveRemoved(objective);
    }
}
