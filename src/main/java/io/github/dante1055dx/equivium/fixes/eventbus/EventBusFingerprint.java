package io.github.dante1055dx.equivium.fixes.eventbus;

import net.minecraftforge.eventbus.ASMEventHandler;
import net.minecraftforge.eventbus.EventBus;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IincInsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

/**
 * The compiled dispatch copies the loop of {@code EventBus.post} and the body of {@code ASMEventHandler.invoke}: it is only valid if those methods are
 * the ones from eventbus 6.2.33 (the game's: Forge 47.4.26). Here they are read from the bytecode of the loaded classes, normalized (instructions,
 * references, jumps and try blocks, without line numbers) and compared with the known fingerprint. If they do not match, the fix compiles
 * nothing and everything goes through vanilla.
 */
public final class EventBusFingerprint {
    /** SHA-256 of {@link #normalized()} with eventbus 6.2.33 (obtained with the test DirectDispatchTest.fingerprintOf6233 on 2026-12-04). */
    static final String KNOWN = "6e6279b6d1ffdabace2553e0953e436826d0625cb90a7e176d6e9133c5dbcaad";

    private static volatile String result;

    private EventBusFingerprint() {}

    /** null if the fingerprint is the known one; otherwise, why not. Computed once. */
    public static String problem() {
        String r = result;
        if (r == null) {
            try {
                String h = sha256(normalized());
                r = h.equals(KNOWN) ? "" : "different fingerprint: " + h;
            } catch (Throwable t) {
                r = "could not be read: " + t;
            }
            result = r;
        }
        return r.isEmpty() ? null : r;
    }

    /** The three normalized methods, one after the other. */
    static String normalized() throws Exception {
        StringBuilder s = new StringBuilder();
        ClassNode bus = read(EventBus.class), asm = read(ASMEventHandler.class);
        s.append(method(asm, "invoke", "(Lnet/minecraftforge/eventbus/api/Event;)V"));
        s.append(method(bus, "post", "(Lnet/minecraftforge/eventbus/api/Event;)Z"));
        s.append(method(bus, "post", "(Lnet/minecraftforge/eventbus/api/Event;Lnet/minecraftforge/eventbus/api/IEventBusInvokeDispatcher;)Z"));
        return s.toString();
    }

    private static ClassNode read(Class<?> c) throws Exception {
        // A .class resource is never encapsulated by the module (eventbus lives in ModLauncher's boot layer).
        try (InputStream in = c.getResourceAsStream(c.getSimpleName() + ".class")) {
            if (in == null) throw new IllegalStateException("no bytecode for " + c.getName());
            ClassNode n = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(n, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return n;
        }
    }

    private static String method(ClassNode c, String name, String desc) {
        MethodNode m = c.methods.stream().filter(x -> x.name.equals(name) && x.desc.equals(desc)).findFirst()
                .orElseThrow(() -> new IllegalStateException("missing " + c.name + "." + name + desc));
        Map<LabelNode, Integer> labels = new HashMap<>();
        int i = 0;
        for (AbstractInsnNode n : m.instructions) {
            if (n instanceof LabelNode l) labels.put(l, i);
            if (n.getOpcode() >= 0) i++;
        }
        StringBuilder s = new StringBuilder(c.name).append('.').append(name).append(desc).append(" acc=").append(m.access).append('\n');
        for (AbstractInsnNode n : m.instructions) {
            if (n.getOpcode() < 0) continue;
            s.append(n.getOpcode());
            if (n instanceof FieldInsnNode f) s.append(' ').append(f.owner).append('.').append(f.name).append(':').append(f.desc);
            else if (n instanceof MethodInsnNode x) s.append(' ').append(x.owner).append('.').append(x.name).append(x.desc).append(x.itf);
            else if (n instanceof TypeInsnNode t) s.append(' ').append(t.desc);
            else if (n instanceof VarInsnNode v) s.append(' ').append(v.var);
            else if (n instanceof IntInsnNode v) s.append(' ').append(v.operand);
            else if (n instanceof IincInsnNode v) s.append(' ').append(v.var).append(' ').append(v.incr);
            else if (n instanceof LdcInsnNode v) s.append(' ').append(v.cst);
            else if (n instanceof JumpInsnNode j) s.append(" ->").append(labels.get(j.label));
            else if (n instanceof InvokeDynamicInsnNode d) {
                s.append(' ').append(d.name).append(d.desc).append(' ').append(handleString(d.bsm));
                for (Object a : d.bsmArgs) s.append(' ').append(a instanceof Handle h ? handleString(h) : String.valueOf(a));
            }
            s.append('\n');
        }
        for (TryCatchBlockNode t : m.tryCatchBlocks)
            s.append("try ").append(labels.get(t.start)).append(' ').append(labels.get(t.end)).append(' ').append(labels.get(t.handler))
                    .append(' ').append(t.type).append('\n');
        return s.toString();
    }

    private static String handleString(Handle h) { return h.getTag() + ":" + h.getOwner() + "." + h.getName() + h.getDesc() + h.isInterface(); }

    static String sha256(String s) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
    }

    /** For tests only: forget the result. */
    static void forget() { result = null; }
}
