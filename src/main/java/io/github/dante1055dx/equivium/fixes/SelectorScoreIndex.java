package io.github.dante1055dx.equivium.fixes;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import it.unimi.dsi.fastutil.Arrays;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import it.unimi.dsi.fastutil.objects.Reference2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2LongMap;
import it.unimi.dsi.fastutil.objects.Reference2LongOpenHashMap;
import net.minecraft.advancements.critereon.MinMaxBounds;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

/**
 * selector_score_index: an {@code @e[scores={…},…]} without type or distance, in vanilla (Forge 47.4.4, sources), walks ALL
 * the visible entities of each level ({@code EntityLookup.byId}, insertion order) and evaluates the filter on each one: {@code isAlive} AND, if
 * {@code scores} is the first option, "has a score in every objective and is within its range" AND the rest. Incendium 5.3.5 fires four per tick
 * ({@code incendium:clocks/main}: {@code @e[scores={in.cd_shield=1..},predicate=…]}), almost always with nobody holding that score.
 * <p>
 * Why entities can be skipped: the {@code scores} filter (EntitySelectorOptions.java:395-418) only reads the table ({@code getObjective},
 * {@code hasPlayerScore}, and {@code getOrCreatePlayerScore} only if it already has a score: it creates nothing), just like {@code isAlive}. An
 * entity without a score in any one of the objectives yields "no" without touching anything or consuming randomness (a later {@code predicate=}
 * never gets to run). If {@code scores} is not the first option, a {@code predicate=} with randomness could come before it: then vanilla carries on.
 * <p>
 * Who has a score: each {@code Objective} carries the names that have had a score in it ({@link ObjectiveOwners}): they enter in the
 * constructor of {@code Score} (every score is born there) and leave when the score or the objective is deleted. A name may be left over (the
 * filter discards it), but never missing. An entity's name in the table is its UUID as text ({@code Entity.getScoreboardName}); those of a class
 * that overrides that method (players, among them) are always examined. Candidates: the entities whose UUID is among the owners of the objective with
 * the fewest owners (it must have them all), plus those with their own name, without repeats, in insertion order (that of {@code byId}). Vanilla's filter
 * runs on them, in that order and outside any try.
 * <p>
 * Vanilla is used for: OFF mode; selectors with a box, a type or a tag (selector_type_index handles those); no up-to-date index. CHECK mode compares, object
 * by object and in order, the {@code byId} entities that have a score in all the objectives with the candidates that have it, and lets vanilla give the
 * result. Negative control: with {@code -Dequivium.control.selector_score_index=true}, the last one is dropped.
 */
public final class SelectorScoreIndex {
    private static final Fix FIX = Fixes.SELECTOR_SCORE_INDEX;
    private static final LongAdder CANDIDATES = new LongAdder(), BY_VANILLA = new LongAdder(), NO_OBJECTIVE = new LongAdder(),
            SCORES_FIRST = new LongAdder();
    private static final Set<String> OWN_NAME_CLASSES = ConcurrentHashMap.newKeySet();
    private static volatile boolean negativeControl;

    static {
        FIX.extra = SelectorScoreIndex::extra;
    }

    private SelectorScoreIndex() {}

    /** {@code Entity.getScoreboardName} by its in-game name (SRG in the installed game; Mojang's in the development environment). */
    private static final class Methods {
        static final OverrideClassifier OWN_NAME = new OverrideClassifier(Entity.class,
                ObfuscationReflectionHelper.findMethod(Entity.class, "m_6302_").getName(), c -> OWN_NAME_CLASSES.add(c.getName()));
    }

    /** Does its class override {@code getScoreboardName()}? The index uses it on every insertion; on an error, yes (it is always examined). */
    public static boolean ownName(Entity e) {
        try {
            return Methods.OWN_NAME.overrides(e.getClass());
        } catch (RuntimeException | LinkageError err) {
            FIX.recordFailure(err);
            return true;
        }
    }

    /** Once per server tick: the tester changes the mode and the negative control on the fly. */
    public static void reread() {
        FIX.reread();
        negativeControl = SystemProperties.flag("control.selector_score_index");
    }

    /**
     * The objectives of "scores", read from right after the option name on a COPY of the reader, following vanilla's steps:
     * {@code parseOptions} (whitespace, "=", whitespace) and the option's reader (EntitySelectorOptions.java:373-393). Null if it cannot be read
     * (vanilla fails the same way and there is no selector) or if there are none (vanilla adds no filter).
     */
    @Nullable
    static String[] readScores(StringReader gameReader) {
        StringReader reader = new StringReader(gameReader);
        try {
            reader.skipWhitespace();
            if (!reader.canRead() || reader.peek() != '=') return null;
            reader.skip();
            reader.skipWhitespace();
            List<String> objectives = new ArrayList<>();
            reader.expect('{');
            reader.skipWhitespace();
            while (reader.canRead() && reader.peek() != '}') {
                reader.skipWhitespace();
                String name = reader.readUnquotedString();
                reader.skipWhitespace();
                reader.expect('=');
                reader.skipWhitespace();
                MinMaxBounds.Ints.fromReader(reader);
                objectives.add(name);
                reader.skipWhitespace();
                if (reader.canRead() && reader.peek() == ',') reader.skip();
            }
            reader.expect('}');
            return objectives.isEmpty() ? null : objectives.toArray(new String[0]);
        } catch (CommandSyntaxException | RuntimeException e) {
            return null;
        }
    }

    /** The "scores" option is the first one of an {@code @e}: its objectives are noted in the parser. */
    static void onScoreRequested(StringReader reader, SelectorParserState parser) {
        String[] objectives = readScores(reader);
        if (objectives == null) return;
        SCORES_FIRST.increment();
        parser.equivium$scoresFirst(objectives);
    }

    /** Called by the constructor of {@code Score}. */
    public static void onCreated(@Nullable Objective objective, @Nullable String owner) {
        if (owner != null && objective instanceof ObjectiveOwners owners) owners.equivium$owners().add(owner);
    }

    /** On return from {@code resetPlayerScore}: without an objective, the owner is left with no score at all; with an objective, it may still have that one. */
    public static void onRemoved(Scoreboard scoreboard, String owner, @Nullable Objective objective) {
        try {
            if (objective != null) {
                if (objective instanceof ObjectiveOwners owners && !scoreboard.hasPlayerScore(owner, objective)) owners.equivium$owners().remove(owner);
                return;
            }
            for (Objective other : scoreboard.getObjectives()) {
                if (other instanceof ObjectiveOwners owners && !scoreboard.hasPlayerScore(owner, other)) owners.equivium$owners().remove(owner);
            }
        } catch (RuntimeException | LinkageError e) {
            FIX.recordFailure(e);
        }
    }

    /** On return from {@code removeObjective}: vanilla removed that objective from every owner. */
    public static void onObjectiveRemoved(Objective objective) {
        if (objective instanceof ObjectiveOwners owners) owners.equivium$owners().clear();
    }

    /**
     * {@code EntitySelector.addEntities} without a box, without a type or tag, with "scores" as the first option. True if it resolved it (vanilla does not
     * run); false if vanilla carries on. The selector's filter is evaluated outside the try: if it throws, it throws just as in vanilla and at the same point.
     */
    public static boolean add(String[] objectives, List<Entity> list, ServerLevel level, Predicate<Entity> filter, int limit) {
        Mode mode = FIX.mode();
        if (mode == Mode.OFF || list.size() >= limit) return false;
        EntityTypeIndex index;
        Scoreboard scoreboard;
        List<Entity> candidateEntities;
        try {
            index = SelectorTypeIndex.index(level);
            if (index == null) {
                BY_VANILLA.increment();
                return false;
            }
            scoreboard = level.getServer().getScoreboard();
            candidateEntities = candidates(index, scoreboard, objectives);
            if (candidateEntities == null) {
                BY_VANILLA.increment();
                return false;
            }
        } catch (RuntimeException | LinkageError e) {
            FIX.recordFailure(e);
            return false;
        }
        FIX.runs.increment();
        CANDIDATES.add(candidateEntities.size());
        FIX.skips.add(Math.max(0, index.equivium$count() - candidateEntities.size()));
        if (mode == Mode.CHECK) {
            check(index, scoreboard, objectives, candidateEntities);
            return false;
        }
        for (Entity e : candidateEntities) {
            if (filter.test(e)) {
                list.add(e);
                if (list.size() >= limit) break;
            }
        }
        return true;
    }

    /**
     * The entities that could have a score in all the objectives, in vanilla's order. An objective that does not exist: none (vanilla's filter says
     * "no" to all). Null if something does not add up (an objective without an owner set, a {@code byUuid} entity that is not in the index).
     */
    @Nullable
    static List<Entity> candidates(EntityTypeIndex index, Scoreboard scoreboard, String[] objectives) {
        ObjectOpenHashSet<String> smallest = null;
        for (String name : objectives) {
            Objective objective = scoreboard.getObjective(name);
            if (objective == null) {
                NO_OBJECTIVE.increment();
                return List.of();
            }
            if (!(objective instanceof ObjectiveOwners withOwners)) return null;
            if (smallest == null || withOwners.equivium$owners().size() < smallest.size()) smallest = withOwners.equivium$owners();
        }
        if (smallest == null) return null;
        return resolve(smallest, index::equivium$byUuid, index::equivium$insertionIndexOf, index.equivium$ownName());
    }

    /**
     * The entities of those owners (those that are a UUID with an entity in this level) plus those with their own name, without repeats, in insertion order.
     * Null if an entity of the level has no insertion number (the index does not add up: vanilla).
     */
    @Nullable
    static <K> List<K> resolve(Iterable<String> owners, Function<UUID, Object> byUuid, ToLongFunction<Object> insertionIndexOf,
                                Reference2LongLinkedOpenHashMap<Object> ownName) {
        Reference2LongOpenHashMap<Object> seen = new Reference2LongOpenHashMap<>();
        for (String owner : owners) {
            UUID uuid = uuidOf(owner);
            if (uuid == null) continue;
            Object entity = byUuid.apply(uuid);
            if (entity == null) continue;
            long insertionIndex = insertionIndexOf.applyAsLong(entity);
            if (insertionIndex < 0) return null;
            seen.put(entity, insertionIndex);
        }
        for (ObjectIterator<Reference2LongMap.Entry<Object>> iterator = ownName.reference2LongEntrySet().fastIterator(); iterator.hasNext(); ) {
            Reference2LongMap.Entry<Object> entry = iterator.next();
            seen.put(entry.getKey(), entry.getLongValue());
        }
        return inInsertionOrder(seen);
    }

    /** The UUID that text names, or null if it is not a UUID (players and the loose names in the table). */
    @Nullable
    static UUID uuidOf(String name) {
        if (name.length() < 9 || name.length() > 36 || name.indexOf('-') < 0) return null;
        try {
            return UUID.fromString(name);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The keys sorted by their insertion number (all distinct): the order of {@code byId}. */
    @SuppressWarnings("unchecked")
    static <K> List<K> inInsertionOrder(Reference2LongOpenHashMap<Object> seen) {
        int n = seen.size();
        if (n == 0) return List.of();
        Object[] keys = new Object[n];
        long[] insertionIndexes = new long[n];
        int i = 0;
        for (ObjectIterator<Reference2LongMap.Entry<Object>> iterator = seen.reference2LongEntrySet().fastIterator(); iterator.hasNext(); i++) {
            Reference2LongMap.Entry<Object> entry = iterator.next();
            keys[i] = entry.getKey();
            insertionIndexes[i] = entry.getLongValue();
        }
        Arrays.quickSort(0, n, (a, b) -> Long.compare(insertionIndexes[a], insertionIndexes[b]), (a, b) -> {
            long swapIndex = insertionIndexes[a];
            insertionIndexes[a] = insertionIndexes[b];
            insertionIndexes[b] = swapIndex;
            Object swapKey = keys[a];
            keys[a] = keys[b];
            keys[b] = swapKey;
        });
        return ObjectArrayList.wrap((K[]) keys);
    }

    /** Vanilla's rule, live: does it have a score in all the objectives? (without looking at the range: the filter decides that). */
    private static boolean hasAllScores(Scoreboard scoreboard, Entity entity, String[] objectives) {
        String name = entity.getScoreboardName();
        for (String objectiveName : objectives) {
            Objective objective = scoreboard.getObjective(objectiveName);
            if (objective == null || !scoreboard.hasPlayerScore(name, objective)) return false;
        }
        return true;
    }

    private static void check(EntityTypeIndex index, Scoreboard scoreboard, String[] objectives, List<Entity> ours) {
        try {
            List<Object> expected = new ArrayList<>();
            for (Object o : index.equivium$all()) {
                if (o instanceof Entity e && hasAllScores(scoreboard, e, objectives)) expected.add(e);
            }
            List<Entity> obtained = new ArrayList<>();
            for (Entity e : ours) {
                if (hasAllScores(scoreboard, e, objectives)) obtained.add(e);
            }
            if (negativeControl && !obtained.isEmpty()) obtained.remove(obtained.size() - 1);
            FIX.comparisons.increment();
            String difference = EntityCollisions.compareByIdentity(expected, obtained);
            if (difference != null) FIX.mismatch(difference + " · scores " + String.join(",", objectives));
        } catch (RuntimeException | LinkageError e) {
            FIX.recordFailure(e);
        }
    }

    private static Map<String, Object> extra() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("candidates", CANDIDATES.sum());
        m.put("queries_via_vanilla", BY_VANILLA.sum());
        m.put("searches_without_objective", NO_OBJECTIVE.sum());
        m.put("selectors_with_score_first", SCORES_FIRST.sum());
        m.put("classes_with_own_name", new TreeSet<>(OWN_NAME_CLASSES));
        return m;
    }
}
