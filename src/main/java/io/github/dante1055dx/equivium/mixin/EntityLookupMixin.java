package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.EntityTypeIndex;
import io.github.dante1055dx.equivium.fixes.SelectorScoreIndex;
import io.github.dante1055dx.equivium.fixes.SelectorTypeIndex;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.objects.Reference2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntityLookup;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.UUID;

/**
 * selector_type_index ({@link SelectorTypeIndex}): the entities of each type, in insertion order and with their insertion number. {@code add} and
 * {@code remove} are the only things that change {@code byId} and {@code byUuid} (Forge 47.4.4 sources; no mixin in the pack touches this class,
 * checked 2026-12-04). An insertion only counts if vanilla made it ({@code byUuid} holds THAT entity: a repeated UUID does not get in); the insertion
 * number grows with each one, so insertion order is the order of {@code byId}. If anything leaves the index different from {@code byId} (a different
 * count), the lookup falls back to vanilla. It is always maintained, even if the mode changes at runtime. Since 0.1.6, it also keeps a version that
 * rises with every insertion and removal (selector_tag_candidate_cache) and, separately, the entities of a class that changes
 * {@code getScoreboardName()} (selector_score_index).
 */
@Mixin(EntityLookup.class)
public abstract class EntityLookupMixin<T extends EntityAccess> implements EntityTypeIndex {
    @Shadow
    @Final
    private Int2ObjectMap<T> byId;
    @Shadow
    @Final
    private Map<UUID, T> byUuid;
    @Unique
    private final Reference2ObjectOpenHashMap<EntityType<?>, Reference2LongLinkedOpenHashMap<Object>> equivium$byType = new Reference2ObjectOpenHashMap<>();
    @Unique
    private final Reference2LongLinkedOpenHashMap<Object> equivium$ownTypeEntities = new Reference2LongLinkedOpenHashMap<>();
    @Unique
    private final Reference2ObjectOpenHashMap<TagKey<EntityType<?>>, SelectorTypeIndex.TagCache> equivium$byTag = new Reference2ObjectOpenHashMap<>();
    @Unique
    private final Reference2LongLinkedOpenHashMap<Object> equivium$ownName = new Reference2LongLinkedOpenHashMap<>();
    @Unique
    private long equivium$insertions;
    @Unique
    private int equivium$indexedCount;
    @Unique
    private long equivium$version;

    @Inject(method = "add", at = @At("RETURN"))
    private void equivium$onAdd(T entity, CallbackInfo ci) {
        if (!(entity instanceof Entity e) || this.byUuid.get(entity.getUUID()) != entity) return;
        Reference2LongLinkedOpenHashMap<Object> m = SelectorTypeIndex.ownType(e) ? this.equivium$ownTypeEntities
                : this.equivium$byType.computeIfAbsent(e.getType(), type -> new Reference2LongLinkedOpenHashMap<>());
        if (!m.containsKey(entity)) {
            long insertionNumber = this.equivium$insertions++;
            m.put(entity, insertionNumber);
            if (SelectorScoreIndex.ownName(e)) this.equivium$ownName.put(entity, insertionNumber);
            this.equivium$indexedCount++;
            this.equivium$version++;
        }
    }

    @Inject(method = "remove", at = @At("RETURN"))
    private void equivium$onRemove(T entity, CallbackInfo ci) {
        if (!(entity instanceof Entity e)) return;
        Reference2LongLinkedOpenHashMap<Object> m = SelectorTypeIndex.ownType(e) ? this.equivium$ownTypeEntities : this.equivium$byType.get(e.getType());
        if (m != null && m.containsKey(entity)) {
            m.removeLong(entity);
            this.equivium$ownName.removeLong(entity);
            this.equivium$indexedCount--;
            this.equivium$version++;
        }
    }

    @Override
    public Reference2LongLinkedOpenHashMap<Object> equivium$ofType(EntityType<?> type) { return this.equivium$byType.get(type); }

    @Override
    public Map<EntityType<?>, Reference2LongLinkedOpenHashMap<Object>> equivium$types() { return this.equivium$byType; }

    @Override
    public Reference2LongLinkedOpenHashMap<Object> equivium$ownType() { return this.equivium$ownTypeEntities; }

    @Override
    public Map<TagKey<EntityType<?>>, SelectorTypeIndex.TagCache> equivium$byTag() { return this.equivium$byTag; }

    @Override
    public boolean equivium$upToDate() { return this.equivium$indexedCount == this.byId.size(); }

    @Override
    public int equivium$count() { return this.byId.size(); }

    @Override
    public Iterable<?> equivium$all() { return this.byId.values(); }

    @Override
    public long equivium$version() { return this.equivium$version; }

    @Override
    public Reference2LongLinkedOpenHashMap<Object> equivium$ownName() { return this.equivium$ownName; }

    @Override
    public Object equivium$byUuid(UUID uuid) { return this.byUuid.get(uuid); }

    @Override
    public long equivium$insertionIndexOf(Object entity) {
        if (!(entity instanceof Entity e)) return -1;
        Reference2LongLinkedOpenHashMap<Object> m = SelectorTypeIndex.ownType(e) ? this.equivium$ownTypeEntities : this.equivium$byType.get(e.getType());
        return m != null && m.containsKey(entity) ? m.getLong(entity) : -1;
    }
}
