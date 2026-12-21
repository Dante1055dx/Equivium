package io.github.dante1055dx.equivium.fixes;

import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.AbortableIterationConsumer.Continuation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * entity_box_index: {@code EntitySection.getEntities} (collisions, pushing, hits, projectiles, target search) asks ALL the entities of every 16³ section
 * that the search touches for their box, even when the search is half a block wide. With the horde packed together, each zombie checks every entity in
 * its section on every tick: 10.5% of the server thread in the shootout (JFR, 2026-12-18). Now each section has a strip index
 * ({@link EntityStripIndex}): it skips straight to the entities that can touch the search and returns them in the same order.
 * <p>
 * Server only: on the client, id_mask changes the box while the player aims. The stored box is the one in the {@code bb} field, which only
 * {@code setBoundingBox} writes. The box is not stored (it is asked for every time) for a class that overrides {@code getBoundingBox}, nor for an entity
 * that is riding something: Superb Warfare 0.8.9.2 changes it for the passengers of its vehicles. Those are the only two mods in the modpack that touch
 * that method (checked 2026-12-19).
 * <p>
 * CHECK: gets the list both ways, compares it by identity and order, and lets vanilla do the work. In ON, one in every {@value #CHECK_EVERY} searches is
 * compared the same way: if a mod that is not in this modpack changes the box through another path, the fix turns itself off and says so. Negative control
 *: in CHECK and with {@code -Dequivium.control.entity_box_index=true} the moves are not recorded, and differences must show up.
 */
public final class EntityBoxIndex {
    private static final Fix FIX = Fixes.ENTITY_BOX_INDEX;
    private static final int CHECK_EVERY = 1024;
    private static final boolean CONTROL = SystemProperties.flag("control.entity_box_index");
    private static final Set<String> BOX_CHANGING_CLASSES = ConcurrentHashMap.newKeySet();
    /** No atomics: almost always written by the server thread, and losing a count does not matter (counting must not cost more than the fix). */
    private static int searches, examined;

    static {
        FIX.extra = EntityBoxIndex::extra;
        // The box numbers are stored: if another mod makes them mutable, a box could change without going through setBoundingBox.
        if (!immutable(AABB.class)) FIX.recordFailure(new IllegalStateException("the AABB bounds are no longer final"));
    }

    private EntityBoxIndex() {}

    static boolean immutable(Class<?> c) {
        for (Field f : c.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers()) && !Modifier.isFinal(f.getModifiers())) return false;
        return true;
    }

    /** Implemented by the {@code EntitySection} mixin: what vanilla would do, without the shortcut. */
    public interface IndexedSection {
        Iterable<Entity> equivium$list();

        int equivium$size();
    }

    private static final class Method {
        static final OverrideClassifier CHANGES_BOX = new OverrideClassifier(Entity.class,
                ObfuscationReflectionHelper.findMethod(Entity.class, "m_20191_").getName(), c -> BOX_CHANGING_CLASSES.add(c.getName()));
    }

    public static boolean boxChanged(Entity e) {
        try {
            return Method.CHANGES_BOX.overrides(e.getClass());
        } catch (RuntimeException | LinkageError x) {
            FIX.recordFailure(x);
            return true;
        }
    }

    public static boolean withoutTrackingMoves() { return CONTROL && FIX.mode() == Mode.CHECK; }

    public static EntityStripIndex<Entity> create() { return new EntityStripIndex<>((e, q) -> e.getBoundingBox().intersects(q)); }

    /** The answer, or null if vanilla has to answer. */
    @Nullable
    public static Continuation find(IndexedSection s, @Nullable EntityStripIndex<Entity> c, AABB q, AbortableIterationConsumer<? super Entity> a) {
        return c != null && usable(s, c, null, q) ? c.traverse(q, a) : null;
    }

    @Nullable
    public static <U extends Entity> Continuation find(IndexedSection s, @Nullable EntityStripIndex<Entity> c, EntityTypeTest<Entity, U> type, AABB q,
                                                         AbortableIterationConsumer<? super U> a) {
        return c != null && usable(s, c, type, q) ? c.traverse(type.getBaseClass(), type::tryCast, q, a) : null;
    }

    private static boolean usable(IndexedSection s, EntityStripIndex<Entity> c, @Nullable EntityTypeTest<Entity, ?> type, AABB q) {
        Mode mode = FIX.mode();
        if (mode == Mode.OFF) return false;
        if (c.count() != s.equivium$size()) {
            FIX.recordFailure(new IllegalStateException("the section has " + c.count() + " boxes and " + s.equivium$size() + " entities"));
            return false;
        }
        boolean checking = mode == Mode.CHECK;
        if ((++searches & CHECK_EVERY - 1) != 0 && !checking) return true;
        String diff = compare(s, c, type, q);
        if (diff != null) {
            FIX.mismatch(diff);
            if (!checking) FIX.recordFailure(new IllegalStateException("a search differed from vanilla: " + diff));
        }
        return diff == null && !checking;
    }

    @Nullable
    private static String compare(IndexedSection s, EntityStripIndex<Entity> c, @Nullable EntityTypeTest<Entity, ?> type, AABB q) {
        List<Entity> expected = new ArrayList<>(), obtained = new ArrayList<>();
        for (Entity e : s.equivium$list()) {
            if ((type == null || type.getBaseClass().isInstance(e) && type.tryCast(e) != null) && e.getBoundingBox().intersects(q)) expected.add(e);
        }
        AbortableIterationConsumer<Entity> collector = e -> {
            obtained.add(e);
            return Continuation.CONTINUE;
        };
        if (type == null) c.traverse(q, collector);
        else c.<Entity>traverse(type.getBaseClass(), type::tryCast, q, collector);
        examined += c.count();
        FIX.comparisons.increment();
        return EntityCollisions.compareByIdentity(expected, obtained);
    }

    private static Map<String, Object> extra() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("searches_approx", searches);
        m.put("entities_compared_approx", examined);
        m.put("classes_that_change_their_box", new TreeSet<>(BOX_CHANGING_CLASSES));
        return m;
    }
}
