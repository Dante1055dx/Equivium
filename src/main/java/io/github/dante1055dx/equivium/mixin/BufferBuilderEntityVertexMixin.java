package io.github.dante1055dx.equivium.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import io.github.dante1055dx.equivium.fixes.ShaderVertices;
import io.github.dante1055dx.equivium.fixes.EntityVertices;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.nio.ByteBuffer;

/**
 * entity_vertex_bulk_write ({@link EntityVertices}). {@code ModPatches.entityVertices} makes {@code BufferBuilder.vertex} call {@link #equivium$writeDirect} on
 * entering its direct path, and replaces its {@code endVertex} with {@link #equivium$endVertex}, which compares if there is anything to compare.
 */
@Mixin(value = BufferBuilder.class, priority = 1601)
public abstract class BufferBuilderEntityVertexMixin {
    @Shadow
    private ByteBuffer buffer;
    @Shadow
    private int nextElementByte;
    @Shadow
    private boolean fullFormat;
    /** What the fast path would have written for the vertex vanilla is writing; below, the offset where that vertex started. */
    @Unique
    private ByteBuffer equivium$fastPathBytes;
    @Unique
    private int equivium$vertexStart;
    @Unique
    private boolean equivium$comparing;
    @Unique
    private int equivium$written;

    @Shadow
    public abstract void endVertex();

    @Unique
    public boolean equivium$writeDirect(float x, float y, float z, float r, float g, float b, float a, float u, float v, int overlay, int light, float nx, float ny, float nz) {
        int offset = nextElementByte, bytes = fullFormat ? 36 : 32;
        // With no room left, vanilla throws its usual exception.
        if (offset < 0 || offset + bytes > buffer.limit()) return false;
        if (EntityVertices.ready()) {
            ShaderVertices.write(MemoryUtil.memAddress0(buffer) + offset, fullFormat, x, y, z, r, g, b, a, u, v, overlay, light, nx, ny, nz);
            nextElementByte = offset + bytes;
            if ((++equivium$written & 4095) == 0) EntityVertices.count(4096);
            endVertex();
            return true;
        }
        if (EntityVertices.watching()) {
            if (equivium$fastPathBytes == null) equivium$fastPathBytes = ByteBuffer.allocateDirect(40);
            ShaderVertices.write(MemoryUtil.memAddress0(equivium$fastPathBytes), fullFormat, x, y, z, r, g, b, a, u, EntityVertices.control() ? v + 1 : v, overlay, light, nx, ny, nz);
            equivium$vertexStart = offset;
            equivium$comparing = true;
        }
        return false;
    }

    @Unique
    public void equivium$endVertex() {
        if (equivium$comparing) {
            equivium$comparing = false;
            EntityVertices.compare(MemoryUtil.memAddress0(buffer) + equivium$vertexStart, MemoryUtil.memAddress0(equivium$fastPathBytes), nextElementByte - equivium$vertexStart, fullFormat ? 36 : 32);
        }
        endVertex();
    }
}
