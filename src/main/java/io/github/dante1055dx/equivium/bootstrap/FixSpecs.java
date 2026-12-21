package io.github.dante1055dx.equivium.bootstrap;

import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The spec of each fix, in one place: which capability it touches, its kind, its mixins, the foreign code it needs exactly as it was reviewed, which other
 * fix it needs, which mods it yields to and how far it is validated. The plugin decides with it once, at startup; no hot path looks at it.
 * No game classes. {@code FixSpecsTest} checks that every fix and every mixin has its own.
 */
public final class FixSpecs {
    public enum Kind { OPTIMIZATION, CORRECTION, DIAGNOSTIC }

    /** TESTS: only outside the game. EQUALITY: in the game, with no differences. PERFORMANCE: in addition, an improvement shown in the game. */
    public enum Validation { TESTS, EQUALITY, PERFORMANCE }

    /** A piece of another mod's code exactly as it was reviewed ({@link Fingerprint}). */
    public record Requirement(String className, String fingerprint, Set<String> methods) {}

    public static final class FixSpec {
        public final Fix fix;
        public final String capability, evidence;
        public final Kind kind;
        public final Validation validation;
        /** mixins: those that change code; supportMixins: accessors and hooks of the patches, which the summary does not count. */
        private List<String> mixins = List.of(), supportMixins = List.of(), yieldsTo = List.of();
        private final List<Requirement> requirements = new ArrayList<>();
        private Fix needs;

        private FixSpec(Fix fix, String capability, Kind kind, Validation validation, String evidence) {
            this.fix = fix;
            this.capability = capability;
            this.kind = kind;
            this.validation = validation;
            this.evidence = evidence;
        }

        private FixSpec mixins(String... names) {
            mixins = List.of(names);
            return this;
        }

        private FixSpec supportMixins(String... names) {
            supportMixins = List.of(names);
            return this;
        }

        private FixSpec needs(Fix fix) {
            needs = fix;
            return this;
        }

        /** Mods with the same capability that have not been tested alongside this fix: with the default value, it yields to them. */
        private FixSpec yieldsTo(String... mods) {
            yieldsTo = List.of(mods);
            return this;
        }

        private FixSpec requireCode(String clazz, String fingerprint, String... methods) {
            requirements.add(new Requirement(clazz, fingerprint, Set.of(methods)));
            return this;
        }

        public List<String> mixins() { return mixins; }

        public List<String> supportMixins() { return supportMixins; }

        public List<String> yieldsTo() { return yieldsTo; }

        public List<Requirement> requirements() { return Collections.unmodifiableList(requirements); }

        /** The fix without which this one does nothing, or null. */
        public Fix needs() { return needs; }
    }

    private static final Map<Fix, FixSpec> ALL = new LinkedHashMap<>();
    private static final Map<String, List<FixSpec>> BY_MIXIN = new HashMap<>();

    static {
        spec(Fixes.REGISTRY_SNAPSHOT_REUSE, "data.registry_snapshot", Kind.OPTIMIZATION, Validation.EQUALITY, "in-game run with a control run")
                .mixins("ForgeHooksMixin")
                .supportMixins("ForgeRegistryAccessor", "RegistryManagerAccessor");
        spec(Fixes.ENTITY_COLLISION_SECTION_SKIP, "entity.spatial_query", Kind.OPTIMIZATION, Validation.EQUALITY, "334,064 queries; control run")
                .mixins("LevelMixin", "EntitySectionCollidablesMixin")
                .supportMixins("EntityGetterSectionsAccessor")
                .yieldsTo("canary", "radium");
        spec(Fixes.SELECTOR_TYPE_INDEX, "entity.selectors", Kind.OPTIMIZATION, Validation.EQUALITY, "in-game run with a control run")
                .mixins("EntityLookupMixin", "EntitySelectorParserMixin", "EntitySelectorOptionsMixin", "EntitySelectorMixin", "HolderReferenceTagUpdateMixin")
                .supportMixins("EntityGetterVisibleAccessor");
        spec(Fixes.SELECTOR_SCORE_INDEX, "entity.selectors", Kind.OPTIMIZATION, Validation.EQUALITY, "not used in the reference modpack")
                .mixins("ObjectiveMixin", "ScoreMixin", "ScoreboardMixin")
                .needs(Fixes.SELECTOR_TYPE_INDEX);
        spec(Fixes.SELECTOR_TAG_CANDIDATE_CACHE, "entity.selectors", Kind.OPTIMIZATION, Validation.EQUALITY, "not used in the reference modpack")
                .needs(Fixes.SELECTOR_TYPE_INDEX);
        spec(Fixes.EVENT_BUS_DIRECT_DISPATCH, "events.dispatch", Kind.OPTIMIZATION, Validation.EQUALITY, "in-game run with a control run")
                .mixins("MinecraftForgeMixin");
        spec(Fixes.STRUCTURE_SEARCH_METRICS, "world.structure_search", Kind.DIAGNOSTIC, Validation.TESTS, "changes nothing: it only measures")
                .mixins("ChunkGeneratorMixin", "StructureCheckMixin");
        spec(Fixes.NO_EMPTY_REGION_FILES, "world.region_io", Kind.OPTIMIZATION, Validation.EQUALITY, "in-game runs with a control run; in the reference modpack it never reached its shortcut")
                .mixins("RegionFileStorageMixin");
        spec(Fixes.DIRECT_TAG_LOOKUP, "registry.tag_lookup", Kind.OPTIMIZATION, Validation.EQUALITY, "90.2 M answers, with a control run; JMH 26.7 to 15.2 ns")
                .supportMixins("TagKeyMixin", "HolderReferenceTagLookupMixin");
        spec(Fixes.SHADER_VERTEX_BULK_WRITE, "render.vertex_submission", Kind.OPTIMIZATION, Validation.EQUALITY, "60,385,848 vertices; control run")
                .supportMixins("BufferBuilderShaderVertexMixin");
        spec(Fixes.ENTITY_VERTEX_BULK_WRITE, "render.vertex_submission", Kind.OPTIMIZATION, Validation.PERFORMANCE, "177,224,923 vertices; all three scenes measured")
                .supportMixins("BufferBuilderEntityVertexMixin");
        spec(Fixes.PARALLEL_STRUCTURE_SEARCH, "world.structure_search", Kind.OPTIMIZATION, Validation.PERFORMANCE, "in-game runs with a control run")
                .mixins("ChunkGeneratorMixin", "StructureCheckMixin")
                .supportMixins("StructureManagerAccessor", "StructureCheckAccessor", "JigsawStructureAccessor");
        spec(Fixes.THREAD_PRIORITIES, "threads.priority", Kind.OPTIMIZATION, Validation.EQUALITY, "in-game runs with a control run")
                .mixins("UtilMixin")
                .yieldsTo("smoothboot");
        spec(Fixes.SOUND_START_NO_WAIT, "audio.channels", Kind.OPTIMIZATION, Validation.EQUALITY, "in-game run with a control run")
                .mixins("compat.CountingChannelPoolMixin", "compat.ChannelAccessMixin")
                .supportMixins("compat.ChannelHandleAccessor");
        spec(Fixes.SOUND_FULL_CHANNELS_NO_WAIT, "audio.channels", Kind.OPTIMIZATION, Validation.EQUALITY, "in-game runs")
                .mixins("compat.ChannelAccessMixin", "compat.SoundEngineExecutorMixin")
                .supportMixins("compat.ChannelHandleAccessor", "compat.CountingChannelPoolMixin");
        spec(Fixes.ENTITY_BOX_INDEX, "entity.spatial_query", Kind.OPTIMIZATION, Validation.PERFORMANCE, "1,901,670 lookups; control run; -5.58 ms per tick in the shootout scene and -3.91 in the horde-blood scene")
                .mixins("EntitySectionBoxIndexMixin", "EntityMixin")
                .yieldsTo("canary", "radium");
        spec(Fixes.LAN_DOUBLE_CLICK_FIX, "ui.input", Kind.CORRECTION, Validation.EQUALITY, "reproduced and fixed; a LAN between two PCs is still untested")
                .mixins("NetworkServerEntryMixin");
        spec(Fixes.PATHFINDING_NEIGHBOR_SKIP, "entity.pathfinding", Kind.OPTIMIZATION, Validation.EQUALITY, "in-game run with a control run")
                .mixins("compat.WalkNodeEvaluatorMixin")
                .supportMixins("compat.BlockStateBaseMixin")
                .yieldsTo("canary", "radium");
        spec(Fixes.TURTLE_EGG_SEARCH_SKIP, "entity.block_search", Kind.OPTIMIZATION, Validation.EQUALITY, "in-game run with a control run")
                .mixins("compat.RemoveBlockGoalMixin")
                .supportMixins("compat.RemoveBlockGoalAccessor", "compat.MoveToBlockGoalAccessor");
        spec(Fixes.LOSTCITIES_STREET_PLAN_CACHE, "world.chunk_generation", Kind.OPTIMIZATION, Validation.EQUALITY, "in-game run with a control run")
                .mixins("compat.HierarchicalStreetPlannerMixin")
                .requireCode("mcjty.lostcities.worldgen.street.HierarchicalStreetPlanner", "75bc036c720c97b9", "<init>", "getBlockLayout", "findActiveAtOrBefore", "findActiveAfter", "isActivePrimaryCandidate", "candidateCoordinate", "selectCount", "selectSecondaryPositions", "hash");
        spec(Fixes.LOSTCITIES_CHUNK_PLAN_CACHE, "world.chunk_generation", Kind.OPTIMIZATION, Validation.EQUALITY, "in-game run with a control run")
                .mixins("compat.ChunkPlanMixin", "compat.LostCityFeatureMixin")
                .requireCode("mcjty.lostcities.worldgen.plan.ChunkPlan", "5062f333a4ed9c01", "characteristics", "buildingInfo")
                .requireCode("mcjty.lostcities.worldgen.plan.ChunkPlanner", "14b4f6de0fc34e67", "characteristics", "buildingInfo", "lambda$characteristics$5", "lambda$buildingInfo$8")
                .requireCode("mcjty.lostcities.worldgen.LostCityFeature", "099afc6f887a1230", "m_142674_");
        spec(Fixes.CREATE_TEXTURE_RACE_FIX, "startup.concurrency", Kind.CORRECTION, Validation.EQUALITY, "race condition on opening")
                .mixins("compat.StitchedSpriteMixin", "compat.CTSpriteShifterMixin")
                .requireCode("net.createmod.catnip.render.StitchedSprite", "bb302ef344453606", "<init>")
                .requireCode("com.simibubi.create.foundation.block.connected.CTSpriteShifter", "da1deb78fdb258e4", "getCT");
        spec(Fixes.ITEMBLACKLIST_SLOT_LOOKUP, "inventory.menu_scan", Kind.OPTIMIZATION, Validation.TESTS, "stateless since 2026-12-20; unit tests (changes in mid-pass, nested passes, exceptions, own getItems()); JMH: 44.1 to 2.1 µs per tick and 432 to 34 µs per JEI recipe; in-game equality still missing")
                .mixins("compat.AbstractContainerMenuMixin")
                .requireCode("github.pitbox46.itemblacklist.mixins.ContainerMixin", "5ea97177f6d3825b", "onDetectAndSendChanges", "onContainerClosed");

        for (FixSpec spec : ALL.values()) {
            for (String mixin : spec.mixins) BY_MIXIN.computeIfAbsent(mixin, k -> new ArrayList<>()).add(spec);
            for (String mixin : spec.supportMixins) BY_MIXIN.computeIfAbsent(mixin, k -> new ArrayList<>()).add(spec);
        }
    }

    private FixSpecs() {}

    private static FixSpec spec(Fix fix, String capability, Kind kind, Validation validation, String evidence) {
        FixSpec spec = new FixSpec(fix, capability, kind, validation, evidence);
        if (ALL.put(fix, spec) != null) throw new IllegalStateException("two specs for " + fix.name);
        return spec;
    }

    public static Collection<FixSpec> all() { return Collections.unmodifiableCollection(ALL.values()); }

    public static FixSpec of(Fix fix) { return ALL.get(fix); }

    /** The specs of a mixin, by its name inside the mixin package; empty if none carries it. */
    public static List<FixSpec> forMixin(String mixin) { return BY_MIXIN.getOrDefault(mixin, List.of()); }
}
