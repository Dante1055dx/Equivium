package io.github.dante1055dx.equivium.fixes;

import com.google.common.collect.ImmutableMap;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** shader_vertex_bulk_write: the shortcut's bytes against those of vanilla's element-by-element path, in a format with extra data at the end. */
class ShaderVerticesTest {
    private static final VertexFormatElement EXTRA_ELEMENT = new VertexFormatElement(0, VertexFormatElement.Type.INT, VertexFormatElement.Usage.GENERIC, 1);

    private static VertexFormat withExtra(VertexFormat f) {
        ImmutableMap.Builder<String, VertexFormatElement> m = ImmutableMap.builder();
        int i = 0;
        for (VertexFormatElement e : f.getElements()) m.put("e" + i++, e);
        return new VertexFormat(m.put("extra", EXTRA_ELEMENT).build());
    }

    @Test
    void onlyThoseThatStartTheSame() {
        assertTrue(ShaderVertices.begin(withExtra(DefaultVertexFormat.NEW_ENTITY), DefaultVertexFormat.NEW_ENTITY));
        assertTrue(ShaderVertices.begin(withExtra(DefaultVertexFormat.BLOCK), DefaultVertexFormat.BLOCK));
        assertFalse(ShaderVertices.begin(withExtra(DefaultVertexFormat.BLOCK), DefaultVertexFormat.NEW_ENTITY));
        assertFalse(ShaderVertices.begin(DefaultVertexFormat.NEW_ENTITY, DefaultVertexFormat.NEW_ENTITY));
        assertFalse(ShaderVertices.begin(DefaultVertexFormat.POSITION_COLOR_TEX, DefaultVertexFormat.BLOCK));
    }

    @Test
    void sameBytes() {
        Random random = new Random(1);
        float[] oddValues = {0, -0F, 1, -1, 0.5F, 1.7F, -3, 255, 1e9F, -1e9F, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.MIN_VALUE};
        for (VertexFormat shortFormat : new VertexFormat[] {DefaultVertexFormat.NEW_ENTITY, DefaultVertexFormat.BLOCK}) {
            VertexFormat f = withExtra(shortFormat);
            int bytes = shortFormat.getVertexSize();
            long shortcut = MemoryUtil.nmemAlloc(64);
            for (int n = 0; n < 20_000; n++) {
                float[] d = new float[12];
                for (int i = 0; i < 12; i++) d[i] = random.nextInt(4) == 0 ? oddValues[random.nextInt(oddValues.length)] : random.nextFloat() * 4 - 2;
                int overlay = random.nextInt(), light = random.nextInt();
                BufferBuilder b = new BufferBuilder(64);
                b.begin(VertexFormat.Mode.QUADS, f);
                b.vertex((double) d[0], (double) d[1], (double) d[2]);
                b.color(d[3], d[4], d[5], d[6]);
                b.uv(d[7], d[8]);
                b.overlayCoords(overlay);
                b.uv2(light);
                b.normal(d[9], d[10], d[11]);
                assertEquals(EXTRA_ELEMENT, b.currentElement());
                b.putFloat(0, 0);
                b.nextElement();
                b.endVertex();
                ByteBuffer original = b.end().vertexBuffer();
                ShaderVertices.write(shortcut, shortFormat == DefaultVertexFormat.NEW_ENTITY, d[0], d[1], d[2], d[3], d[4], d[5], d[6], d[7], d[8], overlay, light, d[9], d[10], d[11]);
                for (int i = 0; i < bytes - 1; i++) assertEquals(original.get(i), MemoryUtil.memGetByte(shortcut + i), "byte " + i + " of case " + n);
            }
            MemoryUtil.nmemFree(shortcut);
        }
    }
}
