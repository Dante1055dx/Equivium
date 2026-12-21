package io.github.dante1055dx.equivium.bootstrap;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The bytecode changes touch only the call they look for, and the fingerprint sees any change of the code but not the line numbers. */
class ModPatchesTest {
    private static final String RL = "net/minecraft/resources/ResourceLocation", LEVEL = "net/minecraft/world/level/Level",
            SEARCH_DESC = "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;)Ljava/util/List;";

    private static ClassNode classWith(String method, AbstractInsnNode... code) {
        MethodNode m = new MethodNode(Opcodes.ACC_STATIC, method, "()V", null, null);
        for (AbstractInsnNode i : code) m.instructions.add(i);
        ClassNode c = new ClassNode();
        c.name = "test/Subject";
        c.methods.add(m);
        return c;
    }

    private static List<String> calls(ClassNode c) {
        List<String> l = new ArrayList<>();
        for (AbstractInsnNode i : c.methods.get(0).instructions)
            if (i instanceof MethodInsnNode x) l.add(x.getOpcode() + " " + x.owner.substring(x.owner.lastIndexOf('/') + 1) + "." + x.name + x.desc);
        return l;
    }

    private static MethodInsnNode searchCall() { return new MethodInsnNode(Opcodes.INVOKEVIRTUAL, LEVEL, "m_6249_", SEARCH_DESC, false); }

    @Test
    void slotsOnlyInItemBlacklistCode() {
        String list = "()Lnet/minecraft/core/NonNullList;", slotCall = "184 SlotLookup.slot(Lnet/minecraft/world/inventory/AbstractContainerMenu;I)Ljava/lang/Object;";
        for (String method : new String[] {"handler$abc$itemblacklist$onDetectAndSendChanges", "handler$abc$itemblacklist$onContainerClosed", "broadcastChanges"}) {
            // getItems().get(i), getItems().set(...) (with no get after it) and the getItems() of another class.
            ClassNode c = classWith(method, new VarInsnNode(Opcodes.ALOAD, 0), new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "test/Subject", "m_38927_", list, false),
                    new VarInsnNode(Opcodes.ILOAD, 2), new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "net/minecraft/core/NonNullList", "get", "(I)Ljava/lang/Object;", false),
                    new VarInsnNode(Opcodes.ALOAD, 0), new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "test/Subject", "m_38927_", list, false),
                    new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "other/Subject", "m_38927_", list, false), new InsnNode(Opcodes.RETURN));
            boolean applies = method.contains("itemblacklist");
            assertEquals(applies ? 1 : 0, ModPatches.listReads(c));
            assertEquals(applies ? List.of(slotCall, "182 Subject.m_38927_" + list, "182 Subject.m_38927_" + list)
                    : List.of("182 Subject.m_38927_" + list, "182 NonNullList.get(I)Ljava/lang/Object;", "182 Subject.m_38927_" + list, "182 Subject.m_38927_" + list), calls(c));
        }
        assertEquals(0, ModPatches.listReads(classWith("handler$abc$itemblacklist$onDetectAndSendChanges", new InsnNode(Opcodes.RETURN))), "if it does not ask for it, nothing is touched");
        assertEquals(-1, ModPatches.itemBlacklistSlots(classWith("handler$abc$itemblacklist$onDetectAndSendChanges", new InsnNode(Opcodes.RETURN))), "without vanilla's getItems(), nothing");
    }

    private static final String BOX = "Lnet/minecraft/world/phys/AABB;", ENTITY = "net/minecraft/world/entity/Entity";

    /** The game's Entity, with one change. */
    private static String boxProblemWith(Consumer<ClassNode> change) throws IOException {
        ClassNode c = new ClassNode();
        try (InputStream in = ModPatchesTest.class.getClassLoader().getResourceAsStream(ENTITY + ".class")) { new ClassReader(Objects.requireNonNull(in).readAllBytes()).accept(c, 0); }
        change.accept(c);
        return ModPatches.boxProblem(c);
    }

    private static MethodNode methodNamed(ClassNode c, String name) { return c.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow(); }

    /** What a mixin leaves behind when it modifies the value that getBoundingBox returns. */
    private static void changeBox(ClassNode c, String mixin) {
        MethodNode m = new MethodNode(Opcodes.ACC_PRIVATE, "modify$abc$box", "(" + BOX + ")" + BOX, null, null);
        AnnotationNode a = new AnnotationNode("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;");
        a.values = List.of("mixin", mixin, "priority", 1000);
        m.visibleAnnotations = List.of(a);
        c.methods.add(m);
        MethodNode getter = methodNamed(c, "getBoundingBox");
        getter.instructions.insert(getter.instructions.getFirst(), new MethodInsnNode(Opcodes.INVOKESPECIAL, ENTITY, m.name, m.desc, false));
    }

    @Test
    void boxIsOnlyWrittenInOnePlace() throws IOException {
        assertNull(boxProblemWith(c -> {}), "the game's own complies");
        assertNull(boxProblemWith(c -> {
            changeBox(c, "com.parad.idmask.mixin.EntityProjectionBboxMixin");
            changeBox(c, "com.atsuishio.superbwarfare.mixins.EntityMixin");
        }), "both reviewed");
        assertEquals("other.mod.TheirMixin changes getBoundingBox and is not reviewed", boxProblemWith(c -> changeBox(c, "other.mod.TheirMixin")));
        assertEquals("tick writes the box without going through setBoundingBox", boxProblemWith(c ->
                methodNamed(c, "tick").instructions.insert(new FieldInsnNode(Opcodes.PUTFIELD, ENTITY, "bb", BOX))));
        assertEquals("getBoundingBox calls code that is not its own", boxProblemWith(c -> {
            MethodNode m = methodNamed(c, "getBoundingBox");
            for (var i : m.instructions.toArray())
                if (i.getOpcode() == Opcodes.ARETURN) m.instructions.insertBefore(i, new InvokeDynamicInsnNode("box", "(" + BOX + ")" + BOX, new Handle(Opcodes.H_INVOKESTATIC, "other/Coremod", "x", "()V", false)));
        }));
        // What Mixin puts in an @Inject does not count: what it calls does (above).
        assertNull(boxProblemWith(c -> {
            MethodNode m = methodNamed(c, "getBoundingBox");
            for (var i : m.instructions.toArray())
                if (i.getOpcode() == Opcodes.ARETURN) m.instructions.insertBefore(i, new MethodInsnNode(Opcodes.INVOKESTATIC, "org/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable", "x", "()V", false));
        }));
        assertEquals("getBoundingBox calls code that is not its own: other/Coremod.box", boxProblemWith(c -> {
            MethodNode m = methodNamed(c, "getBoundingBox");
            for (var i : m.instructions.toArray())
                if (i.getOpcode() == Opcodes.ARETURN) m.instructions.insertBefore(i, new MethodInsnNode(Opcodes.INVOKESTATIC, "other/Coremod", "box", "(" + BOX + ")" + BOX, false));
        }));
        assertEquals("the box is no longer private: another class can write it", boxProblemWith(c ->
                c.fields.stream().filter(f -> f.name.equals("bb")).forEach(f -> f.access = Opcodes.ACC_PUBLIC)));
        assertEquals("setBoundingBox writes the box 0 times, not 1", boxProblemWith(c -> methodNamed(c, "setBoundingBox").instructions.clear()));
    }

    private static final String OWNER = "test/Subject", HIT_ARGS = "(Lnet/minecraft/world/phys/BlockHitResult;Lnet/minecraft/world/phys/Vec3;", VEC3 = "Lnet/minecraft/world/phys/Vec3;";

    @Test
    void fingerprintSeesCodeNotLines() {
        LabelNode l = new LabelNode();
        String base = Fingerprint.of(classWith("m", searchCall()), Set.of("m"));
        assertEquals(base, Fingerprint.of(classWith("m", l, new LineNumberNode(77, l), searchCall()), Set.of("m")), "only the lines change");
        assertNotEquals(base, Fingerprint.of(classWith("m", searchCall(), searchCall()), Set.of("m")), "one more call");
        assertNotEquals(base, Fingerprint.of(classWith("m", new MethodInsnNode(Opcodes.INVOKEVIRTUAL, LEVEL, "m_0_", SEARCH_DESC, false)), Set.of("m")), "another call");
        assertNotEquals(base, Fingerprint.of(classWith("m", searchCall()), Set.of("other")), "the method is not there");
    }
}
