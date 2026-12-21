package io.github.dante1055dx.equivium.fixes;

import net.minecraft.util.AbortableIterationConsumer.Continuation;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** entity_box_index against the vanilla list: same objects, same order, same exceptions, with random adds, removals, moves and mounting. */
class EntityStripIndexTest {
    @Test
    void gameBoxCannotBeModified() {
        assertEquals(true, EntityBoxIndex.immutable(AABB.class));
        assertFalse(EntityBoxIndex.immutable(Mob.class));
    }

    static class Mob implements EntityStripIndex.Indexed {
        final int id;
        AABB box;
        boolean mounted;
        EntityStripIndex<?> stripIndex;
        int slot;

        Mob(int id, AABB box) {
            this.id = id;
            this.box = box;
        }

        /** What getBoundingBox returns: when mounted, shrunk, as Superb Warfare does. */
        AABB request() { return mounted ? box.deflate(0.25) : box; }

        void move(AABB a) {
            box = a;
            if (stripIndex != null) stripIndex.update(this);
        }

        void mount(boolean yes) {
            mounted = yes;
            if (stripIndex != null) stripIndex.update(this);
        }

        @Override public EntityStripIndex<?> equivium$stripIndex() { return stripIndex; }
        @Override public int equivium$slot() { return slot; }
        @Override public void equivium$place(@Nullable EntityStripIndex<?> c, int s) { stripIndex = c; slot = s; }
        @Override public AABB equivium$cachedBox() { return mounted ? null : box; }
        @Override public boolean equals(Object o) { return o instanceof Mob b && b.id == id; }  // like Entity
        @Override public int hashCode() { return id; }
    }

    static final class Zombie extends Mob {
        Zombie(int id, AABB box) { super(id, box); }
    }

    private static EntityStripIndex<Mob> newIndex() { return new EntityStripIndex<>((b, q) -> b.request().intersects(q)); }

    private static AABB randomBox(Random r, double side) {
        double x = r.nextInt(41) / 2.0 - 12, y = r.nextInt(33) / 2.0, z = r.nextInt(41) / 2.0 - 12;  // in halves: many boxes that touch exactly at the edge
        switch (r.nextInt(60)) {
            case 0: return new AABB(x, y, z, x + side, y + side, z + side) { };  // AABB orders the corners in this constructor
            case 1: return new AABB(x, y, z, x, y + side, z);  // no thickness
            case 2: return new AABB(Double.NEGATIVE_INFINITY, y, z, Double.POSITIVE_INFINITY, y + side, z + side);
            case 3: return new AABB(Double.NaN, y, z, x + side, y + side, z + side);
            case 4: return new AABB(x, y, z, x + side, y + side, z + side).setMinX(x + 9);  // reversed
            case 5: return new AABB(x + 3e7, y, z, x + 3e7 + side, y + side, z + side);
            default:
        }
        return new AABB(x, y, z, x + side, y + side, z + side);
    }

    private static List<Mob> vanilla(List<Mob> list, Class<?> type, AABB q) {
        List<Mob> s = new ArrayList<>();
        for (Mob b : list) if (type.isInstance(b) && b.request().intersects(q)) s.add(b);
        return s;
    }

    private static List<Mob> viaIndex(EntityStripIndex<Mob> c, Class<?> type, AABB q) {
        List<Mob> s = new ArrayList<>();
        if (type == Mob.class) c.traverse(q, b -> { s.add(b); return Continuation.CONTINUE; });
        else c.traverse(type, b -> b, q, b -> { s.add(b); return Continuation.CONTINUE; });
        return s;
    }

    @Test
    void matchesVanillaOnRandomInput() {
        int found = 0, largest = 0;
        for (int seed = 0; seed < 60; seed++) {
            Random r = new Random(seed);
            List<Mob> list = new ArrayList<>();
            EntityStripIndex<Mob> c = newIndex();
            for (int step = 0; step < 600; step++) {
                int action = r.nextInt(10);
                if (action < (seed % 2 == 0 ? 3 : 4) || list.isEmpty()) {
                    Mob b = r.nextBoolean() ? new Zombie(step, randomBox(r, 1)) : new Mob(step, randomBox(r, 1));
                    b.mounted = r.nextInt(6) == 0;
                    list.add(b);
                    c.add(b);
                } else {
                    Mob b = list.get(r.nextInt(list.size()));
                    if (action < 5) {
                        list.remove(b);
                        c.remove(b);
                        assertNull(b.stripIndex);
                    } else if (action < 9) b.move(randomBox(r, r.nextInt(8) == 0 ? 20 : 1));
                    else b.mount(!b.mounted);
                }
                assertEquals(list.size(), c.count());
                largest = Math.max(largest, list.size());
                AABB q = randomBox(r, r.nextInt(4));
                for (Class<?> k : new Class<?>[] {Mob.class, Zombie.class}) {
                    List<Mob> v = vanilla(list, k, q);
                    found += v.size();
                    assertNull(EntityCollisions.compareByIdentity(v, viaIndex(c, k, q)));
                }
            }
        }
        assertFalse(found < 10_000, "the test hardly finds anyone: " + found);
        assertFalse(largest < 130, "sections of more than two blocks of 64 are needed: " + largest);
    }

    @Test
    void controlUnnotifiedMoveIsDetected() {
        Mob a = new Mob(1, new AABB(0, 0, 0, 1, 1, 1));
        EntityStripIndex<Mob> c = newIndex();
        c.add(a);
        a.box = a.box.move(5, 0, 0);
        AABB q = new AABB(5, 0, 0, 6, 1, 1);
        assertNotNull(EntityCollisions.compareByIdentity(vanilla(List.of(a), Mob.class, q), viaIndex(c, Mob.class, q)));
        a.move(a.box);
        assertNull(EntityCollisions.compareByIdentity(vanilla(List.of(a), Mob.class, q), viaIndex(c, Mob.class, q)));
    }

    @Test
    void memberInTwoSectionsIsSeenInBoth() {
        Mob a = new Mob(1, new AABB(0, 0, 0, 1, 1, 1));
        EntityStripIndex<Mob> first = newIndex(), second = newIndex();
        first.add(a);
        second.add(a);
        a.move(a.box.move(5, 0, 0));
        AABB q = new AABB(5, 0, 0, 6, 1, 1);
        assertEquals(List.of(a), viaIndex(first, Mob.class, q));
        assertEquals(List.of(a), viaIndex(second, Mob.class, q));
        first.remove(a);
        a.move(a.box.move(5, 0, 0));
        assertEquals(List.of(a), viaIndex(second, Mob.class, q.move(5, 0, 0)));
    }

    /** What each path does if the receiver of the entities changes the section: who is seen and whether the exception is thrown. */
    private static String withChange(boolean vanilla, Class<?> type, int when, Consumer<Runnable[]> change) {
        AABB q = new AABB(0, 0, 0, 1, 1, 1);
        List<Mob> all = new ArrayList<>(), zombies = new ArrayList<>();
        EntityStripIndex<Mob> c = newIndex();
        for (int i = 0; i < 6; i++) {
            Mob b = i % 2 == 0 ? new Zombie(i, q) : new Mob(i, q);
            all.add(b);
            c.add(b);
            if (i % 2 == 0) zombies.add(b);
        }
        Mob z = all.get(0), o = all.get(1), nz = new Zombie(90, q), no = new Mob(91, q);
        Runnable[] actions = {
                () -> { all.remove(z); zombies.remove(z); c.remove(z); }, () -> { all.remove(o); c.remove(o); },
                () -> { all.add(nz); zombies.add(nz); c.add(nz); }, () -> { all.add(no); c.add(no); }};
        StringBuilder seen = new StringBuilder();
        int[] n = {0};
        Consumer<Mob> receive = b -> {
            seen.append(b.id).append(' ');
            if (++n[0] == when) change.accept(actions);
        };
        try {
            if (vanilla) for (Mob b : type == Mob.class ? all : zombies) receive.accept(b);
            else if (type == Mob.class) c.traverse(q, b -> { receive.accept(b); return Continuation.CONTINUE; });
            else c.traverse(type, b -> b, q, b -> { receive.accept(b); return Continuation.CONTINUE; });
        } catch (ConcurrentModificationException e) {
            seen.append("CME");
        }
        return seen.toString();
    }

    @Test
    void changingSectionMidTraversalBehavesLikeVanilla() {
        for (Class<?> type : new Class<?>[] {Mob.class, Zombie.class}) {
            for (int action = 0; action < 4; action++) {
                for (int when = 1; when <= 6; when++) {
                    int k = action;
                    assertEquals(withChange(true, type, when, h -> h[k].run()), withChange(false, type, when, h -> h[k].run()),
                            type.getSimpleName() + " change " + action + " at " + when);
                }
            }
        }
    }
}
