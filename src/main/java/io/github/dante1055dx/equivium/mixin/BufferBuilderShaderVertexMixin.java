package io.github.dante1055dx.equivium.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferVertexConsumer;
import com.mojang.blaze3d.vertex.DefaultedVertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import io.github.dante1055dx.equivium.fixes.ShaderVertices;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.nio.ByteBuffer;

/**
 * shader_vertex_bulk_write ({@link ShaderVertices}). {@code ModPatches.vertices} replaces, in {@code BufferBuilder.vertex}, the call to the
 * element-by-element path with {@link #equivium$vertex}: this is only reached when vanilla cannot use its direct path.
 */
@Mixin(value = BufferBuilder.class, priority = 1600)
public abstract class BufferBuilderShaderVertexMixin extends DefaultedVertexConsumer implements BufferVertexConsumer {
    @Shadow
    private ByteBuffer buffer;
    @Shadow
    private int nextElementByte;
    @Shadow
    private int elementIndex;
    @Shadow
    private VertexFormatElement currentElement;
    @Shadow
    private VertexFormat format;
    @Unique
    private ShaderVertices.Plan equivium$plan;
    @Unique
    private int equivium$count;

    @Unique
    public void equivium$vertex(float x, float y, float z, float r, float g, float b, float a, float u, float v, int overlay, int light, float nx, float ny, float nz) {
        ShaderVertices.Plan p = equivium$plan;
        if (p == null || p.format != format) equivium$plan = p = ShaderVertices.plan(format);
        if (elementIndex == 0 && p.applies() && nextElementByte + p.bytes <= buffer.capacity() && ShaderVertices.enabled()) {
            if (p.ready && ShaderVertices.fastPath()) {
                ShaderVertices.write(MemoryUtil.memAddress0(buffer) + nextElementByte, p.withOverlay, x, y, z, r, g, b, a, u, v, overlay, light, nx, ny, nz);
                nextElementByte += p.bytes;
                elementIndex = p.index;
                currentElement = p.element;
                ShaderVertices.putExtra((BufferBuilder) (Object) this, p);
                if ((++equivium$count & 4095) == 0) ShaderVertices.count(4096);
                endVertex();
                return;
            }
            equivium$compare(p, x, y, z, r, g, b, a, u, v, overlay, light, nx, ny, nz);
            return;
        }
        super.vertex(x, y, z, r, g, b, a, u, v, overlay, light, nx, ny, nz);
    }

    /** The {@code VertexConsumer.vertex} path, call by call, and the comparison right before {@code endVertex}. */
    @Unique
    private void equivium$compare(ShaderVertices.Plan p, float x, float y, float z, float r, float g, float b, float a, float u, float v, int overlay, int light,
            float nx, float ny, float nz) {
        BufferBuilder self = (BufferBuilder) (Object) this;
        int start = nextElementByte;
        Object[] before = ShaderVertices.snapshot(self, p);
        this.vertex((double) x, (double) y, (double) z);
        this.color(r, g, b, a);
        this.uv(u, v);
        this.overlayCoords(overlay);
        this.uv2(light);
        this.normal(nx, ny, nz);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            long copy = stack.nmalloc(4, 40);
            ShaderVertices.write(copy, p.withOverlay, x, y, z, r, g, b, a, u, ShaderVertices.control() ? v + 1 : v, overlay, light, nx, ny, nz);
            ShaderVertices.compare(self, p, before, nextElementByte - start, elementIndex, currentElement, MemoryUtil.memAddress0(buffer) + start, copy);
        }
        this.endVertex();
    }
}
