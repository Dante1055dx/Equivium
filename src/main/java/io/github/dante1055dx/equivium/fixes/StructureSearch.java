package io.github.dante1055dx.equivium.fixes;

import com.mojang.datafixers.util.Pair;
import com.mojang.logging.LogUtils;
import io.github.dante1055dx.equivium.DiagnosticLog;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import io.github.dante1055dx.equivium.mixin.StructureCheckAccessor;
import io.github.dante1055dx.equivium.mixin.StructureManagerAccessor;
import io.github.dante1055dx.equivium.mixin.JigsawStructureAccessor;
import it.unimi.dsi.fastutil.longs.Long2BooleanMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.CheckerboardColumnBiomeSource;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.TheEndBiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureCheck;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.structures.BuriedTreasureStructure;
import net.minecraft.world.level.levelgen.structure.structures.DesertPyramidStructure;
import net.minecraft.world.level.levelgen.structure.structures.EndCityStructure;
import net.minecraft.world.level.levelgen.structure.structures.IglooStructure;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.structures.JungleTempleStructure;
import net.minecraft.world.level.levelgen.structure.structures.MineshaftStructure;
import net.minecraft.world.level.levelgen.structure.structures.NetherFortressStructure;
import net.minecraft.world.level.levelgen.structure.structures.NetherFossilStructure;
import net.minecraft.world.level.levelgen.structure.structures.OceanMonumentStructure;
import net.minecraft.world.level.levelgen.structure.structures.OceanRuinStructure;
import net.minecraft.world.level.levelgen.structure.structures.RuinedPortalStructure;
import net.minecraft.world.level.levelgen.structure.structures.ShipwreckStructure;
import net.minecraft.world.level.levelgen.structure.structures.StrongholdStructure;
import net.minecraft.world.level.levelgen.structure.structures.SwampHutStructure;
import net.minecraft.world.level.levelgen.structure.structures.WoodlandMansionStructure;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.LongAdder;
import java.util.stream.Collectors;

/**
 * Vanilla's structure search ({@code ChunkGenerator.findNearestMapStructure}, Forge 47.4.4): used by /locate, explorer and treasure maps
 * (villagers and loot), the eye of ender and dolphins, always on the server thread, with the world stopped while it lasts. For spread
 * placement it walks rings of cells around the origin ({@link StructureSearchRing}); in each cell, one candidate chunk, and for each structure
 * {@code StructureCheck.checkStart}: what is already loaded, what is saved on disk ({@code tryLoadFromStorage}) or, if there is nothing, the
 * question "does the structure fit in this chunk?" ({@code canCreateStructure}: noise, biomes and heights; it depends only on the seed and the
 * generator), which it stores in its {@code featureChecks} cache. It keeps the first cell of the ring that has the structure.
 * <p>
 * structure_search_metrics (observer): splits each search into disk, computation and chunk loading and records it in {@code structure_search.jsonl}.
 * <p>
 * parallel_structure_search: at the start of each ring its plan is built without computing anything: the candidates vanilla might have to compute,
 * in its order (neither loaded nor in the cache, real candidates of the placement —the filter ModernFix puts in {@code checkStart}— and of
 * reviewed structures). When vanilla really has to compute one ({@code canCreateStructure}, after what is loaded, the disk and the filters of
 * other mods), Equivium's threads ({@link ParallelAnswers.Lookahead}) work ahead on the next ones of the plan with vanilla's own function, at
 * most {@link #WINDOW} ahead, and vanilla receives the finished answer instead of computing it: if it is ready, it is used; if it is in progress,
 * it waits; if nobody started it, vanilla computes it as always. The server thread never waits for extra work: what is computed ahead and vanilla
 * never gets to ask for (what was on disk, what another mod discards —ServerCore with the treasure—, the rest of the ring after the find) is paid
 * for only by Equivium's threads. Vanilla stores each answer in its cache by its own path, in the same order and in the same tick. Only vanilla
 * structures and generators whose code was reviewed (2026-12-05): their computations use noise, biomes and heights, which vanilla already computes
 * in parallel when generating terrain; excluded are the jigsaw ones with a named start piece (the ancient city), which read the cache
 * {@code StructureTemplate.Palette.cache}, an unprotected HashMap, and all those from mods. If a parallel computation throws, the fix switches
 * itself off until the game is closed.
 * <p>
 * CHECK mode: vanilla computes everything by its own path and the parallel answers (the same ones ON mode would work ahead on) are compared with
 * its own: on return from its computation and, when each plan is closed, the ones vanilla did not ask for. Negative control: in
 * CHECK mode and with {@code -Dequivium.control.parallel_structure_search=true}, each parallel answer is taken inverted and CHECK mode must count
 * all of them as mismatches (in ON mode it does nothing).
 */
public final class StructureSearch {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Fix METRICS = Fixes.STRUCTURE_SEARCH_METRICS, PARALLEL = Fixes.PARALLEL_STRUCTURE_SEARCH;
    private static final Set<Class<?>> SAFE_STRUCTURES = Set.of(BuriedTreasureStructure.class, DesertPyramidStructure.class, EndCityStructure.class,
            IglooStructure.class, JungleTempleStructure.class, MineshaftStructure.class, NetherFortressStructure.class, NetherFossilStructure.class,
            OceanMonumentStructure.class, OceanRuinStructure.class, RuinedPortalStructure.class, ShipwreckStructure.class, StrongholdStructure.class,
            SwampHutStructure.class, WoodlandMansionStructure.class);
    private static final Set<Class<?>> REVIEWED_GENERATORS = Set.of(NoiseBasedChunkGenerator.class, FlatLevelSource.class);
    private static final Set<Class<?>> REVIEWED_BIOME_SOURCES = Set.of(MultiNoiseBiomeSource.class, TheEndBiomeSource.class, FixedBiomeSource.class,
            CheckerboardColumnBiomeSource.class);
    private static final int THREADS = (int) SystemProperties.number("structure_search.threads", Math.max(1, Runtime.getRuntime().availableProcessors() - 2));
    /** How many candidates of the plan are worked on ahead of the one vanilla asks for (its own included). */
    static final int WINDOW = Math.max(1, (int) SystemProperties.number("structure_search.window", 2 * (THREADS + 1)));
    private static final long LIMIT_NS = TimeUnit.MILLISECONDS.toNanos(SystemProperties.number("structure_search.limit_ms", 20_000L));
    private static final LongAdder SEARCHES_NS = new LongAdder(), AHEAD = new LongAdder(), UNREQUESTED = new LongAdder(),
            OWN = new LongAdder(), WAITS_NS = new LongAdder(), THREADS_NS = new LongAdder(), PENDING = new LongAdder(),
            UNSAFE = new LongAdder(), UNREVIEWED_GENERATOR = new LongAdder();
    private static volatile ParallelAnswers engine;
    private static volatile Search current;

    static {
        PARALLEL.extra = StructureSearch::parallelExtra;
        METRICS.extra = () -> Map.of("searches_ms", ms(SEARCHES_NS.sum()));
    }

    /** The search in progress: only touched by the server thread that started it. */
    private static final class Search {
        final Thread thread = Thread.currentThread();
        final long start = System.nanoTime();
        final String structures;
        final int radius, fromX, fromZ;
        final boolean skip, control;
        final Mode mode;
        Plan plan;
        boolean helping;
        int rings, candidates, diskCount, computeCount, loadCount, plans, planned, ahead, unrequested, inFlight, delivered, own, pending,
                unsafe, comparisons, mismatches;
        long diskNs, computeNs, loadNs, planNs, threadsNs, waitNs, checkNs, diskStart, computeStart, loadStart;

        Search(String structures, int radius, boolean skip, BlockPos from, Mode mode, boolean control) {
            this.structures = structures;
            this.radius = radius;
            this.skip = skip;
            this.fromX = from.getX();
            this.fromZ = from.getZ();
            this.mode = mode;
            this.control = control;
        }
    }

    /** The plan of a ring: the candidates vanilla might have to compute, in its order, and their answers computed ahead. */
    private static final class Plan {
        final StructureCheck check;
        final List<ChunkPos> positions = new ArrayList<>();
        final List<Structure> structures = new ArrayList<>();
        final List<ParallelAnswers.Question> questions = new ArrayList<>();
        final Map<Structure, Long2IntOpenHashMap> indexes = new HashMap<>();
        /** The ones vanilla asked for (it computed them or Equivium delivered them) and, in CHECK mode, the ones already compared. */
        final BitSet requested = new BitSet(), compared = new BitSet();
        ParallelAnswers.Lookahead lookahead;

        Plan(StructureCheck check) { this.check = check; }

        void add(ChunkPos chunk, Structure structure, StructureCheckAccessor accessor) {
            indexes.computeIfAbsent(structure, k -> {
                Long2IntOpenHashMap map = new Long2IntOpenHashMap();
                map.defaultReturnValue(-1);
                return map;
            }).put(chunk.toLong(), positions.size());
            positions.add(chunk);
            structures.add(structure);
            questions.add(() -> accessor.equivium$canCreateStructure(chunk, structure));
        }

        /** The place of a candidate in the plan, or -1. */
        int index(Structure structure, ChunkPos pos) {
            Long2IntOpenHashMap map = indexes.get(structure);
            return map == null ? -1 : map.get(pos.toLong());
        }
    }

    private StructureSearch() {}

    private static Search forThisThread() {
        Search search = current;
        return search != null && search.thread == Thread.currentThread() && !search.helping ? search : null;
    }

    // ---- Hooks (mixins of ChunkGenerator and StructureCheck) ----

    /** At the start of {@code findNearestMapStructure}: only on the server thread. */
    public static void begin(ServerLevel level, HolderSet<Structure> set, BlockPos from, int radius, boolean skip) {
        if (!level.getServer().isSameThread()) return;
        Search old = current;
        if (old != null && old.plan != null) old.plan.lookahead.close(); // a search that started and never finished
        PARALLEL.reread();
        Mode mode = PARALLEL.mode();
        current = new Search(names(set), radius, skip, from, mode,
                mode == Mode.CHECK && SystemProperties.flag("control.parallel_structure_search"));
    }

    /** At the end of {@code findNearestMapStructure} (not reached if it throws: the next search closes what was left of this one). */
    public static void finish(Pair<BlockPos, Holder<Structure>> result) {
        Search search = forThisThread();
        if (search == null) return;
        long ns = System.nanoTime() - search.start;
        closePlan(search);
        current = null;
        SEARCHES_NS.add(ns);
        if (METRICS.mode() == Mode.OFF) return;
        METRICS.runs.increment();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("structures", search.structures);
        m.put("from", List.of(search.fromX, search.fromZ));
        m.put("radius", search.radius);
        m.put("skip_known", search.skip);
        m.put("ms", ms(ns));
        m.put("rings", search.rings);
        m.put("candidates", search.candidates);
        m.put("disk_ms", ms(search.diskNs));
        m.put("disk_n", search.diskCount);
        m.put("compute_ms", ms(search.computeNs));
        m.put("compute_n", search.computeCount);
        m.put("load_ms", ms(search.loadNs));
        m.put("load_n", search.loadCount);
        m.put("parallel", search.mode.name());
        if (search.mode != Mode.OFF) {
            m.put("plans", search.plans);
            m.put("planned", search.planned);
            m.put("plan_ms", ms(search.planNs));
            m.put("ahead", search.ahead);
            m.put("unrequested", search.unrequested);
            m.put("in_flight", search.inFlight);
            m.put("threads_ms", ms(search.threadsNs));
            if (search.mode == Mode.ON) {
                m.put("delivered", search.delivered);
                m.put("own", search.own);
                m.put("wait_ms", ms(search.waitNs));
            }
            m.put("pending", search.pending);
            m.put("unsafe", search.unsafe);
            m.put("threads", THREADS);
            m.put("window", WINDOW);
        }
        if (search.mode == Mode.CHECK) {
            m.put("comparisons", search.comparisons);
            m.put("mismatches", search.mismatches);
            m.put("check_ms", ms(search.checkNs));
            if (search.control) m.put("negative_control", true);
        }
        m.put("result", result == null ? "none"
                : List.of(result.getFirst().getX(), result.getFirst().getZ(), name(result.getSecond())));
        DiagnosticLog.append("structure_search.jsonl", "search", m);
    }

    /** At the start of each ring of a spread placement: the previous ring's plan is closed and this one's is built (without computing anything). */
    public static void ring(Set<Holder<Structure>> structures, LevelReader level, StructureManager manager, int centerX, int centerZ, int ringIndex, long seed,
                              RandomSpreadStructurePlacement placement) {
        Search search = forThisThread();
        if (search == null) return;
        if (ringIndex + 1 > search.rings) search.rings = ringIndex + 1;
        closePlan(search);
        // Without the accessors (OFF at startup: the plugin did not apply them) there is no way in even if the mode changes later.
        if (search.mode == Mode.OFF || PARALLEL.mode() == Mode.OFF || !(level instanceof ServerLevel serverLevel)
                || !(manager instanceof StructureManagerAccessor)) return;
        ChunkGenerator generator = serverLevel.getChunkSource().getGenerator();
        BiomeSource biomeSource = generator.getBiomeSource();
        if (!REVIEWED_GENERATORS.contains(generator.getClass()) || !REVIEWED_BIOME_SOURCES.contains(biomeSource.getClass())) {
            UNREVIEWED_GENERATOR.increment();
            return;
        }
        long start = System.nanoTime();
        try {
            buildPlan(search, serverLevel, structures, manager, centerX, centerZ, ringIndex, seed, placement);
        } catch (RuntimeException | LinkageError e) {
            fail(e);
        } finally {
            search.planNs += System.nanoTime() - start;
        }
    }

    private static void buildPlan(Search search, ServerLevel serverLevel, Set<Holder<Structure>> structures, StructureManager manager, int centerX, int centerZ,
                                  int ringIndex, long seed, RandomSpreadStructurePlacement placement) {
        StructureCheck check = ((StructureManagerAccessor) manager).equivium$structureCheck();
        StructureCheckAccessor accessor = (StructureCheckAccessor) check;
        ChunkGeneratorStructureState state = serverLevel.getChunkSource().getGeneratorState();
        Map<Structure, Long2BooleanMap> cache = accessor.equivium$featureChecks();
        var loadedChunks = accessor.equivium$loadedChunks();
        int step = placement.spacing();
        Plan plan = new Plan(check);
        LongOpenHashSet visited = new LongOpenHashSet();
        StructureSearchRing.traverse(ringIndex, (j, k) -> {
            ChunkPos chunk = placement.getPotentialStructureChunk(seed, centerX + step * j, centerZ + step * k);
            long key = chunk.toLong();
            if (!visited.add(key) || loadedChunks.containsKey(key) || !placement.isStructureChunk(state, chunk.x, chunk.z)) return;
            for (Holder<Structure> holder : structures) {
                Structure structure = holder.value();
                if (!isSafe(structure)) {
                    search.unsafe++;
                    UNSAFE.increment();
                    continue;
                }
                Long2BooleanMap cached = cache.get(structure);
                if (cached == null || !cached.containsKey(key)) plan.add(chunk, structure, accessor);
            }
        });
        if (plan.positions.isEmpty()) return;
        plan.lookahead = engine().lookahead(plan.questions);
        search.plan = plan;
        search.plans++;
        search.planned += plan.positions.size();
        PARALLEL.runs.increment();
    }

    /** {@code checkStart}: a candidate that vanilla looks at. */
    public static void candidate() {
        Search search = forThisThread();
        if (search != null) search.candidates++;
    }

    public static void beforeDisk() {
        Search search = forThisThread();
        if (search != null) search.diskStart = System.nanoTime();
    }

    public static void afterDisk() {
        Search search = forThisThread();
        if (search == null || search.diskStart == 0) return;
        search.diskNs += System.nanoTime() - search.diskStart;
        search.diskCount++;
        search.diskStart = 0;
    }

    /**
     * {@code canCreateStructure} is about to compute. 0: vanilla computes it; {@link ParallelAnswers#YES} or {@link ParallelAnswers#NO}: the answer already
     * computed in parallel, which the mixin returns instead of computing (only in ON mode, on the server thread and inside a search).
     */
    public static int beforeCompute(ChunkPos pos, Structure structure) {
        Search search = forThisThread();
        if (search == null) return 0;
        int answer = requestFromPlan(search, pos, structure);
        if (answer == 0) search.computeStart = System.nanoTime();
        return answer;
    }

    /** Vanilla asks for a candidate: the threads work ahead on the next ones of the plan and, in ON mode, vanilla receives the answer if it is ready or in progress. */
    private static int requestFromPlan(Search search, ChunkPos pos, Structure structure) {
        Plan plan = search.plan;
        if (plan == null || PARALLEL.mode() == Mode.OFF) return 0;
        int i = plan.index(structure, pos);
        if (i < 0) return 0;
        plan.requested.set(i);
        ParallelAnswers.Lookahead lookahead = plan.lookahead;
        if (search.mode != Mode.ON) {
            lookahead.request(i, WINDOW); // CHECK mode: without claiming it, so that a thread computes it too and it can be compared on return
            return 0;
        }
        boolean own = lookahead.claim(i);
        lookahead.request(i, WINDOW);
        if (own) { // no thread had started it: vanilla computes it while the threads work ahead on the next ones
            search.own++;
            OWN.increment();
            return 0;
        }
        long start = System.nanoTime();
        int slot = lookahead.await(i, LIMIT_NS);
        long waited = System.nanoTime() - start;
        search.waitNs += waited;
        WAITS_NS.add(waited);
        Throwable error = lookahead.firstError();
        if (error != null) {
            fail(error);
            return 0;
        }
        if (slot != ParallelAnswers.YES && slot != ParallelAnswers.NO) {
            search.pending++;
            PENDING.increment();
            return 0;
        }
        search.delivered++;
        PARALLEL.skips.increment();
        return slot;
    }

    /** Vanilla has just answered "does it fit?" by its own path: it is measured and, in CHECK mode, compared with the parallel answer if there is one. */
    public static void afterCompute(ChunkPos pos, Structure structure, boolean vanilla) {
        Search search = forThisThread();
        if (search == null) return;
        if (search.computeStart != 0) {
            search.computeNs += System.nanoTime() - search.computeStart;
            search.computeCount++;
            search.computeStart = 0;
        }
        Plan plan = search.plan;
        if (search.mode != Mode.CHECK || plan == null) return;
        int i = plan.index(structure, pos);
        if (i < 0 || plan.compared.get(i)) return;
        long start = System.nanoTime();
        int slot = plan.lookahead.await(i, LIMIT_NS);
        search.checkNs += System.nanoTime() - start;
        if (slot != ParallelAnswers.YES && slot != ParallelAnswers.NO) return; // no thread computed it: it stays uncompared
        plan.compared.set(i);
        compare(search, structure, pos, vanilla, (slot == ParallelAnswers.YES) != search.control);
    }

    public static void beforeLoad() {
        Search search = forThisThread();
        if (search != null) search.loadStart = System.nanoTime();
    }

    public static void afterLoad() {
        Search search = forThisThread();
        if (search == null || search.loadStart == 0) return;
        search.loadNs += System.nanoTime() - search.loadStart;
        search.loadCount++;
        search.loadStart = 0;
    }

    // ---- Closing the plan and CHECK mode ----

    /**
     * When moving to another ring or finishing: the threads take no more of this plan and what was computed ahead that vanilla did not ask for is
     * counted; in CHECK mode, what was computed in parallel and not compared (vanilla did not ask for it) is now computed by vanilla's path and compared.
     */
    private static void closePlan(Search search) {
        Plan plan = search.plan;
        if (plan == null) return;
        search.plan = null;
        ParallelAnswers.Lookahead lookahead = plan.lookahead;
        lookahead.close();
        if (search.mode == Mode.CHECK) {
            long start = System.nanoTime();
            lookahead.awaitThreads(LIMIT_NS);
            StructureCheckAccessor accessor = (StructureCheckAccessor) plan.check;
            search.helping = true;
            try {
                for (int i = 0; i < lookahead.size(); i++) {
                    int slot = lookahead.slot(i);
                    if (slot != ParallelAnswers.YES && slot != ParallelAnswers.NO || plan.compared.get(i)) continue;
                    plan.compared.set(i);
                    ChunkPos pos = plan.positions.get(i);
                    Structure structure = plan.structures.get(i);
                    compare(search, structure, pos, accessor.equivium$canCreateStructure(pos, structure), (slot == ParallelAnswers.YES) != search.control);
                }
            } finally {
                search.helping = false;
                search.checkNs += System.nanoTime() - start;
            }
        }
        // A single pass over the slots: YES, NO and ERROR belong to the threads (what vanilla kept stays as REQUESTER).
        int ahead = 0, unrequested = 0, inFlight = 0;
        for (int i = 0; i < lookahead.size(); i++) {
            int slot = lookahead.slot(i);
            if (slot == ParallelAnswers.IN_PROGRESS) {
                inFlight++;
            } else if (slot == ParallelAnswers.YES || slot == ParallelAnswers.NO || slot == ParallelAnswers.ERROR) {
                ahead++;
                if (!plan.requested.get(i)) unrequested++;
            }
        }
        search.ahead += ahead;
        search.unrequested += unrequested;
        search.inFlight += inFlight;
        search.threadsNs += lookahead.ns();
        AHEAD.add(ahead);
        UNREQUESTED.add(unrequested + inFlight);
        THREADS_NS.add(lookahead.ns());
        Throwable error = lookahead.firstError();
        if (error != null) fail(error);
    }

    private static void compare(Search search, Structure structure, ChunkPos pos, boolean vanilla, boolean parallel) {
        search.comparisons++;
        PARALLEL.comparisons.increment();
        String description = describeMismatch(structure.getClass().getSimpleName(), pos.x, pos.z, vanilla, parallel);
        if (description == null) return;
        search.mismatches++;
        PARALLEL.mismatch(description);
    }

    /** null if they are equal; otherwise, what differs (without anything about the player). */
    static String describeMismatch(String structure, int x, int z, boolean vanilla, boolean parallel) {
        return vanilla == parallel ? null : structure + " at chunk (" + x + ", " + z + "): vanilla says " + (vanilla ? "fits" : "does not fit")
                + ", parallel says " + (parallel ? "fits" : "does not fit");
    }

    // ---- The rest ----

    /** A parallel computation threw (or the plan failed): the fix stays OFF until the game is closed; reported once. */
    private static void fail(Throwable e) {
        if (PARALLEL.failure() != null) return;
        PARALLEL.recordFailure(e);
        LOG.warn("Equivium parallel_structure_search: a parallel computation threw; switched off until the game is closed", e);
    }

    static boolean isSafe(Structure structure) {
        Class<?> type = structure.getClass();
        return SAFE_STRUCTURES.contains(type) || (type == JigsawStructure.class && ((JigsawStructureAccessor) structure).equivium$startJigsawName().isEmpty());
    }

    private static ParallelAnswers engine() {
        ParallelAnswers result = engine;
        if (result == null) {
            synchronized (StructureSearch.class) {
                result = engine;
                if (result == null) engine = result = new ParallelAnswers("Equivium-StructureSearch", THREADS);
            }
        }
        return result;
    }

    /** When the server stops: the own threads are closed (they are created again if needed). */
    public static synchronized void close() {
        ParallelAnswers old = engine;
        engine = null;
        if (old != null) old.close();
    }

    private static String names(HolderSet<Structure> set) {
        return set.unwrap().map(tag -> "#" + tag.location(),
                list -> list.stream().map(StructureSearch::name).limit(6).collect(Collectors.joining(",")));
    }

    private static String name(Holder<Structure> holder) {
        return holder.unwrapKey().map(k -> k.location().toString()).orElse("?");
    }

    private static double ms(long ns) { return Math.round(ns / 1e5) / 10.0; }

    private static Map<String, Object> parallelExtra() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("threads", THREADS);
        m.put("window", WINDOW);
        m.put("ahead", AHEAD.sum());
        m.put("unrequested", UNREQUESTED.sum());
        m.put("own", OWN.sum());
        m.put("wait_ms", ms(WAITS_NS.sum()));
        m.put("threads_ms", ms(THREADS_NS.sum()));
        m.put("pending", PENDING.sum());
        m.put("unsafe", UNSAFE.sum());
        m.put("unreviewed_generator", UNREVIEWED_GENERATOR.sum());
        return m;
    }
}
