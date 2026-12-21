package io.github.dante1055dx.equivium.fixes;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Supplier;

/**
 * Equivium's fixes. Each one has a mode: ON, CHECK (computes both the original path and the new one, counts the mismatches and ALWAYS returns
 * the original result) or OFF (when OFF at startup, its mixins are not even applied). The mode comes, in this order, from
 * {@code -Dequivium.fix.<name>=on|check|off}, from {@code config/equivium-common.toml} ({@link FixConfig}) and from the default.
 * No game classes: the mixin plugin uses it too, before Forge has loaded anything.
 */
public final class Fixes {
    public enum Mode { ON, CHECK, OFF }

    public static final class Fix {
        /** The public name: the configuration key and the one in {@code -Dequivium.fix.<name>}. */
        public final String name, description;
        /** The name it had before 0.1.0-alpha.1 ({@link LegacyNames}), still accepted; null if it never had another one. */
        public final String legacyName;
        public final Mode defaultMode;
        private volatile Mode mode;
        /** {@code -Dequivium.control.<name>=true} (or with the legacy name), read once at startup. */
        private volatile boolean control;
        /** runs: times it ran; skips: times the work was saved; comparisons and mismatches: only in CHECK. */
        public final LongAdder runs = new LongAdder(), skips = new LongAdder(), comparisons = new LongAdder(), mismatches = new LongAdder();
        private volatile String firstMismatch, mixinState = "undecided", failure;
        /** Where the mode came from: {@code argument} ({@code -D}), {@code file} ({@code equivium-common.toml}) or {@code default}. */
        private volatile String source;
        /** The fix's own fields for the summary (set by the fix; null if it has none). */
        volatile Supplier<Map<String, Object>> extra;

        Fix(String name, String description, Mode defaultMode) {
            this.name = name;
            this.legacyName = LegacyNames.fix(name);
            this.description = description;
            this.defaultMode = defaultMode;
            this.control = SystemProperties.flag("control." + name);
            Mode fromArgument = property(name), fromFile = fromArgument == null ? FixConfig.mode(name, legacyName) : null;
            this.mode = fromArgument != null ? fromArgument : fromFile != null ? fromFile : defaultMode;
            this.source = fromArgument != null ? "argument" : fromFile != null ? "file" : "default";
        }

        /** Where the mode came from: {@code argument}, {@code file} or {@code default}. */
        public String source() { return source; }

        /** The fix's mode; OFF if it failed (see {@link #recordFailure(Throwable)}). */
        public Mode mode() { return failure != null ? Mode.OFF : mode; }

        /**
         * Negative control for the fixes of other mods: the new path is deliberately wrong and CHECK has to count it. Never with ON: it would
         * change the game.
         */
        public boolean control() { return control && mode() == Mode.CHECK; }

        /** Tests only: in the game the mode is set at startup. */
        void setModeForTests(Mode m) { mode = m; }

        /** Tests only: in the game the control is set at startup. */
        void setControlForTests(boolean c) { control = c; }

        /**
         * Reads {@code -Dequivium.fix.<name>} again if it is set (a value that is not understood leaves the mode as it was). The tester changes it
         * between saves to switch at runtime; registry_snapshot_reuse rereads it at the start of every save (one every 5 minutes). If the fix was
         * OFF at startup its mixin was not applied, and changing it later does nothing.
         */
        public void reread() {
            Mode m = property(name);
            if (m != null) {
                mode = m;
                source = "argument";
            }
        }

        /** Tests only: counters, first mismatch and failure back to zero. */
        void resetForTests() {
            for (LongAdder c : new LongAdder[] {runs, skips, comparisons, mismatches}) c.reset();
            firstMismatch = null;
            failure = null;
        }

        public void mismatch(String detail) {
            mismatches.increment();
            if (firstMismatch == null) firstMismatch = detail.length() > 600 ? detail.substring(0, 600) + "…" : detail;
        }

        /** An unexpected error inside the fix: it stays OFF until the game closes, and the summary says so. */
        public void recordFailure(Throwable t) {
            if (failure == null) failure = t.toString();
        }

        public String failure() { return failure; }

        public void mixinState(String state) { mixinState = state; }

        /** For fixes in other packages (those in this package set the field). */
        public void extra(Supplier<Map<String, Object>> e) { extra = e; }

        public Map<String, Object> fields() {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("fix", name);
            c.put("mode", mode().name());
            c.put("source", source);
            c.put("mixin", mixinState);
            c.put("runs", runs.sum());
            c.put("skips", skips.sum());
            if (mode == Mode.CHECK) {
                c.put("comparisons", comparisons.sum());
                c.put("mismatches", mismatches.sum());
            }
            Supplier<Map<String, Object>> e = extra;
            if (e != null) c.putAll(e.get());
            if (firstMismatch != null) c.put("first_mismatch", firstMismatch);
            if (failure != null) c.put("failure", failure);
            return c;
        }
    }

    private static final Map<String, Fix> ALL = new LinkedHashMap<>();

    public static final Fix REGISTRY_SNAPSHOT_REUSE = register("registry_snapshot_reuse",
            "Forge: the registry snapshot written into every level.dat is built once and reused while no registry changes (checked in full on every "
                    + "save). Same bytes in the file.",
            Mode.ON);

    public static final Fix ENTITY_COLLISION_SECTION_SKIP = register("entity_collision_section_skip",
            "Vanilla: when an entity moves, it asks for the boxes of the entities it may collide with, and vanilla checks every entity in the nearby "
                    + "sections one by one. Now each section with no collidable entity is skipped (one counter per section). Same list. uses: queries; "
                    + "shortcuts: sections skipped.",
            Mode.ON);
    public static final Fix SELECTOR_TYPE_INDEX = register("selector_type_index",
            "Vanilla: an @e[type=...] selector without a distance walks ALL entities of each level and tests them one by one (some data packs run "
                    + "several per tick). Now each level keeps its entities by type, in vanilla order, and the selector walks only the entities of its type or "
                    + "type tag (when that is the first option). Same list, same order. uses: searches; shortcuts: entities not walked.",
            Mode.ON);
    public static final Fix SELECTOR_SCORE_INDEX = register("selector_score_index",
            "Vanilla: an @e[scores={...}] selector without type or distance walks ALL entities of each level. Now each objective knows which "
                    + "entities ever had a score in it, and the selector walks only those (when scores is the first option), in vanilla order. Same list. "
                    + "Needs the index of selector_type_index. uses: searches; shortcuts: entities not walked.",
            Mode.ON);
    public static final Fix SELECTOR_TAG_CANDIDATE_CACHE = register("selector_tag_candidate_cache",
            "Equivium (selector_type_index): the candidates of a type tag (its types merged by spawn order) are kept and reused while the level adds "
                    + "or removes no entity. Same list. uses: tag searches; shortcuts: merges saved.",
            Mode.ON);
    public static final Fix EVENT_BUS_DIRECT_DISPATCH = register("event_bus_direct_dispatch",
            "Forge: the event bus calls each listener through two megamorphic calls (the loop and ASMEventHandler). Now each frequently used "
                    + "listener list is compiled into a class with the listeners as constants and direct calls, only if the eventbus bytecode is the reviewed "
                    + "6.2.33. Same listeners, same order, same rules (cancellation, generic filter, phases, errors).",
            Mode.ON);
    public static final Fix STRUCTURE_SEARCH_METRICS = register("structure_search_metrics",
            "Observer (changes nothing): each structure search (/locate, explorer and treasure maps, Eye of Ender, dolphins) writes a line to "
                    + "structure_search.jsonl with its time split into disk reads, candidate checks and chunk loads. uses: searches measured.",
            Mode.OFF);
    public static final Fix NO_EMPTY_REGION_FILES = register("no_empty_region_files",
            "Vanilla: to read which structures a chunk stores, in a region that is not on disk, it creates an empty region file, keeps it open and "
                    + "reads nothing (a /locate or a map can leave hundreds of empty files). Now, if the region is not open and its file does not exist or is "
                    + "0 bytes, there is nothing to read: the read is skipped and nothing is created. Same data read. uses: reads; shortcuts: reads without "
                    + "data.",
            Mode.ON);
    public static final Fix DIRECT_TAG_LOOKUP = register("direct_tag_lookup",
            "Vanilla: every time the game or a mod asks whether a block, item or entity has a tag, it computes a hash and sometimes compares "
                    + "strings. Now each tag has a number and each block its list of tags. Same answers. No use counters.",
            Mode.ON);
    public static final Fix SHADER_VERTEX_BULK_WRITE = register("shader_vertex_bulk_write",
            "Vanilla: entity and block vertices are written in one go only if their format is exactly vanilla's. With a shader pack, Oculus appends "
                    + "data at the end and every vertex falls back to being written element by element. Now the identical leading part is written in one go, "
                    + "and Oculus still writes the rest. Same bytes. uses: vertices (in steps of 4096).",
            Mode.ON);
    public static final Fix ENTITY_VERTEX_BULK_WRITE = register("entity_vertex_bulk_write",
            "Vanilla: each vertex of entities and items is written in 17 pieces, each checking the buffer bounds. Now the same bytes go in 10 writes "
                    + "with the bounds checked once. The first 256 vertices are written by vanilla and compared. uses: vertices (in steps of 4096).",
            Mode.ON);
    // Off by default: experimental, validated separately before being turned on.
    public static final Fix PARALLEL_STRUCTURE_SEARCH = register("parallel_structure_search",
            "Experimental, off by default. Vanilla: /locate, maps, the Eye of Ender and dolphins search structures ring by ring and test each "
                    + "candidate one after another on the server thread, with the world paused (up to several seconds). Now, when vanilla needs a candidate "
                    + "(does the structure fit in this chunk?, which depends only on the seed and the generator), worker threads compute the next ones of the "
                    + "ring with the same vanilla function, at most one window ahead, and vanilla takes the finished answer (or waits for the one in progress) "
                    + "instead of computing it. Same answer, in the same tick. Only reviewed vanilla structures. uses: rings planned; shortcuts: answers "
                    + "delivered.",
            Mode.OFF);
    public static final Fix THREAD_PRIORITIES = register("thread_priorities",
            "Experimental, off by default. Vanilla gives the integrated server priority 8 on machines with more than 4 processors, and worker "
                    + "threads inherit the priority of their creator. Now, following the idea of Smooth Boot (Reloaded), Worker-Main threads (terrain, light "
                    + "and others) run at 1, the integrated server at 5 (the same as the render thread) and IO-Worker threads (region files) at 3. It changes "
                    + "no result: it only changes which thread the operating system favours when the CPU is saturated. The effect depends on the processor and "
                    + "has only been measured on one machine. The dedicated server is not touched. CHECK: applies the same priorities and counts every thread "
                    + "that has a different one. uses: threads adjusted.",
            Mode.OFF);

    // Fixes for other mods: if the mod is missing, or its code is not the reviewed one, the mixin is not applied (EquiviumMixinPlugin).
    public static final Fix SOUND_START_NO_WAIT = register("sound_start_no_wait",
            "Vanilla: for every new sound, the render thread waits until the sound thread has finished its whole queue to know whether a channel is "
                    + "free. Now, if one is spare, it reserves it and continues, and the sound thread creates it on its turn. Same sounds, in the same order; "
                    + "with all channels busy it waits as before. uses: sounds; shortcuts: waits saved.",
            Mode.ON);
    public static final Fix SOUND_FULL_CHANNELS_NO_WAIT = register("sound_full_channels_no_wait",
            "Vanilla: with all sound channels busy, the render thread waits for the sound thread to finish its whole queue only to learn there is no "
                    + "channel and drop the sound (with heavy sound mods, frames of several seconds). Now, if no sound tick is pending (the only thing that "
                    + "frees channels), it knows without waiting. Same sounds. uses: requests vanilla would wait for; shortcuts: waits saved.",
            Mode.ON);
    public static final Fix ENTITY_BOX_INDEX = register("entity_box_index",
            "Vanilla: every search for nearby entities (collisions, pushing, hits, projectiles, AI) asks every "
                    + "entity of the 16x16x16 section for its box, one by one. Now an index by slices jumps to those that can touch it. Same entities, in the "
                    + "same order. Server only. One in every 1024 searches is compared with vanilla and, if it ever differed, the fix turns itself off.",
            Mode.OFF);
    public static final Fix LAN_DOUBLE_CLICK_FIX = register("lan_double_click_fix",
            "Fix. Vanilla: when joining a LAN game with a double click, the entry switches screens but reports the click as not handled, and the "
                    + "already closed screen keeps passing it to its buttons; if a mod changes them on close, the game crashes "
                    + "(ConcurrentModificationException). Now it reports the click as handled, like a saved server entry does. CHECK also applies it. uses: "
                    + "clicks on LAN games; shortcuts: double-click joins.",
            Mode.ON);
    public static final Fix PATHFINDING_NEIGHBOR_SKIP = register("pathfinding_neighbor_skip",
            "Vanilla: during pathfinding, every node checks its 24 neighbours for blocks that burn, prick or wet. Now it is known per block which "
                    + "ones can do nothing and, if none of them can, they are not checked. Same paths. uses: nodes; shortcuts: nodes not checked.",
            Mode.ON);
    public static final Fix TURTLE_EGG_SEARCH_SKIP = register("turtle_egg_search_skip",
            "Vanilla: every zombie looks for turtle eggs by checking up to 15,000 blocks. Now, if no nearby section contains turtle eggs, the search "
                    + "is skipped. Same behaviour and same randomness. uses: searches; shortcuts: searches skipped.",
            Mode.ON);
    public static final Fix LOSTCITIES_STREET_PLAN_CACHE = register("lostcities_street_plan_cache",
            "The Lost Cities: while generating terrain it built the street plan of the whole city block up to five times per chunk. Now it builds it "
                    + "once and remembers it. Same cities. uses: plans requested; shortcuts: plans already built.",
            Mode.ON);
    public static final Fix LOSTCITIES_CHUNK_PLAN_CACHE = register("lostcities_chunk_plan_cache",
            "The Lost Cities: while generating the city of a chunk it recomputed the same border neighbours thousands of times. Now it remembers "
                    + "them until that chunk is finished. Same cities. uses: queries; shortcuts: answers remembered.",
            Mode.ON);
    public static final Fix CREATE_TEXTURE_RACE_FIX = register("create_texture_race_fix",
            "Fix. Create and its add-ons: on startup they registered their textures from several threads into tables that are not thread-safe, and "
                    + "sometimes the game did not start. Now one at a time. Only when the Create code is the reviewed one (identical in 6.0.6 "
                    + "and 6.0.8). CHECK also applies it. uses: textures registered.",
            Mode.ON);

    public static final Fix ITEMBLACKLIST_SLOT_LOOKUP = register("itemblacklist_slot_lookup",
            "Item Blacklist: for every slot of a menu it rebuilt the list of all its slots, every tick and thousands "
                    + "of times while JEI builds its recipes on world join. Now it reads only the slot it looks at, storing nothing. Same decisions. uses: "
                    + "with the original (the menu has its own list); shortcuts: direct reads.",
            Mode.OFF);

    private Fixes() {}

    private static Fix register(String name, String description, Mode defaultMode) {
        Fix f = new Fix(name, description, defaultMode);
        ALL.put(name, f);
        return f;
    }

    public static Collection<Fix> all() { return Collections.unmodifiableCollection(ALL.values()); }

    /** By name (the current one). */
    public static Fix byName(String name) { return ALL.get(name); }

    /** The mode given by {@code -Dequivium.fix.<name>} (or its legacy form, see {@link SystemProperties}); null if none or not understood. */
    static Mode property(String name) { return modeOf(SystemProperties.get("fix." + name)); }

    /** The value written for each mode: on, check or off. */
    public static String label(Mode m) {
        return switch (m) {
            case ON -> "on";
            case CHECK -> "check";
            case OFF -> "off";
        };
    }

    /**
     * on, check or off (also true, active, enabled, false and disabled), or the values used before 0.1.0-alpha.1: activo, comprobar and apagado;
     * in any case. Null if it is none of them.
     */
    static Mode modeOf(String v) {
        if (v == null || v.isBlank()) return null;
        return switch (v.strip().toUpperCase(Locale.ROOT)) {
            case "ON", "TRUE", "ACTIVE", "ENABLED", "ACTIVO" -> Mode.ON;
            case "CHECK", "COMPROBAR" -> Mode.CHECK;
            case "OFF", "FALSE", "DISABLED", "APAGADO" -> Mode.OFF;
            default -> null;
        };
    }

    public static String modeSummary() {
        StringBuilder s = new StringBuilder();
        for (Fix f : ALL.values()) {
            s.append(s.length() == 0 ? "" : ", ").append(f.name).append('=').append(label(f.mode()));
            if (!"default".equals(f.source)) s.append(" (").append("argument".equals(f.source) ? "Java argument" : "config file").append(')');
        }
        return s.toString();
    }
}
