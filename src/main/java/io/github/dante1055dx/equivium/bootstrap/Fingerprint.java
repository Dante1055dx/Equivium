package io.github.dante1055dx.equivium.bootstrap;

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
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;

/**
 * The fingerprint of another mod's code (a short SHA-256 of its instructions, without line numbers): a fix made for a method of another mod is only
 * applied if that method is the one that was reviewed. Another version with the same code is fine; one with changed code is not. ASM only: the mixin
 * plugin uses it before the game loads.
 */
public final class Fingerprint {
    private Fingerprint() {}

    /** The methods with those names (all their overloads), in class order. */
    public static String of(ClassNode clazz, Set<String> methods) {
        StringBuilder s = new StringBuilder();
        for (MethodNode m : clazz.methods) if (methods.contains(m.name)) method(s, m);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.toString().getBytes(StandardCharsets.UTF_8)), 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void method(StringBuilder s, MethodNode m) {
        Map<LabelNode, Integer> labels = new HashMap<>();
        int i = 0;
        for (AbstractInsnNode n : m.instructions) {
            if (n instanceof LabelNode l) labels.put(l, i);
            if (n.getOpcode() >= 0) i++;
        }
        s.append(m.name).append(m.desc).append(' ').append(m.access & 0xfff).append('\n');
        for (AbstractInsnNode n : m.instructions) {
            if (n.getOpcode() < 0) continue;
            s.append(n.getOpcode());
            if (n instanceof FieldInsnNode f) s.append(' ').append(f.owner).append('.').append(f.name).append(f.desc);
            else if (n instanceof MethodInsnNode x) s.append(' ').append(x.owner).append('.').append(x.name).append(x.desc);
            else if (n instanceof TypeInsnNode t) s.append(' ').append(t.desc);
            else if (n instanceof VarInsnNode v) s.append(' ').append(v.var);
            else if (n instanceof IntInsnNode v) s.append(' ').append(v.operand);
            else if (n instanceof IincInsnNode v) s.append(' ').append(v.var).append(' ').append(v.incr);
            else if (n instanceof LdcInsnNode v) s.append(' ').append(v.cst);
            else if (n instanceof JumpInsnNode j) s.append(" ->").append(labels.get(j.label));
            else if (n instanceof InvokeDynamicInsnNode d) {
                s.append(' ').append(d.name).append(d.desc);
                for (Object a : d.bsmArgs) s.append(' ').append(a instanceof Handle h ? h.getOwner() + "." + h.getName() + h.getDesc() : String.valueOf(a));
            }
            s.append('\n');
        }
    }
}
