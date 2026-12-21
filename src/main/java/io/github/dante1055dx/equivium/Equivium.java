package io.github.dante1055dx.equivium;

import com.mojang.logging.LogUtils;
import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.EntityCollisions;
import io.github.dante1055dx.equivium.fixes.FixConfig;
import io.github.dante1055dx.equivium.fixes.RegistrySnapshots;
import io.github.dante1055dx.equivium.fixes.StructureSearch;
import io.github.dante1055dx.equivium.fixes.ThreadPriorities;
import io.github.dante1055dx.equivium.fixes.NoEmptyRegionFiles;
import io.github.dante1055dx.equivium.fixes.SelectorScoreIndex;
import io.github.dante1055dx.equivium.fixes.SelectorTypeIndex;
import io.github.dante1055dx.equivium.fixes.eventbus.DirectDispatch;
import io.github.dante1055dx.equivium.fixes.compat.PathfindingNeighbors;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import org.slf4j.Logger;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Equivium: general performance for Forge 1.20.1 (vanilla and Forge). Each fix does the same thing with less work and has OFF, CHECK and ON modes
 * ({@link Fixes}).
 */
@Mod(Equivium.ID)
public final class Equivium {
    public static final String ID = "equivium";
    private static final Logger LOG = LogUtils.getLogger();
    /** thread_priorities: whether the running server is the integrated one, and its ticks since it started (only the server thread touches them). */
    private static volatile boolean integratedServer;
    private static int ticks;

    public Equivium() {
        RegistrySnapshots.output = line -> {
            DiagnosticLog.append("saves.jsonl", "save", line);
            LOG.info("Equivium registry_snapshot_reuse: {}", line);
        };
        // With parallel_structure_search OFF at startup the class is never touched (nothing from the structure search gets loaded).
        boolean structureSearch = Fixes.PARALLEL_STRUCTURE_SEARCH.mode() != Fixes.Mode.OFF;
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent e) -> {
            DiagnosticLog.counters("server_stopped");
            RegistrySnapshots.forget();
            if (structureSearch) StructureSearch.close();
        });
        // entity_collision_section_skip, selector_type_index and event_bus_direct_dispatch run many times per tick: the mode (and the negative control) is re-read once per tick,
        // not on every query. With OFF at startup their mixin was not applied and re-reading would change nothing.
        boolean collisions = Fixes.ENTITY_COLLISION_SECTION_SKIP.mode() != Fixes.Mode.OFF;
        boolean selectorTypes = Fixes.SELECTOR_TYPE_INDEX.mode() != Fixes.Mode.OFF;
        // selector_score_index uses the index and the selector mixins of selector_type_index: without them it has no way in.
        boolean selectorScores = selectorTypes && Fixes.SELECTOR_SCORE_INDEX.mode() != Fixes.Mode.OFF;
        boolean eventBus = Fixes.EVENT_BUS_DIRECT_DISPATCH.mode() != Fixes.Mode.OFF;
        boolean regionFiles = Fixes.NO_EMPTY_REGION_FILES.mode() != Fixes.Mode.OFF;
        // thread_priorities: its mixin wraps the thread factories of Util; the render thread is handled by {@link Client}; here, the integrated server
        // at startup (the dedicated one is left alone) and a count of the threads in priorities.jsonl (tick 200, every 6000 ticks and on stop).
        boolean priorities = Fixes.THREAD_PRIORITIES.mode() != Fixes.Mode.OFF;
        if (priorities) {
            MinecraftForge.EVENT_BUS.addListener((ServerAboutToStartEvent e) -> {
                MinecraftServer server = e.getServer();
                integratedServer = !server.isDedicatedServer();
                ticks = 0;
                if (integratedServer) ThreadPriorities.adjust(server.getRunningThread(), true);
            });
            MinecraftForge.EVENT_BUS.addListener((ServerStoppingEvent e) -> recount("on_stop"));
        }
        // pathfinding_neighbor_skip stores what each block does according to its tags: when the tags are reloaded it is worked out again.
        if (Fixes.PATHFINDING_NEIGHBOR_SKIP.mode() != Fixes.Mode.OFF) MinecraftForge.EVENT_BUS.addListener((TagsUpdatedEvent e) -> PathfindingNeighbors.tagsReloaded());
        if (collisions || selectorTypes || eventBus || regionFiles || priorities) {
            MinecraftForge.EVENT_BUS.addListener((TickEvent.ServerTickEvent e) -> {
                if (e.phase != TickEvent.Phase.START) return;
                if (collisions) EntityCollisions.reread();
                if (selectorTypes) SelectorTypeIndex.reread();
                if (selectorScores) SelectorScoreIndex.reread();
                if (eventBus) DirectDispatch.reread();
                if (regionFiles) NoEmptyRegionFiles.reread();
                if (priorities) {
                    ThreadPriorities.reread();
                    if (++ticks == 200 || ticks % 6000 == 0) recount("tick_" + ticks);
                }
            });
        }
        LOG.info("Equivium: version {}", Version.fields());
        DiagnosticLog.append("version.jsonl", "version", Version.fields());
        LOG.info("Equivium: fixes {}", Fixes.modeSummary());
        // config/equivium-common.toml was already read when the fixes were created (before the mixins); here it is created or completed for next time.
        LOG.info("Equivium: config {}", FixConfig.complete(Fixes.all()));
        for (String warning : FixConfig.warnings()) LOG.warn("Equivium: config: {}", warning);
    }

    /** thread_priorities: the render thread, when the client sets up (on that thread). Client only. */
    @Mod.EventBusSubscriber(modid = ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
    public static final class Client {
        private Client() {}

        @SubscribeEvent
        public static void setup(FMLClientSetupEvent e) {
            if (Fixes.THREAD_PRIORITIES.mode() != Fixes.Mode.OFF) e.enqueueWork(() -> ThreadPriorities.adjust(Thread.currentThread(), true));
        }
    }

    /** thread_priorities: one line in priorities.jsonl with the threads per group and priority (in CHECK it also adds up its differences). */
    private static void recount(String when) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("when", when);
        line.putAll(ThreadPriorities.recount(integratedServer));
        DiagnosticLog.append("priorities.jsonl", "recount", line);
    }
}
