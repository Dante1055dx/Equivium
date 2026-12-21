package io.github.dante1055dx.equivium.fixes;

import com.google.common.collect.ImmutableList;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import net.minecraft.util.Mth;
import org.lwjgl.system.MemoryUtil;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@code BufferBuilder.vertex} with all the data at once has a direct path in vanilla, but only for two exact formats (entities and
 * blocks). A mod that appends data to the end of those formats (Oculus with a shader pack on: tangent, mid texture, entity) loses it:
 * each vertex goes through six calls that advance element by element (61.9 ms per frame with 160 injured zombies). Here, if the
 * format STARTS the same as one of those two, the start is written at once, with the same bytes, and the mod keeps writing the tail in
 * {@code endVertex}, as always.
 * <p>
 * The state the buffer ends up in is not assumed: it is learned. For each format, the first {@link #TESTING} vertices go through the original path,
 * watching which fields it changes (including those added by other mods; if it changes an unknown one, that format does not use the shortcut) and comparing the bytes.
 */
public final class ShaderVertices {
    private static final Fix FIX = Fixes.SHADER_VERTEX_BULK_WRITE;
    static final int TESTING = 256;
    /** The pointer that Embeddium keeps in parallel with vanilla's. */
    private static final String EMBEDDIUM_FIELD = "embeddium$currentExtendedElement";
    private static final List<Field> FIELDS = new ArrayList<>();
    /** (BufferBuilder, Object) → void; null if that field does not exist. */
    private static final MethodHandle SET_EXTRA;
    private static final Map<VertexFormat, Plan> PLANS = new ConcurrentHashMap<>();

    static {
        MethodHandle setter = null;
        try {
            for (Field f : BufferBuilder.class.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                // Equivium's own fields do not count.
                if (f.getName().startsWith("equivium$")) continue;
                FIELDS.add(f);
                if (f.getName().equals(EMBEDDIUM_FIELD)) {
                    setter = MethodHandles.lookup().unreflectSetter(f).asType(MethodType.methodType(void.class, BufferBuilder.class, Object.class));
                }
            }
        } catch (IllegalAccessException | RuntimeException e) {
            FIX.recordFailure(e);
        }
        SET_EXTRA = setter;
    }

    private ShaderVertices() {}

    /** What is known about a format. */
    public static final class Plan {
        public final VertexFormat format;
        /** Bytes at the start (36 with the overlay layer, 32 without it); 0 if the format does not start like one of the two vanilla ones. */
        public final int bytes;
        public final boolean withOverlay;
        /** How the buffer is left after the start; learned from the original path. */
        public int index;
        public VertexFormatElement element;
        private Object extra;
        /** Only true once what was learned has been checked {@link #TESTING} times. */
        public volatile boolean ready;
        private volatile boolean learned, discarded;
        private final AtomicInteger verified = new AtomicInteger();

        Plan(VertexFormat f) {
            format = f;
            withOverlay = begin(f, DefaultVertexFormat.NEW_ENTITY);
            bytes = withOverlay ? DefaultVertexFormat.NEW_ENTITY.getVertexSize() : begin(f, DefaultVertexFormat.BLOCK) ? DefaultVertexFormat.BLOCK.getVertexSize() : 0;
        }

        public boolean applies() { return bytes != 0 && !discarded; }

        void discard(String reason) {
            discarded = true;
            ready = false;
            FIX.mismatch(reason);
        }
    }

    static boolean begin(VertexFormat f, VertexFormat start) {
        ImmutableList<VertexFormatElement> a = f.getElements(), b = start.getElements();
        return a.size() > b.size() && a.subList(0, b.size()).equals(b);
    }

    public static Plan plan(VertexFormat f) { return PLANS.computeIfAbsent(f, Plan::new); }

    /** The start of the vertex at {@code p}: the same bytes as the element-by-element path (which does not write the padding one either, the last).
     * Grouped into integers, in this machine's order (little endian, the only one in Minecraft on Windows, Linux and macOS): whoever uses it checks that. */
    public static void write(long p, boolean withOverlay, float x, float y, float z, float r, float g, float b, float a, float u, float v, int overlay, int light,
            float nx, float ny, float nz) {
        MemoryUtil.memPutFloat(p, x);
        MemoryUtil.memPutFloat(p + 4, y);
        MemoryUtil.memPutFloat(p + 8, z);
        MemoryUtil.memPutInt(p + 12, (int) (r * 255.0F) & 255 | ((int) (g * 255.0F) & 255) << 8 | ((int) (b * 255.0F) & 255) << 16 | (int) (a * 255.0F) << 24);
        MemoryUtil.memPutFloat(p + 16, u);
        MemoryUtil.memPutFloat(p + 20, v);
        long q = p + 24;
        if (withOverlay) {
            MemoryUtil.memPutInt(q, overlay);
            q += 4;
        }
        MemoryUtil.memPutInt(q, light);
        MemoryUtil.memPutShort(q + 4, (short) (normal(nx) & 255 | normal(ny) << 8));
        MemoryUtil.memPutByte(q + 6, (byte) normal(nz));
    }

    private static int normal(float n) { return (int) (Mth.clamp(n, -1.0F, 1.0F) * 127.0F); }

    /** Leaves Embeddium's pointer where the original path leaves it. */
    public static void putExtra(BufferBuilder b, Plan p) {
        if (SET_EXTRA == null) return;
        try {
            SET_EXTRA.invokeExact(b, p.extra);
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    /** The values of all the fields before the original path, in the first {@link #TESTING} and then in one out of every 256 (CHECK); otherwise null. */
    public static Object[] snapshot(BufferBuilder b, Plan p) {
        int n = p.verified.get();
        return p.learned && n >= TESTING && (n & 255) != 0 ? null : fieldValues(b);
    }

    private static Object[] fieldValues(BufferBuilder b) {
        Object[] v = new Object[FIELDS.size()];
        try {
            for (int i = 0; i < v.length; i++) v[i] = FIELDS.get(i).get(b);
        } catch (IllegalAccessException e) {
            FIX.recordFailure(e);
        }
        return v;
    }

    /**
     * After the original path (before {@code endVertex}): learns or compares the state, and compares the bytes with those the shortcut would have written.
     *
     * @param original where the original path wrote them
     * @param shortcut a copy made with {@link #write}
     */
    public static void compare(BufferBuilder b, Plan p, Object[] before, int advance, int index, VertexFormatElement element, long original, long shortcut) {
        FIX.comparisons.increment();
        if (before != null) {
            Object[] after = fieldValues(b);
            Object extra = null;
            for (int i = 0; i < after.length; i++) {
                String n = knownName(FIELDS.get(i));
                if (n.equals(EMBEDDIUM_FIELD)) extra = after[i];
                else if (!sameValue(before[i], after[i]) && !n.equals("element_index") && !n.equals("next_element_byte") && !n.equals("current_element")) {
                    p.discard("the original path changes an unknown BufferBuilder field: " + FIELDS.get(i).getName() + " (" + p.format + ")");
                    return;
                }
            }
            if (!p.learned) {
                p.index = index;
                p.element = element;
                p.extra = extra;
                p.learned = true;
            } else if (extra != p.extra) {
                p.discard("different Embeddium pointer in " + p.format);
                return;
            }
        }
        if (advance != p.bytes || index != p.index || element != p.element) {
            p.discard("different state in " + p.format + ": advance " + advance + ", not " + p.bytes + ", element " + index + ", not " + p.index);
            return;
        }
        // The last byte is padding: neither path writes it.
        for (int i = 0; i < p.bytes - 1; i++) {
            byte x = MemoryUtil.memGetByte(original + i), y = MemoryUtil.memGetByte(shortcut + i);
            if (x != y) {
                p.discard("byte " + i + " differs in " + p.format + ": " + x + ", not " + y);
                return;
            }
        }
        if (p.verified.incrementAndGet() >= TESTING) p.ready = true;
    }

    private static boolean sameValue(Object a, Object b) {
        // Numbers arrive in new boxes; everything else, by identity.
        return a == b || a instanceof Number && a.equals(b) || a instanceof Boolean && a.equals(b);
    }

    /** The three vanilla fields that the original path moves, under their development name or the installed game's. */
    private static String knownName(Field f) {
        return switch (f.getName()) {
            case "nextElementByte", "f_85652_" -> "next_element_byte";
            case "currentElement", "f_85655_" -> "current_element";
            case "elementIndex", "f_85656_" -> "element_index";
            default -> f.getName();
        };
    }

    public static boolean fastPath() { return FIX.mode() == Fixes.Mode.ON; }

    public static boolean enabled() { return FIX.mode() != Fixes.Mode.OFF; }

    public static boolean control() { return FIX.control(); }

    /** In blocks: a shared counter per vertex would cost more than the vertex. */
    public static void count(int n) {
        FIX.runs.add(n);
        FIX.skips.add(n);
    }
}
