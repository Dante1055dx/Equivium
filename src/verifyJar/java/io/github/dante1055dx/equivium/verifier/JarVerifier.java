package io.github.dante1055dx.equivium.verifier;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;

/**
 * Checks the final mod jar (after {@code reobfJar}) by reading its bytecode with ASM, not the sources. Run by the Gradle task {@code verifyJar}, which
 * fails on any failure. It is a build tool: it is not part of the mod jar. It checks the structure only: it does not apply the mixins or resolve
 * their targets against Minecraft, which only starting the game does.
 *
 * <p>Checks:
 * <ol>
 *   <li>Every config named in the manifest's {@code MixinConfigs} is in the jar and parses as JSON, and declares its package.</li>
 *   <li>No class other than a declared mixin (or one of its nested classes) lives in a mixin package: Mixin refuses to load it
 *   ({@code IllegalClassLoadError: ... is in a defined mixin package}).</li>
 *   <li>No class names Mixin's internal package {@code org/spongepowered/asm/mixin/transformer/} (other than {@code ext/} and {@code throwables/}, the
 *   only ones its module-info exports).</li>
 *   <li>Each config's plugin is in the jar, outside the mixin package, with a public no-argument constructor.</li>
 *   <li>Each declared mixin is in the jar and carries {@code @Mixin}. A mixin with several targets has no remappable {@code @Shadow}: Mixin discards
 *   the whole mixin ({@code InvalidMixinException: Found a remappable @Shadow annotation}).</li>
 *   <li>A config that declares mixins has its refmap in the jar (otherwise Mixin only warns and names are not remapped).</li>
 * </ol>
 */
public final class JarVerifier {
    static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;", SHADOW = "Lorg/spongepowered/asm/mixin/Shadow;",
            INTERNAL = "org/spongepowered/asm/mixin/transformer/";

    final List<String> passed = new ArrayList<>(), failures = new ArrayList<>();
    private int checks;

    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            System.err.println("usage: JarVerifier <jar> <report.txt>");
            System.exit(2);
        }
        JarVerifier v = new JarVerifier();
        v.verify(Path.of(args[0]));
        Path report = Path.of(args[1]);
        if (report.getParent() != null) Files.createDirectories(report.getParent());
        Files.writeString(report, v.report(args[0]), StandardCharsets.UTF_8);
        System.out.println(v.summary());
        for (String f : v.failures) System.out.println("  FAILURE: " + f);
        if (!v.failures.isEmpty()) System.exit(1);
    }

    void verify(Path jar) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        Manifest manifest;
        try (JarFile jf = new JarFile(jar.toFile())) {
            manifest = jf.getManifest();
            Enumeration<? extends ZipEntry> e = jf.entries();
            while (e.hasMoreElements()) {
                ZipEntry z = e.nextElement();
                if (z.isDirectory()) continue;
                try (InputStream in = jf.getInputStream(z)) { entries.put(z.getName(), in.readAllBytes()); }
            }
        }
        verify(entries, manifest);
    }

    void verify(Map<String, byte[]> entries, Manifest manifest) {
        List<String> configs = new ArrayList<>();
        String list = manifest == null ? null : manifest.getMainAttributes().getValue(new Attributes.Name("MixinConfigs"));
        if (list != null) for (String c : list.split(",")) if (!c.isBlank()) configs.add(c.trim());
        check(!configs.isEmpty(), "the manifest declares MixinConfigs " + configs, "the manifest declares no MixinConfigs: Mixin will load no config of the mod");

        Set<String> mixinPackages = new LinkedHashSet<>();
        Set<String> declaredMixins = new LinkedHashSet<>();
        for (String name : configs) {
            byte[] b = entries.get(name);
            if (!check(b != null, "config " + name + " is in the jar", "config " + name + " from the manifest is NOT in the jar")) continue;
            JsonObject o;
            try {
                o = JsonParser.parseString(new String(b, StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (RuntimeException ex) {
                fail("config " + name + " does not parse as JSON: " + ex.getMessage());
                continue;
            }
            String pkg = text(o, "package");
            if (!check(pkg != null && !pkg.isBlank(), name + " declares its package (" + pkg + ")", name + " declares no \"package\"") || pkg == null) continue;
            String pkgPath = pkg.replace('.', '/') + "/";
            mixinPackages.add(pkgPath);
            List<String> declared = new ArrayList<>();
            for (String field : new String[]{"mixins", "client", "server"}) declared.addAll(names(o, field));
            for (String d : declared) declaredMixins.add(pkgPath + d.replace('.', '/'));

            String plugin = text(o, "plugin");
            if (plugin != null) verifyPlugin(entries, plugin, name, pkgPath);

            if (!declared.isEmpty()) {
                String refmap = text(o, "refmap");
                check(refmap != null && entries.containsKey(refmap), name + ": refmap " + refmap + " present",
                        name + ": declares " + declared.size() + " mixins and its refmap " + refmap + " is not in the jar (Mixin will not remap names)");
            }
            for (String d : declared) verifyMixin(entries, pkgPath + d.replace('.', '/'), name);
        }

        for (String entry : entries.keySet()) {
            if (!entry.endsWith(".class") || entry.endsWith("package-info.class")) continue;
            String cls = entry.substring(0, entry.length() - 6);
            for (String p : mixinPackages) {
                if (!cls.startsWith(p)) continue;
                String outer = cls.contains("$") ? cls.substring(0, cls.indexOf('$')) : cls;
                if (declaredMixins.contains(outer)) { checks++; passed.add(cls + " (mixin package) is a declared mixin"); continue; }
                fail(cls + " lives in the mixin package " + p + " without being a declared mixin: Mixin refuses to load it (IllegalClassLoadError)");
            }
        }

        int read = 0;
        for (Map.Entry<String, byte[]> e : entries.entrySet()) {
            if (!e.getKey().endsWith(".class")) continue;
            read++;
            String ref = internalReference(e.getValue());
            if (ref != null) fail(e.getKey() + " names " + ref + ": that Mixin package is not exported by its module-info");
        }
        checks++;
        passed.add(read + " classes read: none names Mixin's internal package");
    }

    private void verifyMixin(Map<String, byte[]> entries, String cls, String config) {
        byte[] b = entries.get(cls + ".class");
        if (!check(b != null, config + ": mixin " + cls + " is in the jar", config + ": mixin " + cls + " is NOT in the jar")) return;
        ClassNode n = node(b);
        AnnotationNode mixin = annotation(n, MIXIN);
        if (!check(mixin != null, cls + " carries @Mixin", cls + " does not carry @Mixin")) return;
        List<String> targets = targets(mixin);
        if (targets.size() > 1) {
            boolean clean = true;
            for (FieldNode f : n.fields) clean &= shadowWithoutRemap(cls, "field " + f.name, annotationOf(f.visibleAnnotations, f.invisibleAnnotations, SHADOW));
            for (MethodNode m : n.methods) clean &= shadowWithoutRemap(cls, "method " + m.name, annotationOf(m.visibleAnnotations, m.invisibleAnnotations, SHADOW));
            if (clean) {
                checks++;
                passed.add(cls + " (" + targets.size() + " targets): no remappable @Shadow");
            }
        }
    }

    /** A @Shadow in a mixin with several targets must carry an explicit remap = false. */
    private boolean shadowWithoutRemap(String cls, String member, AnnotationNode shadow) {
        if (shadow == null || Boolean.FALSE.equals(value(shadow, "remap"))) return true;
        fail(cls + ": remappable @Shadow on " + member + " in a mixin with several targets: Mixin discards the WHOLE mixin "
                + "(InvalidMixinException: Found a remappable @Shadow annotation). Add remap = false.");
        return false;
    }

    private void verifyPlugin(Map<String, byte[]> entries, String name, String config, String mixinPackage) {
        String internal = name.replace('.', '/');
        byte[] b = entries.get(internal + ".class");
        if (!check(b != null, "plugin " + name + " of " + config + " is in the jar", "plugin " + name + " of " + config + " is NOT in the jar")) return;
        check(!internal.startsWith(mixinPackage), "plugin " + name + " is outside the mixin package",
                "plugin " + name + " is inside the mixin package: the classes it uses from there will be refused by Mixin");
        ClassNode n = node(b);
        boolean ctor = false;
        if (n != null) for (MethodNode m : n.methods) if (m.name.equals("<init>") && m.desc.equals("()V") && (m.access & Opcodes.ACC_PUBLIC) != 0) ctor = true;
        check(ctor, "plugin " + name + " has a public no-argument constructor", "plugin " + name + " has no public no-argument constructor: Mixin cannot create it");
    }

    /** A reference, in the raw bytecode, to Mixin's internal package other than ext/ and throwables/; null if there is none. */
    static String internalReference(byte[] b) {
        byte[] p = INTERNAL.getBytes(StandardCharsets.ISO_8859_1);
        for (int i = 0; i + p.length <= b.length; i++) {
            int j = 0;
            while (j < p.length && b[i + j] == p[j]) j++;
            if (j < p.length) continue;
            StringBuilder rest = new StringBuilder();
            for (int k = i + p.length; k < b.length && rest.length() < 120; k++) {
                char c = (char) (b[k] & 0xff);
                if (!(Character.isLetterOrDigit(c) || c == '/' || c == '$' || c == '_')) break;
                rest.append(c);
            }
            String r = rest.toString();
            if (r.startsWith("ext/") || r.startsWith("throwables/")) continue;
            return INTERNAL + r;
        }
        return null;
    }

    static ClassNode node(byte[] b) {
        if (b == null) return null;
        ClassNode n = new ClassNode();
        new ClassReader(b).accept(n, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return n;
    }

    static AnnotationNode annotation(ClassNode n, String desc) {
        return n == null ? null : annotationOf(n.visibleAnnotations, n.invisibleAnnotations, desc);
    }

    static AnnotationNode annotationOf(List<AnnotationNode> visible, List<AnnotationNode> invisible, String desc) {
        for (List<AnnotationNode> l : List.of(visible == null ? List.<AnnotationNode>of() : visible, invisible == null ? List.<AnnotationNode>of() : invisible))
            for (AnnotationNode a : l) if (a.desc.equals(desc)) return a;
        return null;
    }

    static Object value(AnnotationNode a, String key) {
        if (a.values == null) return null;
        for (int i = 0; i + 1 < a.values.size(); i += 2) if (key.equals(a.values.get(i))) return a.values.get(i + 1);
        return null;
    }

    /** The targets of @Mixin: value (classes) and targets (names). */
    static List<String> targets(AnnotationNode mixin) {
        List<String> r = new ArrayList<>();
        if (value(mixin, "value") instanceof List<?> v) for (Object t : v) if (t instanceof Type type) r.add(type.getInternalName());
        if (value(mixin, "targets") instanceof List<?> t) for (Object s : t) r.add(String.valueOf(s).replace('.', '/'));
        return r;
    }

    private static String text(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    private static List<String> names(JsonObject o, String k) {
        JsonElement e = o.get(k);
        if (e == null || !e.isJsonArray()) return Collections.emptyList();
        List<String> r = new ArrayList<>();
        for (JsonElement x : (JsonArray) e) if (x.isJsonPrimitive()) r.add(x.getAsString());
        return r;
    }

    private boolean check(boolean ok, String ifOk, String ifFailed) {
        checks++;
        if (ok) passed.add(ifOk); else fail(ifFailed);
        return ok;
    }

    private void fail(String f) { failures.add(f); }

    String summary() {
        return "JAR VERIFICATION: " + checks + " checks, " + failures.size() + " failures";
    }

    String report(String jar) {
        StringBuilder s = new StringBuilder(summary()).append('\n').append("jar: ").append(jar).append("\n\n");
        s.append("FAILURES (").append(failures.size()).append(")\n");
        for (String f : failures) s.append("  - ").append(f).append('\n');
        s.append("\nPASSED (").append(passed.size()).append(")\n");
        for (String o : passed) s.append("  - ").append(o).append('\n');
        return s.toString();
    }
}
