package io.github.dante1055dx.equivium.bootstrap;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Changes and checks that a mixin cannot express. They run in {@code postApply}, with all the mixins already applied. Each one
 * swaps one call for another with the same values on the stack and returns how many it changed.
 */
public final class ModPatches {
    private ModPatches() {}

    /** The vanilla names that differ between the game (srg) and development; the rest of the shape does not change. */
    private static final java.util.Map<String, String> MENU_NAMES = java.util.Map.of("f_38839_", "slots", "m_7993_", "getItem", "m_122779_", "create",
            "m_38927_", "getItems");

    /**
     * The shape of vanilla's {@code getItems()} in {@code AbstractContainerMenu}: a new list with the {@code slot.getItem()} of each slot of
     * {@code slots}, in order. Instruction by instruction, without line numbers or frames.
     */
    public static final String LIST_SHAPE = String.join("|", "184 net/minecraft/core/NonNullList.create()Lnet/minecraft/core/NonNullList;", "58 1", "25 0",
            "180 net/minecraft/world/inventory/AbstractContainerMenu.slotsLnet/minecraft/core/NonNullList;",
            "182 net/minecraft/core/NonNullList.iterator()Ljava/util/Iterator;", "58 2", "25 2", "185 java/util/Iterator.hasNext()Z", "153", "25 2",
            "185 java/util/Iterator.next()Ljava/lang/Object;", "192 net/minecraft/world/inventory/Slot", "58 3", "25 1", "25 3",
            "182 net/minecraft/world/inventory/Slot.getItem()Lnet/minecraft/world/item/ItemStack;", "182 net/minecraft/core/NonNullList.add(Ljava/lang/Object;)Z",
            "87", "167", "25 1", "176");

    /** The shape of the {@code getItems()} of a menu class, or null if it has none. */
    public static String listShape(ClassNode c) {
        for (MethodNode m : c.methods) {
            if (!"getItems".equals(MENU_NAMES.getOrDefault(m.name, m.name)) || !m.desc.equals("()Lnet/minecraft/core/NonNullList;")) continue;
            List<String> f = new ArrayList<>();
            for (AbstractInsnNode i : m.instructions) {
                if (i.getOpcode() < 0) continue;
                String x = String.valueOf(i.getOpcode());
                if (i instanceof MethodInsnNode y) x += " " + y.owner + "." + MENU_NAMES.getOrDefault(y.name, y.name) + y.desc;
                else if (i instanceof FieldInsnNode y) x += " " + y.owner + "." + MENU_NAMES.getOrDefault(y.name, y.name) + y.desc;
                else if (i instanceof VarInsnNode y) x += " " + y.var;
                else if (i instanceof TypeInsnNode y) x += " " + y.desc;
                f.add(x);
            }
            return String.join("|", f);
        }
        return null;
    }

    /**
     * {@code AbstractContainerMenu}, already with Item Blacklist's code inside: in its two passes over the slots, each {@code getItems().get(i)} becomes
     * {@code SlotLookup.slot(this, i)}, which reads only that slot. The {@code getItems().set(i, empty)} of a banned item is left as it is. Returns how
     * many reads it changed; -1, without changing anything, if the {@code getItems()} of the base menu is no longer vanilla's.
     */
    public static int itemBlacklistSlots(ClassNode c) {
        return LIST_SHAPE.equals(listShape(c)) ? listReads(c) : -1;
    }

    /** Only the change of the reads, without looking at the base menu (the test harness uses it too). */
    public static int listReads(ClassNode c) {
        int n = 0;
        String slotLookup = "io/github/dante1055dx/equivium/fixes/compat/SlotLookup";
        for (MethodNode m : c.methods) {
            if (!m.name.contains("$itemblacklist$onDetectAndSendChanges") && !m.name.contains("$itemblacklist$onContainerClosed")) continue;
            for (AbstractInsnNode i : m.instructions.toArray()) {
                if (!(i instanceof MethodInsnNode x) || x.getOpcode() != Opcodes.INVOKEVIRTUAL || !x.owner.equals(c.name)
                        || !x.desc.equals("()Lnet/minecraft/core/NonNullList;")) continue;
                AbstractInsnNode index = next(x), read = index == null ? null : next(index);
                if (!(index instanceof VarInsnNode v) || v.getOpcode() != Opcodes.ILOAD || !(read instanceof MethodInsnNode g) || g.getOpcode() != Opcodes.INVOKEVIRTUAL
                        || !g.owner.equals("net/minecraft/core/NonNullList") || !g.name.equals("get") || !g.desc.equals("(I)Ljava/lang/Object;")) continue;
                m.instructions.remove(x);
                m.instructions.set(g, new MethodInsnNode(Opcodes.INVOKESTATIC, slotLookup, "slot", "(Lnet/minecraft/world/inventory/AbstractContainerMenu;I)Ljava/lang/Object;", false));
                n++;
            }
        }
        return n;
    }

    /** {@code BufferBuilder.vertex} with all the data: the call into the element-by-element path goes first through {@code BufferBuilderShaderVertexMixin}. */
    public static int vertices(ClassNode c) {
        String full = "(FFFFFFFFFIIFFF)V", ours = "equivium$vertex";
        int n = 0;
        for (MethodNode m : c.methods) {
            if (!m.desc.equals(full) || m.name.equals(ours)) continue;
            for (AbstractInsnNode i : m.instructions.toArray()) {
                if (i instanceof MethodInsnNode x && x.getOpcode() == Opcodes.INVOKESPECIAL && x.name.equals(m.name) && x.desc.equals(full)) {
                    m.instructions.set(i, new MethodInsnNode(Opcodes.INVOKEVIRTUAL, c.name, ours, full, false));
                    n++;
                }
            }
        }
        return n;
    }

    /** The calls of the direct path of {@code BufferBuilder.vertex}, in order: position, color, uv, overlay, light, normal and end. */
    private static final List<String> DIRECT_CALLS = List.of("(IF)V", "(IF)V", "(IF)V", "(IB)V", "(IB)V", "(IB)V", "(IB)V", "(IF)V", "(IF)V", "(IS)V", "(IS)V", "(IS)V",
            "(IS)V", "(F)B", "(IB)V", "(F)B", "(IB)V", "(F)B", "(IB)V", "()V");

    /**
     * {@code BufferBuilder.vertex} with all the data: on entering the direct path (the {@code if (fastFormat)}) it asks {@code equivium$writeDirect}, and its
     * {@code endVertex} goes through {@code equivium$endVertex}. 2 if it changed both ends; 0, touching nothing, if that path is not vanilla's call by call
     * (another mod put something inside, and skipping it would change what it does).
     */
    public static int entityVertices(ClassNode c) {
        for (MethodNode m : c.methods) {
            if (!m.desc.equals("(FFFFFFFFFIIFFF)V") || m.name.startsWith("equivium$")) continue;
            for (AbstractInsnNode i : m.instructions.toArray()) {
                if (!(i instanceof JumpInsnNode ifJump) || ifJump.getOpcode() != Opcodes.IFEQ || !(previous(ifJump) instanceof FieldInsnNode field) || !field.desc.equals("Z")) continue;
                List<String> calls = new ArrayList<>();
                MethodInsnNode endCall = null;
                AbstractInsnNode last = null;
                for (AbstractInsnNode j = ifJump.getNext(); j != null && j != ifJump.label; j = j.getNext()) {
                    if (j.getOpcode() >= 0) last = j;
                    if (!(j instanceof MethodInsnNode x)) continue;
                    boolean own = x.owner.equals(c.name) || x.owner.equals("com/mojang/blaze3d/vertex/BufferVertexConsumer");
                    calls.add(own ? x.desc : "foreign");
                    endCall = x;
                }
                // The installed game closes the block with RETURN; the development environment, with a jump to the RETURN at the end.
                if (!calls.equals(DIRECT_CALLS) || last == null || last.getOpcode() != Opcodes.RETURN && last.getOpcode() != Opcodes.GOTO || previous(last) != endCall)
                    continue;
                InsnList prologue = new InsnList();
                LabelNode proceed = new LabelNode();
                prologue.add(new VarInsnNode(Opcodes.ALOAD, 0));
                for (int k = 1; k <= 14; k++) prologue.add(new VarInsnNode(k == 10 || k == 11 ? Opcodes.ILOAD : Opcodes.FLOAD, k));
                prologue.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, c.name, "equivium$writeDirect", "(FFFFFFFFFIIFFF)Z", false));
                prologue.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
                prologue.add(new InsnNode(Opcodes.RETURN));
                prologue.add(proceed);
                prologue.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
                m.instructions.insert(ifJump, prologue);
                m.instructions.set(endCall, new MethodInsnNode(Opcodes.INVOKEVIRTUAL, c.name, "equivium$endVertex", "()V", false));
                return 2;
            }
        }
        return 0;
    }

    /** {@code Holder.Reference.is(TagKey)}: the lookup in the tag set. */
    public static int tagLookup(ClassNode c) {
        int n = 0;
        for (MethodNode m : c.methods) {
            if (!m.desc.equals("(Lnet/minecraft/tags/TagKey;)Z")) continue;
            for (AbstractInsnNode i : m.instructions.toArray()) {
                if (!(i instanceof MethodInsnNode x) || !x.owner.equals("java/util/Set") || !x.name.equals("contains")) continue;
                m.instructions.insertBefore(i, new VarInsnNode(Opcodes.ALOAD, 0));
                m.instructions.set(i, new MethodInsnNode(Opcodes.INVOKESTATIC, "io/github/dante1055dx/equivium/fixes/TagLookup", "has",
                        "(Ljava/util/Set;Ljava/lang/Object;Ljava/lang/Object;)Z", false));
                m.maxStack = Math.max(m.maxStack, 3);
                n++;
            }
        }
        return n;
    }

    private static final String BOX = "Lnet/minecraft/world/phys/AABB;";
    /**
     * Those that change what {@code getBoundingBox} returns, read one by one (2026-12-19): id_mask only on the render thread, and the index belongs to the
     * server; Superb Warfare only for entities mounted in its vehicles, and for a mounted entity the index asks for its box every time.
     */
    private static final Set<String> REVIEWED_BOX_MIXINS = Set.of("com.parad.idmask.mixin.EntityProjectionBboxMixin", "com.atsuishio.superbwarfare.mixins.EntityMixin");

    /**
     * entity_box_index learns that a box changed because {@code Entity} only writes it in {@code setBoundingBox}. With all the mixins already in place,
     * this checks that this is still so. null if it holds; otherwise, what breaks it, and the fix is not used.
     */
    public static String boxProblem(ClassNode c) {
        for (FieldNode f : c.fields)
            if (f.desc.equals(BOX) && Set.of("bb", "f_19828_").contains(f.name) && (f.access & Opcodes.ACC_PRIVATE) == 0) return "the box is no longer private: another class can write it";
        int writes = 0;
        for (MethodNode m : c.methods) {
            boolean isSetter = Set.of("setBoundingBox", "m_20011_").contains(m.name), isGetter = Set.of("getBoundingBox", "m_20191_").contains(m.name) && m.desc.equals("()" + BOX);
            if (isGetter && mixinOf(m) != null) return mixinOf(m) + " replaces getBoundingBox";
            for (AbstractInsnNode i : m.instructions) {
                if (i instanceof FieldInsnNode f && f.getOpcode() == Opcodes.PUTFIELD && f.owner.equals(c.name) && f.desc.equals(BOX) && Set.of("bb", "f_19828_").contains(f.name)) {
                    if (!isSetter && !m.name.equals("<init>")) return m.name + " writes the box without going through setBoundingBox";
                    if (isSetter) writes++;
                }
                // A coremod can pass the value through a method of another class: it belongs to no mixin, and the loop below would not see it.
                if (isGetter && (i instanceof InvokeDynamicInsnNode || i instanceof MethodInsnNode y && !y.owner.equals(c.name) && !y.owner.startsWith("org/spongepowered/asm/mixin/injection/")))
                    return "getBoundingBox calls code that is not its own" + (i instanceof MethodInsnNode y ? ": " + y.owner + "." + y.name : "");
                if (isGetter && i instanceof MethodInsnNode x && x.owner.equals(c.name)) {
                    String origin = null;
                    for (MethodNode o : c.methods) if (o.name.equals(x.name) && o.desc.equals(x.desc)) origin = mixinOf(o);
                    if (origin == null || !REVIEWED_BOX_MIXINS.contains(origin)) return (origin == null ? x.name : origin) + " changes getBoundingBox and is not reviewed";
                }
            }
        }
        return writes == 1 ? null : "setBoundingBox writes the box " + writes + " times, not 1";
    }

    /** Which mixin a method comes from, or null if it is the game's: Mixin annotates every method it adds. Read by name, without loading that inner class of its. */
    private static String mixinOf(MethodNode m) {
        if (m.visibleAnnotations == null) return null;
        for (AnnotationNode a : m.visibleAnnotations)
            if (a.desc.endsWith("/MixinMerged;"))
                for (int k = 0; k + 1 < a.values.size(); k += 2) if (a.values.get(k).equals("mixin")) return (String) a.values.get(k + 1);
        return null;
    }

    private static AbstractInsnNode next(AbstractInsnNode i) {
        AbstractInsnNode a = i == null ? null : i.getNext();
        while (a != null && a.getOpcode() < 0) a = a.getNext();
        return a;
    }

    private static AbstractInsnNode previous(AbstractInsnNode i) {
        AbstractInsnNode a = i.getPrevious();
        while (a != null && a.getOpcode() < 0) a = a.getPrevious();
        return a;
    }
}
