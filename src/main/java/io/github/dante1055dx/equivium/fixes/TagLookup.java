package io.github.dante1055dx.equivium.fixes;

import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * "Does this block (fluid, item, entity type...) have this tag?": the most repeated question in the game and in mods (5.3% of the server thread in a
 * firefight). Vanilla looks the tag up in a {@code Set}: it computes the hash of a {@code record} every time and, if it runs into
 * another tag, compares their texts. Here each tag has a number (two equal tags, the same number) and each holder has a table with the numbers of its tags.
 * <p>
 * The table remembers which {@code Set} it came from and is only valid for that same object: when tags are reloaded, or if another mod changes them,
 * vanilla installs another {@code Set} (they are immutable) and the table rebuilds itself. There is nothing to invalidate.
 */
public final class TagLookup {
    private static final Fix FIX = Fixes.DIRECT_TAG_LOOKUP;
    /** If someone keeps creating tags without limit, those beyond this go through vanilla. Only the tests change it. */
    static int max = 1 << 18;
    private static final Map<Object, Integer> NUMBERS = new ConcurrentHashMap<>();
    private static final AtomicInteger LAST = new AtomicInteger();

    /** {@code TagKey}, with room for its number; 0: not requested yet. */
    public interface IndexedTag {
        int equivium$index();

        void equivium$index(int index);
    }

    /** {@code Holder.Reference}, with room for its table. */
    public interface TagHolder {
        TagTable equivium$tagTable();

        void equivium$tagTable(TagTable table);
    }

    /** Immutable: threads may coincide and, at worst, build it twice. */
    public static final class TagTable {
        private final Set<?> source;
        /** Power of two, at least half empty; 0: empty slot. null: some tag has no number. */
        private final int[] numbers;

        private TagTable(Set<?> source) {
            this.source = source;
            int[] table = new int[Integer.highestOneBit(Math.max(1, source.size())) << 2];
            for (Object tag : source) {
                int number = numberOf(tag);
                if (number == 0) {
                    table = null;
                    break;
                }
                int i = slot(number, table.length);
                while (table[i] != 0) i = i + 1 & table.length - 1;
                table[i] = number;
            }
            numbers = table;
        }
    }

    private TagLookup() {}

    private static int slot(int number, int length) { return number * 0x9E3779B9 >>> Integer.numberOfLeadingZeros(length - 1); }

    private static int numberOf(Object tag) {
        IndexedTag indexed = (IndexedTag) tag;
        int number = indexed.equivium$index();
        if (number != 0) return number;
        Integer assigned = NUMBERS.get(tag);
        if (assigned == null) {
            if (NUMBERS.size() >= max) return 0;
            assigned = NUMBERS.computeIfAbsent(tag, k -> LAST.incrementAndGet());
        }
        indexed.equivium$index(assigned);
        return assigned;
    }

    /** Instead of {@code own.contains(tag)} in {@code Holder.Reference.is(TagKey)}. */
    public static boolean has(Set<?> own, Object tag, Object holder) {
        Mode mode = FIX.mode();
        if (mode == Mode.ON) {
            int result = lookup(own, tag, (TagHolder) holder);
            return result < 0 ? own.contains(tag) : result != 0;
        }
        boolean vanillaAnswer = own.contains(tag);
        if (mode == Mode.CHECK) {
            int result = lookup(own, tag, (TagHolder) holder);
            FIX.comparisons.increment();
            if (result >= 0 && (result != 0) != (vanillaAnswer ^ FIX.control())) FIX.mismatch(holder + " and " + tag + ": vanilla says " + vanillaAnswer);
        }
        return vanillaAnswer;
    }

    /** 1 if it has it, 0 if not, -1 if vanilla has to answer (a null tag, which throws, or a tag without a number). */
    private static int lookup(Set<?> own, Object tag, TagHolder holder) {
        if (tag == null) return -1;
        TagTable table = holder.equivium$tagTable();
        if (table == null || table.source != own) holder.equivium$tagTable(table = new TagTable(own));
        int[] values = table.numbers;
        int number = numberOf(tag);
        if (values == null || number == 0) return -1;
        for (int i = slot(number, values.length); ; i = i + 1 & values.length - 1) {
            int value = values[i];
            if (value == number) return 1;
            if (value == 0) return 0;
        }
    }
}
