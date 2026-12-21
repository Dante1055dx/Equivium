package io.github.dante1055dx.equivium.fixes;

import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;

/**
 * What the {@code Objective} mixin adds (selector_score_index): the names of those that have had a score in this objective. Each
 * {@code new Score(…, objective, owner)} adds one, and it leaves when the score or the objective is deleted: there may be extras (vanilla's
 * filter discards them), but never a missing one that has a score. Only the thread of its table.
 */
public interface ObjectiveOwners {
    ObjectOpenHashSet<String> equivium$owners();
}
