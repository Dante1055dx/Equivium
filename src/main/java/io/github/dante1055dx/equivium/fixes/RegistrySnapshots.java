package io.github.dante1055dx.equivium.fixes;

import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.registries.ForgeRegistry;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Autosave: on every world save Forge writes into level.dat the snapshot of all the registries that are saved to disk
 * ({@code ForgeHooks.writeAdditionalLevelSaveData}: {@code RegistryManager.takeSnapshot(true)} and {@code Snapshot.write()} per registry). In
 * a large modpack there are 29 registries with 30,431 entries: on each save it builds 29 sorted trees ({@code Object2IntRBTreeMap},
 * comparing names) and 30,431 NBT tags. In one measurement that took most of two autosave ticks of 453 and 539 ms (VigiaTick stacks:
 * {@code saveDataTag} 63 %, with {@code Object2IntRBTreeMap.add} 16.4 % and 10.5 %). During a game session the registries do not change.
 * <p>
 * The fix keeps what Forge built the first time (the snapshot map and the NBT tag of each one, the SAME instances) and on every save it
 * checks, in full and without building anything, that no registry changed: the list of registries, and in each one its ids, its names, its aliases, its
 * blocked ids and its overrides, which is everything the snapshot reads. If anything changed (another world, another mod list), it lets Forge build it again.
 * The instances are reused rather than copies: the order in which a {@code CompoundTag} writes its keys depends on its internal {@code HashMap}, and
 * {@code copy()} builds it with a different capacity; by reusing them, the bytes of the file are the same.
 * <p>
 * CHECK: Forge builds the snapshot on every save (that is what gets written) and each tag is compared byte by byte with the saved one; so is the
 * order of the registries. Each save leaves a line in {@code equivium/<session>/saves.jsonl} with the ms of both paths.
 */
public final class RegistrySnapshots {
    /** What Forge's snapshot reads from the registries. The mixin supplies it with the real fields of RegistryManager and ForgeRegistry. */
    public interface Source {
        /** The names of the registries that are saved to disk, in the order in which {@code takeSnapshot(true)} traverses them. */
        Iterable<ResourceLocation> persisted();

        Object registry(ResourceLocation name);

        /** id → value. */
        Map<Integer, ?> ids(Object registry);

        /** name → value (this is where the name of each id comes from). */
        Map<?, ?> names(Object registry);

        Map<?, ?> aliases(Object registry);

        Set<Integer> blocked(Object registry);

        /** Overrides: name → owner mod ({@code ForgeRegistry.getOverrideOwners()}). */
        Map<?, String> overrides(Object registry);
    }

    /** What the snapshot reads from a registry, as it was when it was built. */
    static final class State {
        final ResourceLocation name;
        final Object registry;
        final int[] ids;
        final Object[] values, keys, byKey;
        final Map<?, ?> aliases;
        final Set<Integer> blocked;
        final Map<?, String> overrides;

        State(Source f, ResourceLocation name) {
            this.name = name;
            registry = f.registry(name);
            Map<Integer, ?> m = f.ids(registry);
            ids = new int[m.size()];
            values = new Object[m.size()];
            int i = 0;
            for (Map.Entry<Integer, ?> e : m.entrySet()) {
                ids[i] = e.getKey();
                values[i++] = e.getValue();
            }
            Map<?, ?> n = f.names(registry);
            keys = new Object[n.size()];
            byKey = new Object[n.size()];
            i = 0;
            for (Map.Entry<?, ?> e : n.entrySet()) {
                keys[i] = e.getKey();
                byKey[i++] = e.getValue();
            }
            aliases = new HashMap<>(f.aliases(registry));
            blocked = new HashSet<>(f.blocked(registry));
            overrides = new HashMap<>(f.overrides(registry));
        }

        /** Is it still the same? Walks the maps without building anything: same pairs in the same order (the objects, by identity). */
        boolean sameAs(Source f) {
            if (f.registry(name) != registry) return false;
            Map<Integer, ?> m = f.ids(registry);
            if (m.size() != ids.length) return false;
            int i = 0;
            for (Map.Entry<Integer, ?> e : m.entrySet()) {
                if (e.getKey() != ids[i] || e.getValue() != values[i]) return false;
                i++;
            }
            Map<?, ?> n = f.names(registry);
            if (n.size() != keys.length) return false;
            i = 0;
            for (Map.Entry<?, ?> e : n.entrySet()) {
                if (e.getKey() != keys[i] || e.getValue() != byKey[i]) return false;
                i++;
            }
            return aliases.equals(f.aliases(registry)) && blocked.equals(f.blocked(registry)) && overrides.equals(f.overrides(registry));
        }
    }

    /** A snapshot built by Forge and what it read. */
    static final class Saved {
        final Map<ResourceLocation, ForgeRegistry.Snapshot> map;
        final List<State> states;
        final Map<ForgeRegistry.Snapshot, ResourceLocation> nameBySnapshot = new IdentityHashMap<>();
        final Map<ResourceLocation, CompoundTag> nbt = new HashMap<>();
        final int entryCount;

        Saved(Map<ResourceLocation, ForgeRegistry.Snapshot> snapshots, Source f) {
            this.map = snapshots;
            List<State> list = new ArrayList<>();
            int n = 0;
            for (ResourceLocation name : f.persisted()) {
                State e = new State(f, name);
                list.add(e);
                n += e.ids.length;
            }
            states = list;
            entryCount = n;
            for (Map.Entry<ResourceLocation, ForgeRegistry.Snapshot> e : snapshots.entrySet()) nameBySnapshot.put(e.getValue(), e.getKey());
        }

        boolean sameAs(Source f) {
            int i = 0;
            for (ResourceLocation name : f.persisted()) {
                if (i >= states.size() || states.get(i).name != name || !states.get(i).sameAs(f)) return false;
                i++;
            }
            return i == states.size();
        }
    }

    /** State of a save in progress: between {@link #snapshot} and {@link #finish} (per thread: the client also saves when creating a world). */
    private static final class InProgress {
        Saved used, building, comparing;
        Map<ForgeRegistry.Snapshot, ResourceLocation> freshNames;
        boolean hit;
        long nsOriginal, nsCheck, nsCompare;
        int mismatches;
    }

    private static final Fix FIX = Fixes.REGISTRY_SNAPSHOT_REUSE;
    private static final ThreadLocal<InProgress> IN_PROGRESS = new ThreadLocal<>();
    private static Saved saved;
    /** Where the line for each save goes (Equivium sends it to saves.jsonl). */
    public static volatile Consumer<Map<String, Object>> output = m -> {};

    private RegistrySnapshots() {}

    /** In place of {@code RegistryManager.takeSnapshot(true)} inside {@code ForgeHooks.writeAdditionalLevelSaveData}. */
    public static synchronized Map<ResourceLocation, ForgeRegistry.Snapshot> snapshot(Source f, Supplier<Map<ResourceLocation, ForgeRegistry.Snapshot>> original) {
        FIX.reread(); // the test harness alternates the mode between saves (ABBA); what is saved is checked in full on each one all the same
        Mode mode = FIX.mode();
        if (mode == Mode.OFF) return original.get();
        InProgress c = new InProgress();
        IN_PROGRESS.set(c);
        FIX.runs.increment();
        if (mode == Mode.CHECK) {
            long t = System.nanoTime();
            Map<ResourceLocation, ForgeRegistry.Snapshot> fresh = original.get();
            c.nsOriginal += System.nanoTime() - t;
            try {
                t = System.nanoTime();
                boolean valid = saved != null && saved.sameAs(f);
                c.nsCheck = System.nanoTime() - t;
                c.freshNames = new IdentityHashMap<>();
                for (Map.Entry<ResourceLocation, ForgeRegistry.Snapshot> e : fresh.entrySet()) c.freshNames.put(e.getValue(), e.getKey());
                if (valid) {
                    c.hit = true;
                    c.comparing = saved;
                    FIX.skips.increment();
                    if (!new ArrayList<>(fresh.keySet()).equals(new ArrayList<>(saved.map.keySet()))) {
                        c.mismatches++;
                        FIX.mismatch("registry order: Forge " + fresh.keySet() + " · saved " + saved.map.keySet());
                    }
                } else {
                    c.building = saved = new Saved(fresh, f);
                }
            } catch (RuntimeException | LinkageError e) {
                FIX.recordFailure(e);
                IN_PROGRESS.remove();
            }
            return fresh;
        }
        try {
            long t = System.nanoTime();
            boolean valid = saved != null && saved.sameAs(f);
            c.nsCheck = System.nanoTime() - t;
            if (valid) {
                c.hit = true;
                c.used = saved;
                FIX.skips.increment();
                return saved.map;
            }
        } catch (RuntimeException | LinkageError e) {
            FIX.recordFailure(e);
            IN_PROGRESS.remove();
            return original.get();
        }
        long t = System.nanoTime();
        Map<ResourceLocation, ForgeRegistry.Snapshot> map = original.get();
        c.nsOriginal += System.nanoTime() - t;
        try {
            c.used = saved = new Saved(map, f);
        } catch (RuntimeException | LinkageError e) {
            FIX.recordFailure(e);
            saved = null;
            IN_PROGRESS.remove();
        }
        return map;
    }

    /** In place of {@code Snapshot.write()} inside {@code ForgeHooks.writeAdditionalLevelSaveData}. */
    public static synchronized CompoundTag write(ForgeRegistry.Snapshot snapshot, Supplier<CompoundTag> original) {
        InProgress c = IN_PROGRESS.get();
        if (c == null) return original.get();
        if (c.used != null) {
            ResourceLocation name = c.used.nameBySnapshot.get(snapshot);
            CompoundTag built = name == null ? null : c.used.nbt.get(name);
            if (built != null) return built;
            long t = System.nanoTime();
            CompoundTag newTag = original.get();
            c.nsOriginal += System.nanoTime() - t;
            if (name != null) c.used.nbt.put(name, newTag);
            return newTag;
        }
        long t = System.nanoTime();
        CompoundTag fresh = original.get();
        c.nsOriginal += System.nanoTime() - t;
        try {
            ResourceLocation name = c.freshNames == null ? null : c.freshNames.get(snapshot);
            if (name == null) return fresh;
            if (c.building != null) c.building.nbt.put(name, fresh);
            if (c.comparing != null) {
                t = System.nanoTime();
                CompoundTag built = c.comparing.nbt.get(name);
                FIX.comparisons.increment();
                // Negative control: the saved one predates the registry's change (it lacks the last key), the failure that could really happen.
                if (built != null && FIX.control()) built = stale(built);
                String diff = built == null ? "was not saved" : firstMismatch(bytes(fresh), bytes(built));
                if (diff != null) {
                    c.mismatches++;
                    FIX.mismatch(name + ": " + diff);
                }
                c.nsCompare += System.nanoTime() - t;
            }
        } catch (RuntimeException | LinkageError e) {
            FIX.recordFailure(e);
        }
        return fresh;
    }

    /** Negative control: the snapshot without the last of its entries, as if the registry had grown and nobody noticed. */
    static CompoundTag stale(CompoundTag snapshot) {
        CompoundTag old = snapshot.copy();
        net.minecraft.nbt.ListTag ids = old.getList("ids", net.minecraft.nbt.Tag.TAG_COMPOUND);
        if (!ids.isEmpty()) ids.remove(ids.size() - 1);
        return old;
    }

    /** On returning from {@code writeAdditionalLevelSaveData}: the line for the save. */
    public static synchronized void finish() {
        InProgress c = IN_PROGRESS.get();
        if (c == null) return;
        IN_PROGRESS.remove();
        Saved g = c.used != null ? c.used : c.comparing != null ? c.comparing : c.building;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("mode", FIX.mode().name());
        m.put("hit", c.hit);
        m.put("forge_ms", ms(c.nsOriginal));
        m.put("check_ms", ms(c.nsCheck));
        if (FIX.mode() == Mode.CHECK) {
            m.put("compare_ms", ms(c.nsCompare));
            m.put("mismatches", c.mismatches);
        }
        if (g != null) {
            m.put("registries", g.states.size());
            m.put("entries", g.entryCount);
        }
        output.accept(m);
    }

    /** For switching worlds in the tests and on shutdown: forgets the saved snapshot. */
    public static synchronized void forget() {
        saved = null;
    }

    private static double ms(long ns) { return Math.round(ns / 1e4) / 100.0; }

    static byte[] bytes(CompoundTag t) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream(1 << 16);
            NbtIo.write(t, new DataOutputStream(b));
            return b.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** null if they are equal; otherwise, where they differ. */
    static String firstMismatch(byte[] a, byte[] b) {
        int i = Arrays.mismatch(a, b);
        return i < 0 ? null : "differ at byte " + i + " (lengths " + a.length + " and " + b.length + ")";
    }

    /** Only for tests: the saved snapshot. */
    static synchronized Map<ResourceLocation, ForgeRegistry.Snapshot> savedForTests() {
        return saved == null ? Collections.emptyMap() : saved.map;
    }

    /** Only for tests (negative control): the saved tag of a registry. */
    static synchronized CompoundTag savedNbtForTests(ResourceLocation name) {
        return saved == null ? null : saved.nbt.get(name);
    }
}
