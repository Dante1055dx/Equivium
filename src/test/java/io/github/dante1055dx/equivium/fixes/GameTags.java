package io.github.dante1055dx.equivium.fixes;

import io.github.dante1055dx.equivium.bootstrap.ModPatches;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.function.Function;

/**
 * The game's {@code Holder.Reference} and {@code TagKey}, with and without the patch. Because they refer to each other, all the game classes they use are
 * loaded separately in both cases. From the outside they are driven through a {@link Function}: "thousandQueries" is the number of affirmative answers out of 1024
 * queries; "allAnswers" is every answer; "rebindTags" rebinds different tags for all holders; "capLookup" caps the lookup at one hundred numbered tags; "nullTag" asks
 * about a null tag; "counters" returns the comparison and mismatch counters.
 */
public final class GameTags implements Function<String, Object> {
    private final List<Holder.Reference<Block>> holders = new ArrayList<>();
    private final List<TagKey<Block>> tags = new ArrayList<>();
    private final int[] holderIndex = new int[1024], tagIndex = new int[1024];
    private final Random random = new Random(7);
    private TagKey<Block> nullTag;

    /** @param patched with the fix applied; {@code mode}, the mode it will have in that copy */
    @SuppressWarnings("unchecked")
    public static Function<String, Object> create(boolean patched, String mode) {
        try {
            System.setProperty("equivium.fix.direct_tag_lookup", mode);
            return (Function<String, Object>) new Loader(patched).loadClass(GameTags.class.getName()).getConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        } finally {
            System.clearProperty("equivium.fix.direct_tag_lookup");
        }
    }

    @SuppressWarnings("unchecked")
    public GameTags() throws ReflectiveOperationException {
        // Read the mode now, while the property is set.
        Fixes.DIRECT_TAG_LOOKUP.mode();
        HolderOwner<Block> owner = new HolderOwner<>() {};
        // Registries.BLOCK would bootstrap every registry in the game.
        var keyConstructor = ResourceKey.class.getDeclaredConstructor(ResourceLocation.class, ResourceLocation.class);
        keyConstructor.setAccessible(true);
        var registryKey = (ResourceKey<? extends Registry<Block>>) keyConstructor.newInstance(id("minecraft", "root"), id("minecraft", "block"));
        for (int i = 0; i < 400; i++) {
            ResourceLocation id = id(i % 3 == 0 ? "forge" : "minecraft", "etiqueta/numero_" + i);
            // One in five is built without going through create: equal but not the same instance.
            tags.add(i % 5 == 0 ? new TagKey<>(registryKey, id) : TagKey.create(registryKey, id));
        }
        for (int i = 0; i < 600; i++) holders.add(Holder.Reference.createStandAlone(owner, ResourceKey.create(registryKey, id("minecraft", "bloque_" + i))));
        reload();
    }

    private static ResourceLocation id(String namespace, String path) { return ResourceLocation.fromNamespaceAndPath(namespace, path); }

    /** As in the game: many holders with few tags and some with many. */
    private void reload() {
        for (Holder.Reference<Block> holder : holders) {
            List<TagKey<Block>> ownTags = new ArrayList<>();
            int count = random.nextInt(4) == 0 ? 0 : random.nextInt(20) == 0 ? 40 : 1 + random.nextInt(9);
            for (int k = 0; k < count; k++) {
                TagKey<Block> tag = tags.get(random.nextInt(tags.size()));
                ownTags.add(random.nextBoolean() ? tag : new TagKey<>(tag.registry(), id(tag.location().getNamespace(), tag.location().getPath())));
            }
            holder.bindTags(ownTags);
        }
        for (int i = 0; i < holderIndex.length; i++) {
            holderIndex[i] = random.nextInt(holders.size());
            tagIndex[i] = random.nextInt(tags.size());
        }
    }

    @Override
    public Object apply(String query) {
        switch (query) {
            case "thousandQueries" -> {
                int count = 0;
                for (int i = 0; i < holderIndex.length; i++) if (holders.get(holderIndex[i]).is(tags.get(tagIndex[i]))) count++;
                return count;
            }
            case "allAnswers" -> {
                StringBuilder answers = new StringBuilder();
                for (var holder : holders) for (var tag : tags) answers.append(holder.is(tag) ? '1' : '0');
                return answers.toString();
            }
            case "rebindTags" -> {
                reload();
                return null;
            }
            case "capLookup" -> {
                TagLookup.max = 100;
                return null;
            }
            case "nullTag" -> {
                try {
                    return holders.get(0).is(nullTag);
                } catch (NullPointerException e) {
                    return "NullPointerException";
                }
            }
            case "counters" -> { return new long[] {Fixes.DIRECT_TAG_LOOKUP.comparisons.sum(), Fixes.DIRECT_TAG_LOOKUP.mismatches.sum()}; }
            default -> throw new IllegalArgumentException(query);
        }
    }

    private static final class Loader extends ClassLoader {
        private final boolean patched;

        Loader(boolean patched) {
            super(GameTags.class.getClassLoader());
            this.patched = patched;
        }

        @Override
        protected Class<?> loadClass(String n, boolean resolve) throws ClassNotFoundException {
            if (!n.startsWith("net.minecraft.") && !n.startsWith("net.minecraftforge.registries.") && !n.startsWith("io.github.dante1055dx.equivium.fixes.")) return super.loadClass(n, resolve);
            synchronized (getClassLoadingLock(n)) {
                Class<?> c = findLoadedClass(n);
                if (c != null) return c;
                try (InputStream in = getParent().getResourceAsStream(n.replace('.', '/') + ".class")) {
                    byte[] b = Objects.requireNonNull(in, n).readAllBytes();
                    if (patched && n.equals("net.minecraft.tags.TagKey")) b = patch(b, "IndexedTag", "equivium$index", "I", false);
                    if (patched && n.equals("net.minecraft.core.Holder$Reference")) b = patch(b, "TagHolder", "equivium$tagTable", "Lio/github/dante1055dx/equivium/fixes/TagLookup$TagTable;", true);
                    return defineClass(n, b, 0, b.length);
                } catch (IOException | NullPointerException e) {
                    throw new ClassNotFoundException(n, e);
                }
            }
        }

        /** What the two mixins do and, on the holder, the real patch. */
        private static byte[] patch(byte[] b, String interfaceName, String field, String type, boolean isHolder) {
            ClassNode c = new ClassNode();
            new ClassReader(b).accept(c, 0);
            c.interfaces.add("io/github/dante1055dx/equivium/fixes/TagLookup$" + interfaceName);
            c.fields.add(new FieldNode(Opcodes.ACC_PRIVATE, field, type, null, null));
            MethodNode getter = new MethodNode(Opcodes.ACC_PUBLIC, field, "()" + type, null, null), setter = new MethodNode(Opcodes.ACC_PUBLIC, field, "(" + type + ")V", null, null);
            getter.visitVarInsn(Opcodes.ALOAD, 0);
            getter.visitFieldInsn(Opcodes.GETFIELD, c.name, field, type);
            getter.visitInsn(isHolder ? Opcodes.ARETURN : Opcodes.IRETURN);
            setter.visitVarInsn(Opcodes.ALOAD, 0);
            setter.visitVarInsn(isHolder ? Opcodes.ALOAD : Opcodes.ILOAD, 1);
            setter.visitFieldInsn(Opcodes.PUTFIELD, c.name, field, type);
            setter.visitInsn(Opcodes.RETURN);
            c.methods.add(getter);
            c.methods.add(setter);
            if (isHolder && ModPatches.tagLookup(c) != 1) throw new IllegalStateException("is(TagKey) not patched");
            ClassWriter w = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            c.accept(w);
            return w.toByteArray();
        }
    }
}
