package io.github.dante1055dx.equivium.fixes;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import io.github.dante1055dx.equivium.mixin.EntityGetterVisibleAccessor;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.Reference2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2LongMap;
import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.level.entity.LevelEntityGetterAdapter;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import java.util.function.ObjLongConsumer;
import java.util.function.Predicate;

/**
 * selector_type_index: an {@code @e[...]} with no distance or volume, in vanilla (Forge 47.4.4, sources), goes through
 * {@code EntitySelector.addEntities} → {@code ServerLevel.getEntities(test, filter, list, limit)} → {@code EntityLookup.getEntities}, which
 * traverses ALL the visible entities of the world ({@code byId}, a linked map: insertion order) and, in each loaded world, tests them one by one.
 * Incendium 5.3.5 does this about 9 times per tick ({@code incendium:clocks/main}): 9-13 % of the server thread in the normal world
 * and 4.6 % with 200 enemies.
 * <p>
 * Each {@code EntityLookup} keeps its entities by type separately, in insertion order and with their insertion number ({@link EntityTypeIndex}); those of a
 * class that changes {@code getType()} go in a list of their own and their type is checked on every search. Two cases, both identical to vanilla:
 * <ul>
 * <li>Exact type ({@code @e[type=blaze]}): vanilla already filters with {@code EntityType.tryCast} ({@code getType() == type}) BEFORE the selector's
 * filter, so the filter runs over the same entities and in the same order: those of that type, in insertion order.</li>
 * <li>Type tag ({@code @e[type=#incendium:mobs]}): only if it is the FIRST option of an {@code @e} without "!". Vanilla's filter is "alive" AND
 * "its type is in the tag" AND the rest (all with {@code Predicate.and}): no entity of another type passes, and for those vanilla only evaluates
 * {@code isAlive} and the tag, which change nothing. If the tag were not the first option, a {@code predicate=} that consumes the world's randomness
 * could come before it: so vanilla is followed in that case. The entities of the tag's types are merged by insertion number: vanilla's order.</li>
 * </ul>
 * It falls back to vanilla: OFF; selectors with a box (distance or volume: they already traverse by sections); no type or tag; an entity storage that
 * is not vanilla's; or an index that does not count the same entities as {@code byId}. CHECK compares the index's candidate list
 * with vanilla's (those of {@code byId} whose type matches, in its order), object by object, and lets vanilla give the result: it does not evaluate
 * the selector's filter twice (a {@code predicate=} with randomness would give something else the second time). Negative control: in CHECK and with
 * {@code -Dequivium.control.selector_type_index=true}, the last candidate is removed from the index's list.
 */
public final class SelectorTypeIndex {
    private static final Fix FIX = Fixes.SELECTOR_TYPE_INDEX;
    private static final LongAdder CANDIDATES = new LongAdder(), VIA_VANILLA = new LongAdder(), MISALIGNED = new LongAdder(),
            TAG_FIRST = new LongAdder(), TAG_NOT_FIRST = new LongAdder();
    private static final Set<String> OWN_TYPE = ConcurrentHashMap.newKeySet();
    private static volatile boolean negativeControl;
    /** Goes up when each {@code Holder.Reference.bindTags} finishes (loading or reloading data): the per-tag type lists ({@link TagCache}) expire. */
    private static final AtomicInteger TAG_GENERATION = new AtomicInteger();
    private static final LongAdder TAG_CACHE_USED = new LongAdder(), TAG_CACHE_REBUILT = new LongAdder();
    /** selector_tag_candidate_cache: each tag's merge is reused while the index does not change ({@link #tagMix}). */
    private static final Fix CACHED = Fixes.SELECTOR_TAG_CANDIDATE_CACHE;
    private static volatile boolean cachedControl;

    static {
        FIX.extra = SelectorTypeIndex::extra;
    }

    private SelectorTypeIndex() {}

    /** {@code Entity.getType} by its in-game name (SRG in the installed game; the Mojang name in the development environment). */
    private static final class Methods {
        static final OverrideClassifier OWN_TYPE_CLASSIFIER = new OverrideClassifier(Entity.class,
                ObfuscationReflectionHelper.findMethod(Entity.class, "m_6095_").getName(), c -> OWN_TYPE.add(c.getName()));
    }

    /** Does its class change {@code getType()}? Used by the index on every add and remove; on an error, yes (own list: it is always checked). */
    public static boolean ownType(Entity e) {
        try {
            return Methods.OWN_TYPE_CLASSIFIER.overrides(e.getClass());
        } catch (RuntimeException | LinkageError err) {
            FIX.recordFailure(err);
            return true;
        }
    }

    /** Once per server tick: the test harness changes the mode and the negative control at runtime. */
    public static void reread() {
        FIX.reread();
        negativeControl = SystemProperties.flag("control.selector_type_index");
        CACHED.reread();
        cachedControl = SystemProperties.flag("control.selector_tag_candidate_cache");
    }

    /** The value of a "type" option: "!" (inverted), "#" (tag) and the id, read the way vanilla reads them. */
    record TypeRead(boolean inverted, boolean tag, String id) {}

    /**
     * Reads the value of "type" from right after the option name, on a COPY of the reader (the game's does not move), with the same
     * steps as vanilla: {@code parseOptions} (whitespace, "=", whitespace), {@code shouldInvertValue}, {@code isTag} and {@code ResourceLocation.read}.
     * Null if it cannot be read: then vanilla's parser fails just the same and there is no selector.
     */
    @Nullable
    static TypeRead readType(StringReader gameReader) {
        StringReader r = new StringReader(gameReader);
        try {
            r.skipWhitespace();
            if (!r.canRead() || r.peek() != '=') return null;
            r.skip();
            r.skipWhitespace();
            boolean inverted = false, tag = false;
            r.skipWhitespace();
            if (r.canRead() && r.peek() == '!') {
                r.skip();
                r.skipWhitespace();
                inverted = true;
            }
            r.skipWhitespace();
            if (r.canRead() && r.peek() == '#') {
                r.skip();
                r.skipWhitespace();
                tag = true;
            }
            return new TypeRead(inverted, tag, ResourceLocation.read(r).toString());
        } catch (CommandSyntaxException | RuntimeException e) {
            return null;
        }
    }

    /**
     * {@code EntitySelectorOptions.get} returned the option "name" of this parser: it is counted and, if it is the first of an {@code @e} and it is
     * "type=#tag" or "scores=", it is recorded (selector_type_index and selector_score_index).
     */
    public static void onOptionRequested(EntitySelectorParser parser, String name) {
        try {
            if (!(parser instanceof SelectorParserState p)) return;
            int optionIndex = p.equivium$nextOption();
            if ("scores".equals(name)) {
                if (optionIndex == 0 && p.equivium$isAtE()) SelectorScoreIndex.onScoreRequested(parser.getReader(), p);
                return;
            }
            if (!"type".equals(name)) return;
            TypeRead read = readType(parser.getReader());
            if (read == null || read.inverted() || !read.tag()) return;
            if (optionIndex != 0 || !p.equivium$isAtE()) {
                TAG_NOT_FIRST.increment();
                return;
            }
            ResourceLocation id = ResourceLocation.tryParse(read.id());
            if (id == null) return;
            TAG_FIRST.increment();
            p.equivium$typeTagFirst(TagKey.create(Registries.ENTITY_TYPE, id));
        } catch (RuntimeException | LinkageError e) {
            FIX.recordFailure(e);
        }
    }

    /**
     * {@code EntitySelector.addEntities} without a box. True if it was resolved with the index (vanilla does not run); false if vanilla goes on (OFF,
     * CHECK, no type or tag, or no usable index). The selector's filter is evaluated outside the try: if it throws, it throws just as in vanilla
     * and at the same point.
     */
    public static boolean add(EntityTypeTest<Entity, ?> test, @Nullable TagKey<EntityType<?>> tag, List<Entity> list, ServerLevel level,
                                  Predicate<Entity> filter, int limit) {
        Mode mode = FIX.mode();
        if (mode == Mode.OFF) return false;
        EntityType<?> type = test instanceof EntityType<?> t && t.getClass() == EntityType.class ? t : null;
        if ((type == null && tag == null) || list.size() >= limit) return false;
        EntityTypeIndex typeIndex;
        List<Entity> candidates;
        try {
            typeIndex = index(level);
            if (typeIndex == null) {
                VIA_VANILLA.increment();
                return false;
            }
            candidates = candidates(typeIndex, type, tag);
        } catch (RuntimeException | LinkageError e) {
            FIX.recordFailure(e);
            return false;
        }
        FIX.runs.increment();
        CANDIDATES.add(candidates.size());
        FIX.skips.add(Math.max(0, typeIndex.equivium$count() - candidates.size()));
        if (mode == Mode.CHECK) {
            check(typeIndex, type, tag, candidates);
            return false;
        }
        for (Entity e : candidates) {
            if (filter.test(e)) {
                list.add(e);
                if (list.size() >= limit) break;
            }
        }
        return true;
    }

    /** The index of that world if it is vanilla's storage and up to date; null if not (then, vanilla). */
    @Nullable
    static EntityTypeIndex index(ServerLevel level) {
        LevelEntityGetter<Entity> getter = level.getEntities();
        if (getter == null || getter.getClass() != LevelEntityGetterAdapter.class) return null;
        if (!(((EntityGetterVisibleAccessor) getter).equivium$visibleEntities() instanceof EntityTypeIndex i)) return null;
        if (!i.equivium$upToDate()) {
            MISALIGNED.increment();
            return null;
        }
        return i;
    }

    /**
     * The entities that vanilla could accept (those of that type or of a type in the tag), in vanilla's order. For the tag, {@code type.is(tag)}
     * is asked of each type present: it is the same call that vanilla's filter makes for each entity ({@code getType().is(tag)};
     * outside the own list, {@code getType()} is the type at insertion), so it does not depend on how the tag's contents are read.
     */
    private static List<Entity> candidates(EntityTypeIndex typeIndex, @Nullable EntityType<?> type, @Nullable TagKey<EntityType<?>> tag) {
        List<Reference2LongLinkedOpenHashMap<Object>> maps = new ArrayList<>();
        TagCache cache = null;
        Mix mix = null;
        if (type != null) {
            addMap(maps, typeIndex.equivium$ofType(type));
        } else if (tag != null) {
            cache = tagCache(typeIndex, tag);
            mix = tagMix(typeIndex, cache);
            if (mix == null) {
                for (Reference2LongLinkedOpenHashMap<Object> m : cache.maps) addMap(maps, m);
            }
        }
        Reference2LongLinkedOpenHashMap<Object> own = typeIndex.equivium$ownType();
        if (!own.isEmpty()) {
            // The new map only if any matches.
            Reference2LongLinkedOpenHashMap<Object> matching = null;
            for (ObjectIterator<Reference2LongMap.Entry<Object>> it = own.reference2LongEntrySet().fastIterator(); it.hasNext(); ) {
                Reference2LongMap.Entry<Object> en = it.next();
                if (matchesWithCache((Entity) en.getKey(), type, tag, cache)) {
                    if (matching == null) matching = new Reference2LongLinkedOpenHashMap<>();
                    matching.put(en.getKey(), en.getLongValue());
                }
            }
            if (mix != null && matching != null) return asEntities(mix.with(matching));
            addMap(maps, matching);
        }
        if (mix != null) return asEntities(mix.list());
        List<Entity> output = new ArrayList<>();
        inOrder(maps, o -> output.add((Entity) o));
        return output;
    }

    /** The index keys are entities (the mixin only registers {@code Entity}): the list is passed as is, without copying. */
    @SuppressWarnings("unchecked")
    private static List<Entity> asEntities(List<Object> keys) { return (List<Entity>) (List<?>) keys; }

    /**
     * selector_tag_candidate_cache: the entities of the tag's types, merged by insertion number. With ON the saved merge is reused while the
     * index version is the same (with no adds or removals, the maps did not change; the tag's type list is already controlled by {@link TagCache}).
     * With CHECK it is merged again every time, compared with the saved one if that is valid, and the new one is returned. Null with OFF (the
     * usual merge, together with those of own type).
     */
    @Nullable
    private static Mix tagMix(EntityTypeIndex typeIndex, TagCache cache) {
        Mode mode = CACHED.mode();
        if (mode == Mode.OFF) return null;
        CACHED.runs.increment();
        long version = typeIndex.equivium$version();
        Mix old = cache.mix;
        if (old != null && old.version == version) {
            if (mode == Mode.ON) {
                CACHED.skips.increment();
                return old;
            }
            Mix fresh = Mix.of(cache.maps, version);
            checkMix(old, fresh);
            return fresh;
        }
        Mix fresh = Mix.of(cache.maps, version);
        cache.mix = fresh;
        return fresh;
    }

    private static void checkMix(Mix saved, Mix fresh) {
        try {
            List<Object> actual = saved.list();
            if (cachedControl && !actual.isEmpty()) actual = actual.subList(0, actual.size() - 1);
            CACHED.comparisons.increment();
            String diff = EntityCollisions.compareByIdentity(fresh.list(), actual);
            if (diff != null) CACHED.mismatch(diff);
        } catch (RuntimeException | LinkageError e) {
            CACHED.recordFailure(e);
        }
    }

    /** A merge by insertion number: the keys and their numbers, in order, and the index version it was built with. It is never modified. */
    static final class Mix {
        final Object[] keys;
        final long[] insertions;
        final long version;

        private Mix(Object[] keys, long[] insertions, long version) {
            this.keys = keys;
            this.insertions = insertions;
            this.version = version;
        }

        static Mix of(List<Reference2LongLinkedOpenHashMap<Object>> maps, long version) {
            List<Reference2LongLinkedOpenHashMap<Object>> nonEmpty = new ArrayList<>(maps.size());
            int total = 0;
            for (Reference2LongLinkedOpenHashMap<Object> m : maps) {
                if (!m.isEmpty()) {
                    nonEmpty.add(m);
                    total += m.size();
                }
            }
            Object[] keys = new Object[total];
            long[] insertions = new long[total];
            int[] i = {0};
            inOrderWithInsertion(nonEmpty, (k, insertion) -> {
                keys[i[0]] = k;
                insertions[i[0]++] = insertion;
            });
            return new Mix(keys, insertions, version);
        }

        List<Object> list() { return Collections.unmodifiableList(Arrays.asList(this.keys)); }

        /** This merge together with the matching own-type ones (in insertion order): a new list, in insertion order. */
        List<Object> with(Reference2LongLinkedOpenHashMap<Object> ownMap) {
            List<Object> output = new ArrayList<>(this.keys.length + ownMap.size());
            ObjectIterator<Reference2LongMap.Entry<Object>> iterator = ownMap.reference2LongEntrySet().fastIterator();
            Object own = null;
            long ownInsertion = 0;
            boolean hasOwn = iterator.hasNext();
            if (hasOwn) {
                Reference2LongMap.Entry<Object> e = iterator.next();
                own = e.getKey();
                ownInsertion = e.getLongValue();
            }
            int i = 0;
            while (i < this.keys.length || hasOwn) {
                if (hasOwn && (i >= this.keys.length || ownInsertion < this.insertions[i])) {
                    output.add(own);
                    hasOwn = iterator.hasNext();
                    if (hasOwn) {
                        Reference2LongMap.Entry<Object> e = iterator.next();
                        own = e.getKey();
                        ownInsertion = e.getLongValue();
                    }
                } else {
                    output.add(this.keys[i++]);
                }
            }
            return output;
        }
    }

    /**
     * For a tag, in an index: the maps of the types that are in the tag (also the empty ones: a type's map is never replaced, only
     * emptied) and what {@code type.is(tag)} answered for each type seen. Asking {@code is(tag)} of each type on every search was
     * half of what the fix cost (21 of ~50 samples). The answer only changes if the type's tags change, and only
     * {@code Holder.Reference.bindTags} does that (the only one that assigns its immutable Set; Forge 47.4.4 sources, Holder.java:113 and 206; no mixin in the
     * pack touches it, checked 2026-12-04): the list is valid while the tag generation and the number of types in the index stay the same.
     */
    public static final class TagCache {
        final int generation, types;
        final List<Reference2LongLinkedOpenHashMap<Object>> maps = new ArrayList<>();
        private final Reference2BooleanOpenHashMap<EntityType<?>> contains = new Reference2BooleanOpenHashMap<>();
        /** selector_tag_candidate_cache: the last merge of {@link #maps} and the index version it was built with. */
        @Nullable
        Mix mix;

        TagCache(int generation, int types) {
            this.generation = generation;
            this.types = types;
        }

        /** {@code t.is(tag)}, remembered for this generation of tags. */
        boolean contains(EntityType<?> t, TagKey<EntityType<?>> tag) {
            if (contains.containsKey(t)) return contains.getBoolean(t);
            boolean result = t.is(tag);
            contains.put(t, result);
            return result;
        }
    }

    /** Called by the {@code Holder.Reference} mixin when {@code bindTags} finishes: the per-tag type lists stop being valid. */
    public static void tagsChanged() {
        TAG_GENERATION.incrementAndGet();
    }

    private static TagCache tagCache(EntityTypeIndex typeIndex, TagKey<EntityType<?>> tag) {
        // The generation is read BEFORE looking at the tags (the mixin raises it when bindTags finishes): if they change in between, the next call rebuilds.
        int generation = TAG_GENERATION.get();
        Map<EntityType<?>, Reference2LongLinkedOpenHashMap<Object>> types = typeIndex.equivium$types();
        Map<TagKey<EntityType<?>>, TagCache> caches = typeIndex.equivium$byTag();
        TagCache c = caches.get(tag);
        if (c != null && c.generation == generation && c.types == types.size()) {
            TAG_CACHE_USED.increment();
            return c;
        }
        c = new TagCache(generation, types.size());
        for (Map.Entry<EntityType<?>, Reference2LongLinkedOpenHashMap<Object>> en : types.entrySet()) {
            if (c.contains(en.getKey(), tag)) c.maps.add(en.getValue());
        }
        caches.put(tag, c);
        TAG_CACHE_REBUILT.increment();
        return c;
    }

    /** Vanilla's check, live: used by CHECK, which this way also controls the per-tag saved type list. */
    private static boolean matches(Entity e, @Nullable EntityType<?> type, @Nullable TagKey<EntityType<?>> tag) {
        if (type != null) return e.getType() == type;
        return tag != null && e.getType().is(tag);
    }

    /** For own-type entities: {@code getType()} live and, with a tag, the saved answer of {@code is(tag)} for that type. */
    private static boolean matchesWithCache(Entity e, @Nullable EntityType<?> type, @Nullable TagKey<EntityType<?>> tag, @Nullable TagCache cache) {
        if (type != null) return e.getType() == type;
        if (tag == null) return false;
        EntityType<?> t = e.getType();
        return cache != null ? cache.contains(t, tag) : t.is(tag);
    }

    private static void addMap(List<Reference2LongLinkedOpenHashMap<Object>> maps, @Nullable Reference2LongLinkedOpenHashMap<Object> m) {
        if (m != null && !m.isEmpty()) maps.add(m);
    }

    /**
     * Traverses several maps together in the order of their insertion number. Each map is already in increasing insertion order (entries are added at the end), so
     * it is enough to take the head with the lowest number each time. No map is modified in the meantime. The heads are kept in arrays
     * (number, key, whether any remain) and each map is traversed with its fast iterator (it reuses a single entry, which is copied when taken): choosing the
     * lowest is a short pass over contiguous memory, without a new entry per step (an Incendium tag brings together ~15-25 types).
     */
    static <K> void inOrder(List<Reference2LongLinkedOpenHashMap<K>> maps, Consumer<K> action) {
        inOrderWithInsertion(maps, (x, insertion) -> action.accept(x));
    }

    /** The same as {@link #inOrder}, and each key comes with its insertion number. */
    @SuppressWarnings("unchecked")
    static <K> void inOrderWithInsertion(List<Reference2LongLinkedOpenHashMap<K>> maps, ObjLongConsumer<K> action) {
        int k = maps.size();
        if (k == 0) return;
        if (k == 1) {
            for (ObjectIterator<Reference2LongMap.Entry<K>> iterator = maps.get(0).reference2LongEntrySet().fastIterator(); iterator.hasNext(); ) {
                Reference2LongMap.Entry<K> e = iterator.next();
                action.accept(e.getKey(), e.getLongValue());
            }
            return;
        }
        List<ObjectIterator<Reference2LongMap.Entry<K>>> its = new ArrayList<>(k);
        Object[] keys = new Object[k];
        long[] numbers = new long[k];
        boolean[] remaining = new boolean[k];
        for (int i = 0; i < k; i++) {
            its.add(maps.get(i).reference2LongEntrySet().fastIterator());
            takeHead(its.get(i), i, keys, numbers, remaining);
        }
        while (true) {
            int min = -1;
            long lowest = 0;
            for (int i = 0; i < k; i++) {
                if (remaining[i] && (min < 0 || numbers[i] < lowest)) {
                    lowest = numbers[i];
                    min = i;
                }
            }
            if (min < 0) return;
            action.accept((K) keys[min], lowest);
            takeHead(its.get(min), min, keys, numbers, remaining);
        }
    }

    /** The next entry of map {@code i} becomes its head (copied: the fast iterator reuses the entry), or the map is exhausted. */
    private static <K> void takeHead(ObjectIterator<Reference2LongMap.Entry<K>> it, int i, Object[] keys, long[] numbers, boolean[] remaining) {
        if (it.hasNext()) {
            Reference2LongMap.Entry<K> e = it.next();
            keys[i] = e.getKey();
            numbers[i] = e.getLongValue();
            remaining[i] = true;
        } else {
            keys[i] = null;
            remaining[i] = false;
        }
    }

    private static void check(EntityTypeIndex typeIndex, @Nullable EntityType<?> type, @Nullable TagKey<EntityType<?>> tag, List<Entity> ours) {
        try {
            List<Object> expected = new ArrayList<>();
            for (Object o : typeIndex.equivium$all()) {
                if (o instanceof Entity e && matches(e, type, tag)) expected.add(e);
            }
            List<Entity> actual = ours;
            if (negativeControl && !actual.isEmpty()) {
                actual = new ArrayList<>(actual);
                actual.remove(actual.size() - 1);
            }
            FIX.comparisons.increment();
            String diff = EntityCollisions.compareByIdentity(expected, actual);
            if (diff != null) FIX.mismatch(diff + " · " + (type != null ? "type " + EntityType.getKey(type) : "tag #" + (tag != null ? tag.location() : "?")));
        } catch (RuntimeException | LinkageError e) {
            FIX.recordFailure(e);
        }
    }

    private static Map<String, Object> extra() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("candidates", CANDIDATES.sum());
        m.put("queries_via_vanilla", VIA_VANILLA.sum());
        m.put("misaligned_indexes", MISALIGNED.sum());
        m.put("selectors_with_tag_first", TAG_FIRST.sum());
        m.put("selectors_with_tag_not_first", TAG_NOT_FIRST.sum());
        m.put("classes_with_own_type", new TreeSet<>(OWN_TYPE));
        m.put("tag_lists_reused", TAG_CACHE_USED.sum());
        m.put("tag_lists_rebuilt", TAG_CACHE_REBUILT.sum());
        m.put("tag_generation", TAG_GENERATION.get());
        return m;
    }
}
