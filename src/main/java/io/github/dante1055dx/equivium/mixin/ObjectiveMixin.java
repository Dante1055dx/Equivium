package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.ObjectiveOwners;
import io.github.dante1055dx.equivium.fixes.SelectorScoreIndex;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import net.minecraft.world.scores.Objective;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** selector_score_index ({@link SelectorScoreIndex}): the set of owners of each objective. No mod in the pack puts mixins in Objective. */
@Mixin(Objective.class)
public abstract class ObjectiveMixin implements ObjectiveOwners {
    @Unique
    private final ObjectOpenHashSet<String> equivium$owners = new ObjectOpenHashSet<>();

    @Override
    public ObjectOpenHashSet<String> equivium$owners() { return this.equivium$owners; }
}
