package io.github.dante1055dx.equivium.fixes;

import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.util.AbortableIterationConsumer.Continuation;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.ConcurrentModificationException;
import java.util.function.BiPredicate;
import java.util.function.Function;

/**
 * The entities of a section, in the same order as the vanilla list, with a strip index. See {@link EntityBoxIndex}.
 * <p>
 * The world is split into strips of {@value #STRIP_WIDTH} blocks in X and in Z, numbered 0 to 7 and wrapping around (16 blocks, the side of a section). For each strip there is a
 * row of bits: bit i says whether the box of member i touches it. A search ORs together the rows of its strips in X, intersects them with those in Z, and only the
 * members that may touch it remain: it discards 64 at a time. The bits come out from lowest to highest, which is the order of the vanilla list: nothing needs sorting. Repeating
 * strips or a box sticking out can only produce extra candidates, never missing ones: each candidate gets the exact comparison afterwards.
 * <p>
 * A "live" member is one that cannot be cached: it is in every strip and its box is asked for every time, like vanilla. If someone changes the section in
 * the middle of a traversal the same thing happens as with the vanilla list: {@link ConcurrentModificationException} only if the list being traversed changed.
 */
public final class EntityStripIndex<E> {
    /** What each member remembers: which section it is in and at which slot. Implemented by the {@code Entity} mixin. */
    public interface Indexed {
        @Nullable EntityStripIndex<?> equivium$stripIndex();

        int equivium$slot();

        void equivium$place(@Nullable EntityStripIndex<?> index, int slot);

        /** The box that {@code getBoundingBox} would return, or null if it has to be asked for every time. */
        @Nullable AABB equivium$cachedBox();
    }

    private static final int BOX_VALUES = 6, RECENT = 16;
    /** Blocks per strip; strips per axis; rows (those of X and those of Z); all the strips. */
    private static final int STRIP_WIDTH = 2, PER_AXIS = 8, ROWS = 2 * PER_AXIS, ALL_STRIPS = 0xFFFF;

    private final BiPredicate<E, AABB> touches;
    private Object[] members = new Object[8];
    private double[] boxes = new double[8 * BOX_VALUES];
    /** The strips each member touches: X in the low 8 bits and Z in the next 8. */
    private int[] strips = new int[8];
    /** The rows of bits, in blocks of 64 members: {@code bits[(i >> 6) * ROWS + row]}, bit {@code i & 63}. */
    private long[] bits = new long[ROWS];
    private int n, changes;
    /** The last ones to enter (slot −1) or leave (the slot they had): to tell whether a change affects the list of a class. */
    private final Object[] recent = new Object[RECENT];
    private final int[] slots = new int[RECENT];

    /** @param touches the vanilla filter for a single member: {@code e.getBoundingBox().intersects(box)} */
    public EntityStripIndex(BiPredicate<E, AABB> touches) { this.touches = touches; }

    public int count() { return n; }

    @SuppressWarnings("unchecked")
    private E at(int i) { return (E) members[i]; }

    /** Like {@code ArrayList.add}: at the end. */
    public void add(E e) {
        if (n == members.length) {
            members = Arrays.copyOf(members, n * 2);
            boxes = Arrays.copyOf(boxes, n * 2 * BOX_VALUES);
            strips = Arrays.copyOf(strips, n * 2);
        }
        int i = n++;
        if (i >> 6 == bits.length / ROWS) bits = Arrays.copyOf(bits, bits.length * 2);
        strips[i] = 0;
        members[i] = e;
        record(e, -1);
        Indexed m = (Indexed) e;
        if (m.equivium$stripIndex() == null) {
            m.equivium$place(this, i);
            measure(i, m.equivium$cachedBox());
        } else {
            measure(i, null);  // already in another section, which is the one told about its changes: live here
        }
    }

    /** Like {@code ArrayList.remove(Object)}: the first one that is equal ({@code Entity.equals} compares the id), and those behind it move up. */
    public void remove(Object o) {
        int i = 0;
        while (i < n && !o.equals(members[i])) i++;
        if (i == n) return;
        Indexed m = (Indexed) members[i];
        if (m.equivium$stripIndex() == this) m.equivium$place(null, 0);
        record(m, i);
        removeBit(i);
        int behind = --n - i;
        System.arraycopy(strips, i + 1, strips, i, behind);
        System.arraycopy(members, i + 1, members, i, behind);
        System.arraycopy(boxes, (i + 1) * BOX_VALUES, boxes, i * BOX_VALUES, behind * BOX_VALUES);
        members[n] = null;
        for (; i < n; i++) {
            Indexed s = (Indexed) members[i];
            if (s.equivium$stripIndex() == this) s.equivium$place(this, i);
        }
    }

    private void record(Object o, int slot) {
        int k = Math.floorMod(changes++, RECENT);
        recent[k] = o;
        slots[k] = slot;
    }

    /** The box of this member changed, or it can no longer be cached. */
    public void update(Indexed m) { measure(m.equivium$slot(), m.equivium$cachedBox()); }

    private void measure(int i, @Nullable AABB a) {
        int k = i * BOX_VALUES;
        double[] c = boxes;
        if (a == null) {
            c[k] = Double.NaN;
            setStrips(i, ALL_STRIPS);
            return;
        }
        c[k] = a.minX;
        c[k + 1] = a.minY;
        c[k + 2] = a.minZ;
        c[k + 3] = a.maxX;
        c[k + 4] = a.maxY;
        c[k + 5] = a.maxZ;
        setStrips(i, stripsOf(a));
    }

    private static int stripsOf(AABB a) { return axisStrips(a.minX, a.maxX) | axisStrips(a.minZ, a.maxZ) << PER_AXIS; }

    /** The bits of the strips that [from, to] touches, both ends included. All of them if it is very long, reversed or not numbers. */
    private static int axisStrips(double from, double to) {
        if (!(from <= to)) return 0xFF;
        long a = (long) Math.floor(from / STRIP_WIDTH), length = (long) Math.floor(to / STRIP_WIDTH) - a;
        if (length < 0 || length >= PER_AXIS - 1) return 0xFF;
        int f = (2 << (int) length) - 1 << (int) (a & PER_AXIS - 1);
        return (f | f >> PER_AXIS) & 0xFF;
    }

    private void setStrips(int i, int newStrips) {
        int changed = strips[i] ^ newStrips;
        if (changed == 0) return;  // almost always: it moved within the same strips
        strips[i] = newStrips;
        int base = (i >> 6) * ROWS;
        for (; changed != 0; changed &= changed - 1) bits[base + Integer.numberOfTrailingZeros(changed)] ^= 1L << i;
    }

    /** Removes column i from all the rows: those behind it move up one slot, as in the list. Before subtracting from n. */
    private void removeBit(int i) {
        int block = i >> 6, last = n - 1 >> 6;
        long below = (1L << i) - 1;
        for (int f = 0; f < ROWS; f++) {
            long v = bits[block * ROWS + f];
            bits[block * ROWS + f] = v & below | v >>> 1 & ~below;
            for (int b = block + 1; b <= last; b++) {
                long s = bits[b * ROWS + f];
                bits[(b - 1) * ROWS + f] |= s << 63;
                bits[b * ROWS + f] = s >>> 1;
            }
        }
    }

    /** The first member from i on that a search over those strips may touch, or n. Reads the current bits: it sees the moves made in the middle of the traversal. */
    private int next(int i, int q) {
        long[] b = bits;
        long fromMask = -1L << i;
        for (int base = (i >> 6) * ROWS; i < n; base += ROWS, fromMask = -1L) {
            long x = 0, z = 0;
            for (int f = q & 0xFF; f != 0; f &= f - 1) x |= b[base + Integer.numberOfTrailingZeros(f)];
            for (int f = q >> PER_AXIS; f != 0; f &= f - 1) z |= b[base + PER_AXIS + Integer.numberOfTrailingZeros(f)];
            long m = x & z & fromMask;
            if (m != 0) return base / ROWS * 64 + Long.numberOfTrailingZeros(m);
            i = (base / ROWS + 1) * 64;
        }
        return n;
    }

    /** The same as {@code e.getBoundingBox().intersects(q)}: strict comparisons, in the same direction. */
    private boolean overlaps(int i, AABB q) {
        double[] c = boxes;
        int k = i * BOX_VALUES;
        double x = c[k];
        if (x != x) return touches.test(at(i), q);
        return x < q.maxX && c[k + 3] > q.minX && c[k + 2] < q.maxZ && c[k + 5] > q.minZ && c[k + 1] < q.maxY && c[k + 4] > q.minY;
    }

    /** {@code EntitySection.getEntities(box, consumer)}. */
    public Continuation traverse(AABB q, AbortableIterationConsumer<? super E> consumer) {
        int startChanges = changes, queryStrips = stripsOf(q);
        for (int i = next(0, queryStrips); i < n; i = next(i + 1, queryStrips)) {
            if (!overlaps(i, q)) continue;
            if (consumer.accept(at(i)).shouldAbort()) return Continuation.ABORT;
            if (changes != startChanges) {  // the receiver added or removed someone: ArrayList ends silently if no slots are left, and otherwise throws
                if (i + 1 == n) return Continuation.CONTINUE;
                throw new ConcurrentModificationException();
            }
        }
        return Continuation.CONTINUE;
    }

    /**
     * {@code EntitySection.getEntities(type, box, consumer)}. Vanilla traverses the list of those that are of {@code clazz}, which is in the same order; here the box is
     * checked first, since it is the cheap one, and then the class and the type (the two queries change nothing).
     */
    public <U> Continuation traverse(Class<?> clazz, Function<? super E, ? extends U> typeMapper, AABB q, AbortableIterationConsumer<? super U> consumer) {
        int startChanges = changes, queryStrips = stripsOf(q);
        for (int i = next(0, queryStrips); i < n; i = next(i + 1, queryStrips)) {
            E e = at(i);
            U u = overlaps(i, q) && clazz.isInstance(e) ? typeMapper.apply(e) : null;
            if (u == null) continue;
            if (consumer.accept(u).shouldAbort()) return Continuation.ABORT;
            if (changes != startChanges) {  // the receiver added or removed someone (very rare)
                i = resume(clazz, i, startChanges);
                if (i == -1) return Continuation.CONTINUE;
                startChanges = changes;
            }
        }
        return Continuation.CONTINUE;
    }

    /**
     * After a change in the middle of a traversal over one class: where the last visited member ended up, or −1 if vanilla would end here. If only members of another
     * class changed, vanilla does not even notice. If the list of the class changed, {@code ArrayList} ends silently when what was visited is exactly what is left
     * ({@code cursor == size}) and otherwise throws the exception.
     */
    private int resume(Class<?> clazz, int slot, int from) {
        if (changes - from > RECENT) throw new ConcurrentModificationException();
        boolean listChanged = false;
        int visited = 0, remaining = 0;
        for (int c = from; c != changes; c++) {
            int k = Math.floorMod(c, RECENT);
            boolean own = clazz.isInstance(recent[k]);
            listChanged |= own;
            if (slots[k] >= 0 && slots[k] <= slot) {
                slot--;
                if (own) visited++;
            }
        }
        if (!listChanged) return slot;
        for (int i = 0; i < n; i++) {
            if (!clazz.isInstance(members[i])) continue;
            remaining++;
            if (i <= slot) visited++;
        }
        if (visited == remaining) return -1;
        throw new ConcurrentModificationException();
    }
}
