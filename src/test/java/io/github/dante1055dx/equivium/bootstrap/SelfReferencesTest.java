package io.github.dante1055dx.equivium.bootstrap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.AnalyzerException;
import org.objectweb.asm.tree.analysis.Frame;
import org.objectweb.asm.tree.analysis.SourceInterpreter;
import org.objectweb.asm.tree.analysis.SourceValue;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The references to our own classes that the compiler does not check because they travel as text: the mixins of equivium.mixins.json, the class
 * names in strings (plugin, ModPatches, DispatchCompiler), the {@code equivium$…} methods that the ASM calls and the mixins declare, and the owner,
 * name and descriptor of each {@code new MethodInsnNode(…)} that a patch builds. Reads the compiled bytecode with ASM, without loading the classes.
 * Safety net for the rename to English (2026-12-21): a name wrongly changed in a text compiles all the same and only fails in the game.
 */
class SelfReferencesTest {
    private static final String ROOT = "io/github/dante1055dx/equivium/";
    private static final String NEW_INSN_DESC = "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V";

    private static Map<String, ClassNode> classes() throws IOException, URISyntaxException {
        Path base = Path.of(EquiviumMixinPlugin.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Map<String, ClassNode> result = new HashMap<>();
        try (Stream<Path> s = Files.walk(base.resolve(ROOT))) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().endsWith(".class"))::iterator) {
                ClassNode c = new ClassNode();
                new ClassReader(Files.readAllBytes(p)).accept(c, 0);
                result.put(c.name, c);
            }
        }
        return result;
    }

    private static boolean exists(String internalName) {
        try (InputStream in = EquiviumMixinPlugin.class.getClassLoader().getResourceAsStream(internalName + ".class")) {
            return in != null;
        } catch (IOException e) {
            return false;
        }
    }

    /** The text constants of a class: those of its LDC instructions and those of its {@code static final} fields. */
    private static List<String> texts(ClassNode c) {
        List<String> result = new ArrayList<>();
        for (FieldNode f : c.fields) if (f.value instanceof String s) result.add(s);
        for (MethodNode m : c.methods) for (AbstractInsnNode i : m.instructions) if (i instanceof LdcInsnNode l && l.cst instanceof String s) result.add(s);
        return result;
    }

    @Test
    void everyJsonMixinExists() throws IOException {
        JsonObject j = JsonParser.parseString(Files.readString(Path.of("src/main/resources/equivium.mixins.json"))).getAsJsonObject();
        String packageName = j.get("package").getAsString().replace('.', '/') + "/";
        assertTrue(exists(j.get("plugin").getAsString().replace('.', '/')), "plugin");
        List<String> missing = new ArrayList<>();
        int seen = 0;
        for (String list : new String[] {"mixins", "client", "server"}) {
            if (!j.has(list)) continue;
            for (JsonElement e : j.getAsJsonArray(list)) {
                seen++;
                if (!exists(packageName + e.getAsString().replace('.', '/'))) missing.add(list + ": " + e.getAsString());
            }
        }
        assertTrue(seen > 0, "the json has no mixins");
        assertTrue(missing.isEmpty(), "mixins without a class: " + missing);
    }

    @Test
    void everyOwnClassNameInATextExists() throws Exception {
        Set<String> missing = new TreeSet<>();
        int seen = 0;
        for (ClassNode c : classes().values()) {
            String packageName = c.name.substring(0, c.name.lastIndexOf('/') + 1);
            boolean generates = definesHiddenClasses(c);
            for (String s : texts(c)) {
                String internal = s.replace('.', '/');
                if (!internal.startsWith(ROOT) || internal.endsWith("/")) continue;
                seen++;
                // The class that builds bytecode at run time (event_bus_direct_dispatch) names the one it generates, in its own package: it is not compiled.
                if (generates && internal.startsWith(packageName) && internal.indexOf('/', packageName.length()) < 0) continue;
                if (!exists(internal)) missing.add(c.name + ": \"" + s + "\"");
            }
        }
        assertTrue(seen > 0, "no own name was seen in a text: did the package change?");
        assertTrue(missing.isEmpty(), "texts that name classes that do not exist: " + missing);
    }

    @Test
    void everyNamedEquiviumMethodIsDeclaredByAMixin() throws Exception {
        Map<String, ClassNode> classes = classes();
        Set<String> declared = new TreeSet<>();
        for (ClassNode c : classes.values()) for (MethodNode m : c.methods) if (m.name.startsWith("equivium$")) declared.add(m.name);
        Set<String> missing = new TreeSet<>();
        // "equivium$" alone, with no name after it, is the prefix used to recognise our own methods: it names no method.
        for (ClassNode c : classes.values())
            for (String s : texts(c)) if (s.startsWith("equivium$") && s.length() > 9 && !declared.contains(s)) missing.add(c.name + ": " + s);
        assertTrue(missing.isEmpty(), "the ASM calls methods that no mixin declares: " + missing);
    }

    /**
     * Each {@code new MethodInsnNode(op, owner, name, descriptor, itf)} in our code: if the owner is ours and constant, the class has that method (with
     * that descriptor, if it is also constant); if the name is {@code equivium$…}, a mixin declares it with that descriptor.
     */
    @Test
    void everyCallBuiltByAPatchPointsToAnExistingMethod() throws Exception {
        Map<String, ClassNode> classes = classes();
        List<String> missing = new ArrayList<>(), unresolved = new ArrayList<>();
        int built = 0, seen = 0;
        for (ClassNode c : classes.values()) {
            for (MethodNode m : c.methods) {
                if (m.instructions.size() == 0) continue;
                Frame<SourceValue>[] frames = null;
                for (AbstractInsnNode i : m.instructions) {
                    if (!(i instanceof MethodInsnNode x) || x.getOpcode() != Opcodes.INVOKESPECIAL || !x.name.equals("<init>")
                            || !x.desc.equals(NEW_INSN_DESC) || !x.owner.equals("org/objectweb/asm/tree/MethodInsnNode")) continue;
                    built++;
                    if (frames == null) frames = analyze(c, m);
                    Frame<SourceValue> f = frames[m.instructions.indexOf(i)];
                    if (f == null) continue;
                    int top = f.getStackSize();
                    String owner = constant(classes, m, frames, f.getStack(top - 4)), name = constant(classes, m, frames, f.getStack(top - 3)),
                            desc = constant(classes, m, frames, f.getStack(top - 2));
                    if (name == null) {
                        unresolved.add(c.name + "." + m.name);
                        continue;
                    }
                    String where = c.name + "." + m.name + " → " + owner + "." + name + (desc == null ? "" : desc);
                    if (name.startsWith("equivium$")) {
                        seen++;
                        if (!declares(classes.values(), name, desc)) missing.add(where + " (no mixin declares it)");
                    } else if (owner != null && owner.startsWith(ROOT)) {
                        seen++;
                        ClassNode d = classes.get(owner);
                        if (d == null || !declares(List.of(d), name, desc)) missing.add(where);
                    }
                }
            }
        }
        // The analysis must see every construction and read its method name as a constant: otherwise a renamed target could go unnoticed.
        assertTrue(built > 0 && seen > 0, "no call built by the ASM was seen: did the shape of the patches change?");
        assertTrue(unresolved.isEmpty(), "calls built by the ASM whose method name is not a constant: " + unresolved);
        assertTrue(missing.isEmpty(), "calls built by the ASM to methods that do not exist: " + missing);
    }

    private static boolean definesHiddenClasses(ClassNode c) {
        for (MethodNode m : c.methods)
            for (AbstractInsnNode i : m.instructions) if (i instanceof MethodInsnNode x && x.name.startsWith("defineHiddenClass")) return true;
        return false;
    }

    private static boolean declares(Iterable<ClassNode> classes, String name, String desc) {
        for (ClassNode c : classes) for (MethodNode m : c.methods) if (m.name.equals(name) && (desc == null || m.desc.equals(desc))) return true;
        return false;
    }

    private static Frame<SourceValue>[] analyze(ClassNode c, MethodNode m) throws AnalyzerException {
        return new Analyzer<>(new SourceInterpreter()).analyze(c.name, m);
    }

    /** The constant text that produced this stack value: an LDC or a {@code static final} field with a value; null if it is computed. */
    /** The text a value always holds: a literal, a constant static field, or a local variable assigned once from one of those. null otherwise. */
    private static String constant(Map<String, ClassNode> classes, MethodNode m, Frame<SourceValue>[] frames, SourceValue v) {
        if (v.insns.size() != 1) return null;
        AbstractInsnNode i = v.insns.iterator().next();
        if (i instanceof LdcInsnNode l && l.cst instanceof String s) return s;
        if (i instanceof VarInsnNode load && load.getOpcode() == Opcodes.ALOAD) {
            Frame<SourceValue> atLoad = frames[m.instructions.indexOf(load)];
            if (atLoad == null) return null;
            SourceValue stored = atLoad.getLocal(load.var);
            if (stored.insns.size() != 1 || !(stored.insns.iterator().next() instanceof VarInsnNode store) || store.getOpcode() != Opcodes.ASTORE) return null;
            Frame<SourceValue> atStore = frames[m.instructions.indexOf(store)];
            return atStore == null ? null : constant(classes, m, frames, atStore.getStack(atStore.getStackSize() - 1));
        }
        if (i instanceof FieldInsnNode g && g.getOpcode() == Opcodes.GETSTATIC) {
            ClassNode d = classes.get(g.owner);
            if (d != null) for (FieldNode f : d.fields) if (f.name.equals(g.name) && f.value instanceof String s) return s;
        }
        return null;
    }
}
