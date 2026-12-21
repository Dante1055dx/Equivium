package io.github.dante1055dx.equivium.fixes;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.Arrays;
import java.util.Random;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** entity_vertex_bulk_write: the patched game BufferBuilder against the original, byte by byte. */
class EntityVerticesTest {
    private static final float[] ODD_VALUES = {0, -0F, 1, -1, 0.5F, 1.7F, -3, 255, 1e9F, -1e9F, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.MIN_VALUE};
    private static final VertexFormat[] FORMATS = {DefaultVertexFormat.NEW_ENTITY, DefaultVertexFormat.BLOCK};

    @BeforeEach
    @AfterEach
    void clean() {
        Fixes.ENTITY_VERTEX_BULK_WRITE.setModeForTests(Mode.ON);
        EntityVertices.reset();
    }

    private static void write(VertexConsumer b, long seed, int vertices) {
        Random random = new Random(seed);
        float[] d = new float[12];
        for (int n = 0; n < vertices; n++) {
            for (int i = 0; i < 12; i++) d[i] = random.nextInt(4) == 0 ? ODD_VALUES[random.nextInt(ODD_VALUES.length)] : random.nextFloat() * 4 - 2;
            b.vertex(d[0], d[1], d[2], d[3], d[4], d[5], d[6], d[7], d[8], random.nextInt(), random.nextInt(), d[9], d[10], d[11]);
        }
    }

    /** Without the padding bytes, which no path writes. */
    private static byte[] withoutPadding(byte[] b, int bytes) {
        for (int i = bytes - 1; i < b.length; i += bytes) b[i] = 0;
        return b;
    }

    private static byte[] original(VertexFormat f, long seed, int vertices) {
        BufferBuilder b = new BufferBuilder(64);
        b.begin(VertexFormat.Mode.QUADS, f);
        write(b, seed, vertices);
        BufferBuilder.RenderedBuffer built = b.end();
        byte[] a = new byte[built.vertexBuffer().remaining()];
        built.vertexBuffer().get(a);
        built.release();
        return withoutPadding(a, f.getVertexSize());
    }

    private static byte[] patched(PatchedBuffer p, VertexFormat f, long seed, int vertices) {
        p.begin(f);
        write(p.vertices(), seed, vertices);
        return withoutPadding(p.finish(), f.getVertexSize());
    }

    private static long shortcutWrites() { return Fixes.ENTITY_VERTEX_BULK_WRITE.skips.sum(); }

    @Test
    void sameBytesWhileGrowingAndReusingTheBuffer() {
        PatchedBuffer p = new PatchedBuffer(64, null);
        assertEquals(2, p.changes);
        long before = shortcutWrites();
        for (int round = 0; round < 6; round++) {
            VertexFormat f = FORMATS[round % 2];
            assertArrayEquals(original(f, round, 20_000), patched(p, f, round, 20_000), "round " + round);
        }
        assertTrue(EntityVertices.ready());
        assertTrue(shortcutWrites() - before > 110_000, "the shortcut must have written almost all of them");
    }

    @Test
    void checkModeDoesNotWriteWithTheShortcut() {
        Fixes.ENTITY_VERTEX_BULK_WRITE.setModeForTests(Mode.CHECK);
        PatchedBuffer p = new PatchedBuffer(64, null);
        long before = shortcutWrites(), comparisons = Fixes.ENTITY_VERTEX_BULK_WRITE.comparisons.sum();
        assertArrayEquals(original(FORMATS[0], 5, 4096 * 2), patched(p, FORMATS[0], 5, 4096 * 2));
        assertEquals(before, shortcutWrites());
        assertEquals(comparisons + 4096 * 2, Fixes.ENTITY_VERTEX_BULK_WRITE.comparisons.sum());
    }

    @Test
    void offModeDoesNotCompare() {
        Fixes.ENTITY_VERTEX_BULK_WRITE.setModeForTests(Mode.OFF);
        PatchedBuffer p = new PatchedBuffer(64, null);
        long comparisons = Fixes.ENTITY_VERTEX_BULK_WRITE.comparisons.sum();
        assertArrayEquals(original(FORMATS[1], 6, 1000), patched(p, FORMATS[1], 6, 1000));
        assertEquals(comparisons, Fixes.ENTITY_VERTEX_BULK_WRITE.comparisons.sum());
    }

    private static void inVertex(ClassNode c, Consumer<MethodNode> edit) {
        for (MethodNode m : c.methods) if (m.desc.equals("(FFFFFFFFFIIFFF)V") && !m.name.startsWith("equivium$")) edit.accept(m);
    }

    /** Negative control: if vanilla's code wrote a different value, it shows at the first vertex, its own stays and it is not tried again. */
    @Test
    void aMismatchTurnsItOff() {
        PatchedBuffer p = new PatchedBuffer(64, c -> inVertex(c, m -> {
            for (AbstractInsnNode i : m.instructions.toArray())
                if (i instanceof LdcInsnNode k && k.cst.equals(255.0F)) {
                    m.instructions.set(i, new LdcInsnNode(254.0F));
                    return;
                }
        }));
        assertEquals(2, p.changes);
        long before = shortcutWrites(), mismatches = Fixes.ENTITY_VERTEX_BULK_WRITE.mismatches.sum();
        byte[] b = patched(p, FORMATS[0], 7, 9000);
        assertEquals(9000 * 36, b.length);
        assertEquals(before, shortcutWrites());
        assertEquals(mismatches + 1, Fixes.ENTITY_VERTEX_BULK_WRITE.mismatches.sum());
        assertFalse(EntityVertices.ready());
        assertFalse(EntityVertices.watching());
        assertFalse(Arrays.equals(original(FORMATS[0], 7, 9000), b), "the changed code is the one that rules");
    }

    /** Negative control: another mod inserts a call in the direct path. Skipping it would change what it does: nothing is touched. */
    @Test
    void leavesAloneWithForeignCodeInside() {
        PatchedBuffer p = new PatchedBuffer(64, c -> inVertex(c, m -> {
            for (AbstractInsnNode i : m.instructions.toArray())
                if (i instanceof MethodInsnNode x && x.desc.equals("(IS)V")) {
                    m.instructions.insert(i, new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Thread", "yield", "()V", false));
                    return;
                }
        }));
        assertEquals(0, p.changes);
        assertArrayEquals(original(FORMATS[0], 8, 1000), patched(p, FORMATS[0], 8, 1000));
    }

    /** The installed game ends the block with RETURN and not with a jump to the end. */
    @Test
    void withTheInstalledGameClosing() {
        PatchedBuffer p = new PatchedBuffer(64, c -> inVertex(c, m -> {
            for (AbstractInsnNode i : m.instructions.toArray())
                if (i instanceof JumpInsnNode j && j.getOpcode() == Opcodes.GOTO && j.getPrevious() instanceof MethodInsnNode) m.instructions.set(i, new InsnNode(Opcodes.RETURN));
        }));
        assertEquals(2, p.changes);
        assertArrayEquals(original(FORMATS[0], 9, 9000), patched(p, FORMATS[0], 9, 9000));
        assertTrue(EntityVertices.ready());
    }

    /** With no room (35 bytes: the last one is padding and nobody writes it), the shortcut does not write: vanilla throws its usual exception instead of touching foreign memory. */
    @Test
    void noRoomDoesNotWriteOutside() {
        PatchedBuffer p = new PatchedBuffer(4096, null);
        patched(p, FORMATS[0], 11, 300);
        assertTrue(EntityVertices.ready());
        for (int remaining : new int[] {0, 1, 34}) {
            PatchedBuffer full = new PatchedBuffer(64, null);
            full.begin(FORMATS[0]);
            full.reserve(remaining);
            assertThrows(IndexOutOfBoundsException.class, () -> write(full.vertices(), 12, 1), "remaining " + remaining);
        }
    }

    @Test
    void aVertexLongerThanExpectedIsDetected() {
        PatchedBuffer p = new PatchedBuffer(4096, c -> inVertex(c, m -> {
            AbstractInsnNode last = null;
            for (AbstractInsnNode i : m.instructions) if (i instanceof IntInsnNode k && k.operand == 8) last = i;
            m.instructions.set(last, new IntInsnNode(Opcodes.BIPUSH, 12));
        }));
        p.begin(FORMATS[0]);
        write(p.vertices(), 10, 4);
        assertFalse(EntityVertices.watching());
    }
}
