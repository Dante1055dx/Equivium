package io.github.dante1055dx.equivium.fixes;

import com.google.common.collect.ImmutableList;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import io.github.dante1055dx.equivium.mixin.EntityGetterSectionsAccessor;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.level.entity.LevelEntityGetterAdapter;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.entity.PartEntity;
import net.minecraftforge.fml.util.ObfuscationReflectionHelper;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Predicate;

/**
 * entity_collision_section_skip: {@code getEntityCollisions(entity, box)} returns the boxes of the entities that a moving entity collides with
 * ({@code Entity.collide}, also called from Alex's Caves and the VIX model). Vanilla (Forge 47.4.4, javap) asks {@code Level.getEntities} for the
 * entities in the sections the box touches, with the filter "not a spectator and {@code entity.canCollideWith(other)}", checking EVERY entity in
 * those sections ONE BY ONE. In a measurement that went from 0.9 % of the server thread with 25 creatures to 6.0 % with 200:
 * it grows with the square of the crowd.
 * <p>
 * Why a section can be skipped: {@code Entity.canCollideWith(other)} is {@code other.canBeCollidedWith() && ...}, and
 * {@code Entity.canBeCollidedWith()} always returns false (javap; no mixin in the pack touches either of them). If the class of the moving entity
 * does not change {@code canCollideWith}, the filter only lets through entities whose class changes {@code canBeCollidedWith} (boats, minecarts,
 * shulkers and those from mods that do so). Each section keeps a count of how many of those it holds ({@link CollidableSection}); a section with
 * zero adds nothing to the list and is skipped. The others are traversed with the same methods as vanilla (Radium's section traversal and
 * Pehkui's box keep working) and then the Forge parts, as in {@code Level.getEntities}. Same list, same order, same shapes.
 * <p>
 * It falls back to vanilla entirely: with OFF, if the entity's class changes {@code canCollideWith} (boats, minecarts), or if the entity
 * storage is not the vanilla one. CHECK returns the vanilla list, compares it object by object with the shortcut's list, and recounts the
 * collidable entities in each section to verify that the counter has not drifted. Negative control: in CHECK and with
 * {@code -Dequivium.control.entity_collision_section_skip=true}, the shortcut skips ALL sections and CHECK must count differences as soon as
 * something collidable is nearby (in ACTIVE it does nothing).
 */
public final class EntityCollisions {
    private static final Fix FIX = Fixes.ENTITY_COLLISION_SECTION_SKIP;
    private static final double MIN_SIZE = 1.0E-7D;
    private static final LongAdder TRAVERSED = new LongAdder(), VIA_VANILLA = new LongAdder();
    private static final Set<String> COLLIDABLE = ConcurrentHashMap.newKeySet(), COLLIDE_DIFFERENTLY = ConcurrentHashMap.newKeySet();
    private static volatile boolean negativeControl;

    static {
        FIX.extra = EntityCollisions::extra;
    }

    private EntityCollisions() {}

    /** The two Entity methods by their in-game name (SRG in the installed game; the Mojang name in the development environment). */
    private static final class Methods {
        static final OverrideClassifier CAN_BE_COLLIDED = new OverrideClassifier(Entity.class, methodName("m_5829_"), c -> COLLIDABLE.add(c.getName()));
        static final OverrideClassifier COLLIDES_DIFFERENTLY = new OverrideClassifier(Entity.class, methodName("m_7337_", Entity.class),
                c -> COLLIDE_DIFFERENTLY.add(c.getName()), Entity.class);

        private static String methodName(String srg, Class<?>... parameterTypes) {
            return ObfuscationReflectionHelper.findMethod(Entity.class, srg, parameterTypes).getName();
        }
    }

    /** Can it ever be collided with? Its class overrides {@code canBeCollidedWith}. Used by the sections mixin on every add and remove. */
    public static boolean canBeCollided(Entity e) {
        try {
            return Methods.CAN_BE_COLLIDED.overrides(e.getClass());
        } catch (RuntimeException | LinkageError err) {
            FIX.recordFailure(err);
            return true;
        }
    }

    private static boolean collidesDifferently(Entity e) {
        try {
            return Methods.COLLIDES_DIFFERENTLY.overrides(e.getClass());
        } catch (RuntimeException | LinkageError err) {
            FIX.recordFailure(err);
            return true;
        }
    }

    /** Once per server tick: the test harness changes the mode and the negative control at runtime. */
    public static void reread() {
        FIX.reread();
        negativeControl = SystemProperties.flag("control.entity_collision_section_skip");
    }

    /** {@code Level.getEntityCollisions} with the shortcut. Called by the Level mixin with its entity storage. */
    public static List<VoxelShape> collisions(Level level, LevelEntityGetter<Entity> getter, @Nullable Entity entity, AABB box) {
        Mode mode = FIX.mode();
        if (mode == Mode.OFF) return vanilla(level, entity, box);
        if (box.getSize() < MIN_SIZE) return List.of();
        EntitySectionStorage<Entity> sections = sections(getter);
        if (sections == null || entity != null && collidesDifferently(entity)) {
            VIA_VANILLA.increment();
            return vanilla(level, entity, box);
        }
        FIX.runs.increment();
        AABB inflated = box.inflate(MIN_SIZE);
        Collector r = new Collector(entity, inflated, mode == Mode.CHECK);
        if (mode != Mode.CHECK) {
            level.getProfiler().incrementCounter("getEntities");
            r.traverse(level, sections);
            return shapes(r.list());
        }
        List<Entity> expected = level.getEntities(entity, inflated, r.predicate());
        r.traverse(level, sections);
        FIX.comparisons.increment();
        String diff = compareByIdentity(expected, r.list());
        if (diff != null || r.counterMismatch != null) {
            FIX.mismatch((diff != null ? diff : "same list") + (r.counterMismatch != null ? " · " + r.counterMismatch : "")
                    + " · moving " + className(entity));
        }
        return shapes(expected);
    }

    /** The body of {@code EntityGetter.getEntityCollisions} as is (1.20.1, javap of the Forge 47.4.4 jar). */
    static List<VoxelShape> vanilla(Level level, @Nullable Entity entity, AABB box) {
        if (box.getSize() < MIN_SIZE) return List.of();
        Predicate<Entity> p = entity == null ? EntitySelector.CAN_BE_COLLIDED_WITH : EntitySelector.NO_SPECTATORS.and(entity::canCollideWith);
        return shapes(level.getEntities(entity, box.inflate(MIN_SIZE), p));
    }

    private static List<VoxelShape> shapes(List<Entity> list) {
        if (list.isEmpty()) return List.of();
        ImmutableList.Builder<VoxelShape> b = ImmutableList.builderWithExpectedSize(list.size());
        for (Entity e : list) b.add(Shapes.create(e.getBoundingBox()));
        return b.build();
    }

    /** The section storage if the entity getter is the vanilla one (server and client); otherwise null and it falls back to vanilla. */
    @SuppressWarnings("unchecked")
    private static EntitySectionStorage<Entity> sections(LevelEntityGetter<Entity> getter) {
        if (getter == null || getter.getClass() != LevelEntityGetterAdapter.class) return null;
        try {
            return (EntitySectionStorage<Entity>) ((EntityGetterSectionsAccessor) getter).equivium$sections();
        } catch (ClassCastException | LinkageError e) {
            FIX.recordFailure(e);
            return null;
        }
    }

    /** null if both lists hold the same objects in the same order; otherwise, where they differ. Classes only: never names. */
    static String compareByIdentity(List<?> expected, List<?> actual) {
        int n = Math.min(expected.size(), actual.size());
        for (int i = 0; i < n; i++) {
            if (expected.get(i) != actual.get(i)) {
                return "position " + i + ": vanilla " + className(expected.get(i)) + ", shortcut " + className(actual.get(i)) + " (sizes "
                        + expected.size() + " and " + actual.size() + ")";
            }
        }
        if (expected.size() == actual.size()) return null;
        return "sizes: vanilla " + expected.size() + ", shortcut " + actual.size() + (expected.size() > n
                ? "; extra in vanilla: " + className(expected.get(n)) : "; extra in the shortcut: " + className(actual.get(n)));
    }

    private static String className(Object o) { return o == null ? "null" : o.getClass().getSimpleName(); }

    private static Map<String, Object> extra() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sections_traversed", TRAVERSED.sum());
        m.put("queries_via_vanilla", VIA_VANILLA.sum());
        m.put("collidable_classes", new TreeSet<>(COLLIDABLE));
        m.put("classes_that_collide_differently", new TreeSet<>(COLLIDE_DIFFERENTLY));
        return m;
    }

    /** Traverses the sections like vanilla and skips those with no entity that can be collided with; then the parts, like Forge. */
    private static final class Collector implements AbortableIterationConsumer<EntitySection<Entity>> {
        private final Entity except;
        private final AABB box;
        private final boolean check;
        private Predicate<Entity> predicate;
        private List<Entity> list;
        String counterMismatch;
        /** Sections skipped and traversed: added up when the query ends, not one by one (each add is a CAS). */
        private int skipped, traversed;
        /** What the {@code Level.getEntities} consumer does with each entity in the box (and it never cuts the traversal short). */
        private final AbortableIterationConsumer<Entity> perEntity;

        Collector(@Nullable Entity except, AABB box, boolean check) {
            this.except = except;
            this.box = box;
            this.check = check;
            this.perEntity = e -> {
                if (e != except && predicate().test(e)) add(e);
                return AbortableIterationConsumer.Continuation.CONTINUE;
            };
        }

        /** The same filter vanilla builds; built on first use (most of the time it is not needed). */
        Predicate<Entity> predicate() {
            Predicate<Entity> p = predicate;
            if (p == null) {
                p = except == null ? EntitySelector.CAN_BE_COLLIDED_WITH : EntitySelector.NO_SPECTATORS.and(except::canCollideWith);
                predicate = p;
            }
            return p;
        }

        private void add(Entity e) {
            if (list == null) list = new ArrayList<>();
            list.add(e);
        }

        List<Entity> list() { return list == null ? List.of() : list; }

        void traverse(Level level, EntitySectionStorage<Entity> sections) {
            sections.forEachAccessibleNonEmptySection(box, this);
            if (skipped != 0) FIX.skips.add(skipped);
            if (traversed != 0) TRAVERSED.add(traversed);
            for (PartEntity<?> p : level.getPartEntities()) {
                if (p != except && p.getBoundingBox().intersects(box) && predicate().test(p)) add(p);
            }
        }

        @Override
        public AbortableIterationConsumer.Continuation accept(EntitySection<Entity> section) {
            if (section instanceof CollidableSection s) {
                int collidables = s.equivium$collidables();
                if (check) verifyCounter(section, collidables);
                // The negative control only applies in CHECK, which returns the vanilla list: in ACTIVE it would change the game.
                if (collidables == 0 || check && negativeControl) {
                    skipped++;
                    return AbortableIterationConsumer.Continuation.CONTINUE;
                }
            } else {
                FIX.recordFailure(new IllegalStateException("the section carries no counter: the EntitySection mixin was not applied"));
            }
            traversed++;
            return section.getEntities(box, perEntity);
        }

        private void verifyCounter(EntitySection<Entity> section, int counter) {
            if (counterMismatch != null) return;
            long counted = section.getEntities().filter(EntityCollisions::canBeCollided).count();
            if (counted != counter) counterMismatch = "section counter " + counter + ", counted " + counted + " of " + section.size();
        }
    }
}
