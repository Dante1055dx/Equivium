package io.github.dante1055dx.equivium.bootstrap;

import io.github.dante1055dx.equivium.bootstrap.FixSpecs.FixSpec;
import io.github.dante1055dx.equivium.bootstrap.FixSpecs.Requirement;
import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import net.minecraftforge.fml.loading.LoadingModList;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/** Decides which mixins are applied: the mixin of a fix that is OFF at startup is not applied (zero cost). Outside the mixin package: Mixin loads it separately. */
public final class EquiviumMixinPlugin implements IMixinConfigPlugin {
    private static final String PACKAGE = "io.github.dante1055dx.equivium.mixin.";
    private static final Map<Fix, Set<String>> APPLIED = new HashMap<>();
    private static final Map<Fix, String> PROBLEMS = new HashMap<>();

    /** Empty if the fix can go ahead; otherwise, why not. Looked at once per fix. */
    private static synchronized String problem(Fix fix) {
        String problem = PROBLEMS.get(fix);
        if (problem == null) PROBLEMS.put(fix, problem = findProblem(FixSpecs.of(fix), m -> LoadingModList.get() != null && LoadingModList.get().getModFileById(m) != null));
        return problem;
    }

    static String findProblem(FixSpec spec, Predicate<String> hasMod) {
        if (spec.fix.mode() == Mode.OFF) return "OFF at startup";
        // Whoever set it by hand (argument or file) wins: only the default value yields.
        if (spec.fix.source().equals("default")) for (String m : spec.yieldsTo()) if (hasMod.test(m)) return "yields to " + m + ", which touches the same thing (" + spec.capability + ")";
        if (spec.needs() != null) {
            String problem = findProblem(FixSpecs.of(spec.needs()), hasMod);
            if (!problem.isEmpty()) return "needs " + spec.needs().name + ": " + problem;
        }
        for (Requirement q : spec.requirements()) {
            // The .class exactly as it comes in the jar, without going through any transformer.
            try (InputStream in = MixinService.getService().getResourceAsStream(q.className().replace('.', '/') + ".class")) {
                if (in == null) return "the mod is not present (" + q.className() + ")";
                ClassNode node = new ClassNode();
                new ClassReader(in.readAllBytes()).accept(node, 0);
                String fingerprint = Fingerprint.of(node, q.methods());
                if (!fingerprint.equals(q.fingerprint())) return "the code of " + q.className() + " is not the reviewed one (fingerprint " + fingerprint + ")";
            } catch (IOException | RuntimeException e) {
                return "could not read " + q.className() + ": " + e;
            }
        }
        return "";
    }

    private static boolean isUsable(Fix fix) { return problem(fix).isEmpty(); }

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() { return null; }

    @Override
    public boolean shouldApplyMixin(String target, String mixin) {
        List<FixSpec> specs = FixSpecs.forMixin(mixin.substring(PACKAGE.length()));
        boolean applies = false;
        for (FixSpec spec : specs) if (isUsable(spec.fix)) applies = true;
        if (!applies) for (FixSpec spec : specs) spec.fix.mixinState("not applied: " + problem(spec.fix));
        return applies;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() { return null; }

    @Override
    public void preApply(String target, ClassNode clazz, String mixin, IMixinInfo info) {}

    @Override
    public void postApply(String target, ClassNode clazz, String mixin, IMixinInfo info) {
        // The changes a mixin cannot make (ModPatches): only if the fix is applied, and counting what was changed.
        if (mixin.equals(PACKAGE + "BufferBuilderShaderVertexMixin")) recordChanges(Fixes.SHADER_VERTEX_BULK_WRITE, target, ModPatches.vertices(clazz));
        if (mixin.equals(PACKAGE + "BufferBuilderEntityVertexMixin")) recordChanges(Fixes.ENTITY_VERTEX_BULK_WRITE, target, ModPatches.entityVertices(clazz));
        if (mixin.equals(PACKAGE + "HolderReferenceTagLookupMixin")) recordChanges(Fixes.DIRECT_TAG_LOOKUP, target, ModPatches.tagLookup(clazz));
        if (mixin.equals(PACKAGE + "EntityMixin")) {
            String problem = ModPatches.boxProblem(clazz);
            if (problem != null) Fixes.ENTITY_BOX_INDEX.recordFailure(new IllegalStateException(problem));
        }
        if (mixin.equals(PACKAGE + "compat.AbstractContainerMenuMixin")) {
            int changes = ModPatches.itemBlacklistSlots(clazz);
            // Without changing anything: another mod changed the getItems() of the base menu, and reading a single slot would no longer be the same.
            if (changes < 0) Fixes.ITEMBLACKLIST_SLOT_LOOKUP.recordFailure(new IllegalStateException("the getItems() of AbstractContainerMenu is not the vanilla one: nothing is changed"));
            else recordChanges(Fixes.ITEMBLACKLIST_SLOT_LOOKUP, target, changes);
        }
        String shortName = mixin.substring(PACKAGE.length());
        synchronized (APPLIED) {
            for (FixSpec spec : FixSpecs.forMixin(shortName)) {
                if (!spec.mixins().contains(shortName)) continue;
                Fix fix = spec.fix;
                Set<String> applied = APPLIED.computeIfAbsent(fix, k -> new TreeSet<>());
                applied.add(shortName + " in " + target);
                fix.mixinState("applied: " + String.join(", ", applied));
            }
        }
    }

    private static void recordChanges(Fix fix, String target, int changes) {
        synchronized (APPLIED) {
            Set<String> applied = APPLIED.computeIfAbsent(fix, k -> new TreeSet<>());
            applied.add(changes + " changes in " + target);
            fix.mixinState("applied: " + String.join(", ", applied));
        }
    }
}
