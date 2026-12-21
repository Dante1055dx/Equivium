package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.SelectorScoreIndex;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Score;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * selector_score_index ({@link SelectorScoreIndex}): every score is created in this constructor, the only one of {@code Score} (vanilla only calls it
 * from {@code Scoreboard.getOrCreatePlayerScore}, also when loading the scoreboard); its owner enters the set of its objective.
 */
@Mixin(Score.class)
public abstract class ScoreMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void equivium$onCreated(Scoreboard scoreboard, Objective objective, String owner, CallbackInfo ci) {
        SelectorScoreIndex.onCreated(objective, owner);
    }
}
