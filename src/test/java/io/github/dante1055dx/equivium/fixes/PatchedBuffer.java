package io.github.dante1055dx.equivium.fixes;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.dante1055dx.equivium.bootstrap.ModPatches;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.function.Consumer;

/**
 * The game's BufferBuilder with BufferBuilderEntityVertexMixin and its patch applied the way Mixin applies them, loaded separately: the tests run the real
 * code and not a copy. It does not replace a run of the game, where the changes from other mods are also present.
 */
public class PatchedBuffer {
    private static final String BB = "com/mojang/blaze3d/vertex/BufferBuilder", MIXIN = "io/github/dante1055dx/equivium/mixin/BufferBuilderEntityVertexMixin";
    private final Class<?> bufferClass;
    public final int changes;
    private final Object instance;

    /** @param breaker changes the BufferBuilder before the patch (the negative controls); null leaves it as is */
    public PatchedBuffer(int capacity, Consumer<ClassNode> breaker) { this(capacity, breaker, true); }

    /** @param patch false: the same class loaded the same way, without the patch (to compare timings) */
    public PatchedBuffer(int capacity, Consumer<ClassNode> breaker, boolean patch) {
        try {
            ClassNode c = read(BB, null), x = read(MIXIN, new SimpleRemapper(MIXIN, BB));
            for (FieldNode f : x.fields) if (f.name.startsWith("equivium$")) c.fields.add(f);
            for (MethodNode m : x.methods) if (m.name.startsWith("equivium$")) c.methods.add(m);
            if (breaker != null) breaker.accept(c);
            changes = patch ? ModPatches.entityVertices(c) : 0;
            ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            c.accept(w);
            bufferClass = new Loader(w.toByteArray()).loadClass(BB.replace('/', '.'));
            instance = bufferClass.getConstructor(int.class).newInstance(capacity);
        } catch (IOException | ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static ClassNode read(String name, SimpleRemapper remapper) throws IOException {
        try (InputStream in = BufferBuilder.class.getClassLoader().getResourceAsStream(name + ".class")) {
            if (in == null) throw new IOException("not found: " + name);
            ClassNode c = new ClassNode();
            new ClassReader(in.readAllBytes()).accept(remapper == null ? c : new ClassRemapper(c, remapper), 0);
            return c;
        }
    }

    public VertexConsumer vertices() { return (VertexConsumer) instance; }

    public void begin(VertexFormat f) { call(instance, "begin", new Class<?>[] {VertexFormat.Mode.class, VertexFormat.class}, VertexFormat.Mode.QUADS, f); }

    /** The finished bytes; the buffer is left free for the next one. */
    public byte[] finish() {
        Object result = call(instance, "end", new Class<?>[0]);
        ByteBuffer b = (ByteBuffer) call(result, "vertexBuffer", new Class<?>[0]);
        byte[] a = new byte[b.remaining()];
        b.get(b.position(), a);
        call(result, "release", new Class<?>[0]);
        return a;
    }

    /** Like {@link #finish}, without copying the bytes: to measure only what the game does. */
    public int close() {
        Object result = call(instance, "end", new Class<?>[0]);
        int n = ((BufferBuilder.DrawState) call(result, "drawState", new Class<?>[0])).vertexCount();
        call(result, "release", new Class<?>[0]);
        return n;
    }

    /** Leaves the buffer as if it were already written up to the point where only that many bytes remain. */
    void reserve(int bytes) {
        try {
            Field bufferField = bufferClass.getDeclaredField("buffer"), nextByteField = bufferClass.getDeclaredField("nextElementByte");
            bufferField.setAccessible(true);
            nextByteField.setAccessible(true);
            nextByteField.setInt(instance, ((ByteBuffer) bufferField.get(instance)).capacity() - bytes);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object call(Object target, String methodName, Class<?>[] types, Object... args) {
        try {
            Method m = target.getClass().getMethod(methodName, types);
            return m.invoke(target, args);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException r) throw r;
            throw new IllegalStateException(e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** BufferBuilder and its inner classes are defined here; everything else comes from the usual loader. */
    private static final class Loader extends ClassLoader {
        private final byte[] patchedBytes;

        Loader(byte[] patchedBytes) {
            super(BufferBuilder.class.getClassLoader());
            this.patchedBytes = patchedBytes;
        }

        @Override
        protected Class<?> loadClass(String n, boolean resolve) throws ClassNotFoundException {
            String bb = BB.replace('/', '.');
            if (!n.equals(bb) && !n.startsWith(bb + "$")) return super.loadClass(n, resolve);
            synchronized (getClassLoadingLock(n)) {
                Class<?> loaded = findLoadedClass(n);
                if (loaded != null) return loaded;
                try (InputStream in = getParent().getResourceAsStream(n.replace('.', '/') + ".class")) {
                    if (in == null) throw new ClassNotFoundException(n);
                    byte[] b = n.equals(bb) ? patchedBytes : in.readAllBytes();
                    return defineClass(n, b, 0, b.length);
                } catch (IOException e) {
                    throw new ClassNotFoundException(n, e);
                }
            }
        }
    }
}
