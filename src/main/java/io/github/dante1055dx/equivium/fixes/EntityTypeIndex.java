package io.github.dante1055dx.equivium.fixes;

import it.unimi.dsi.fastutil.objects.Reference2LongLinkedOpenHashMap;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;

/**
 * What the {@code EntityLookup} mixin adds (selector_type_index): the entities of each type in the order they were added (the same order in which vanilla
 * iterates them, because {@code byId} is a map linked in insertion order), each with its insertion number so that several types can be merged in that
 * order. Entities of a class that overrides {@code getType()} are kept apart, in {@link #equivium$ownType()}: their type may differ from the one they
 * were added with and is checked on every search.
 */
public interface EntityTypeIndex {
    /** Those of that type (without the own-type ones), in insertion order, with their insertion number; null if there never was one. */
    @Nullable
    Reference2LongLinkedOpenHashMap<Object> equivium$ofType(EntityType<?> type);

    /** Every type that ever had an entity (without the own-type ones), with its entities; there may be empty lists. */
    Map<EntityType<?>, Reference2LongLinkedOpenHashMap<Object>> equivium$types();

    /** Those of a class that overrides {@code getType()}, in insertion order, with their insertion number. */
    Reference2LongLinkedOpenHashMap<Object> equivium$ownType();

    /** Per tag, the stored list of the types of this index that are in it ({@link SelectorTypeIndex.TagCache}); server thread only. */
    Map<TagKey<EntityType<?>>, SelectorTypeIndex.TagCache> equivium$byTag();

    /** Does the index hold the same entities as vanilla? (index count = size of {@code byId}). */
    boolean equivium$upToDate();

    /** How many vanilla has ({@code byId}). */
    int equivium$count();

    /** All of them, in vanilla order ({@code byId}): for CHECK. */
    Iterable<?> equivium$all();

    /** Goes up with every addition and removal in the index: a list built with the same version holds the same entities (selector_tag_candidate_cache). */
    long equivium$version();

    /**
     * Those of a class that overrides {@code getScoreboardName()} (players among them), in insertion order, with their insertion number: their name in
     * the scoreboard is not their UUID and selector_score_index always checks them.
     */
    Reference2LongLinkedOpenHashMap<Object> equivium$ownName();

    /** The entity with that UUID in this store (vanilla's {@code byUuid}), or null. */
    @Nullable
    Object equivium$byUuid(UUID uuid);

    /** Its insertion number, or -1 if it is not in the index. */
    long equivium$insertionIndexOf(Object thing);
}
