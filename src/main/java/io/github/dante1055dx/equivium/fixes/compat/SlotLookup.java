package io.github.dante1055dx.equivium.fixes.compat;

import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import net.minecraft.core.NonNullList;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Item Blacklist 1.1.5: in every {@code AbstractContainerMenu.broadcastChanges} (every tick per player on the server, and thousands of times when JEI builds
 * its anvil and grindstone recipes) it looks at slot {@code i} with {@code getItems().get(i)}. {@code getItems()} builds a new list with all the slots, so
 * a pass over 46 slots reads 2116. In the base menu, {@code getItems().get(i)} is exactly {@code slots.get(i).getItem()}: here only that one is read.
 * <p>
 * No cache and no state: each query reads the slot at that moment, just like the original. A mutation in the middle of a pass, a pass inside another
 * pass, an exception or two players all see the same as with the original. The original is called if the menu class (or one between it and the base menu)
 * overrides {@code getItems()}: Sophisticated Core, for example, builds it in a different order. {@code ModPatches.itemBlacklistSlots} only changes the code
 * if the base menu's {@code getItems()} is vanilla's after all the mixins.
 * <p>
 * The only difference: the original called {@code getItem()} on all the slots for each one; here, only on the slot that was asked for. If the
 * {@code getItem()} of some slot has side effects when read, it would show in how many times they run. Of the 406 slot types in the test modpack (306 mods),
 * the 9 that override it read or compute without changing anything (2026-12-20).
 */
public final class SlotLookup {
    private static final Fix FIX = Fixes.ITEMBLACKLIST_SLOT_LOOKUP;

    /**
     * Whether a menu's class, or any class between it and the base menu, has its own {@code getItems()}. If that cannot be determined, the answer is yes:
     * the original is used.
     */
    private static final ClassValue<Boolean> OVERRIDES_LIST = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> c) {
            try {
                return overrides(c, listMethodName());
            } catch (Throwable t) {
                FIX.recordFailure(t);
                return true;
            }
        }
    };

    /** The name of {@code getItems()} in this environment; null until the first lookup. */
    private static volatile String cachedName;

    private SlotLookup() {}

    /**
     * What the original gets with {@code menu.getItems().get(i)}. If anything in this fix fails, it turns itself off (the failure is recorded) and the
     * original is used: it never shuts the game down (2026-12-20: a startup failure shut down the server).
     */
    public static Object slot(AbstractContainerMenu menu, int i) {
        Mode mode = FIX.mode();
        if (mode == Mode.OFF || OVERRIDES_LIST.get(menu.getClass())) {
            FIX.runs.increment();
            return menu.getItems().get(i);
        }
        if (mode == Mode.CHECK) {
            ItemStack original = menu.getItems().get(i);
            int n = menu.slots.size();
            ItemStack direct = menu.slots.get(FIX.control() ? (i + 1) % n : i).getItem();
            FIX.comparisons.increment();
            if (!same(original, direct)) FIX.mismatch("slot " + i + " of " + menu.getClass().getName() + ": " + original + " and direct " + direct);
            return original;
        }
        FIX.skips.increment();
        return menu.slots.get(i).getItem();
    }

    /** The same object or, if the slot makes a new one on every read, an equal one (item, count and data). */
    static boolean same(ItemStack a, ItemStack b) { return a == b || ItemStack.matches(a, b); }

    static boolean overrides(Class<?> c, String name) {
        for (Class<?> k = c; k != null && k != AbstractContainerMenu.class; k = k.getSuperclass()) {
            for (Method m : k.getDeclaredMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == 0 && !Modifier.isAbstract(m.getModifiers()) && !m.isBridge()) return true;
            }
        }
        return false;
    }

    private static String listMethodName() {
        String n = cachedName;
        if (n == null) cachedName = n = listName(AbstractContainerMenu.class);
        return n;
    }

    /**
     * {@code m_38927_} in the game and {@code getItems} in development, by exact name. Searching for "the no-argument method that returns a
     * {@code NonNullList}" does not work: other mods' accessors add other such methods to the menu (in the test modpack, {@code getLastSlots} and {@code getRemoteSlots}).
     */
    static String listName(Class<?> menu) {
        for (String n : new String[] {"m_38927_", "getItems"}) {
            try {
                Method m = menu.getDeclaredMethod(n);
                if (m.getReturnType() == NonNullList.class && !Modifier.isStatic(m.getModifiers())) return n;
            } catch (NoSuchMethodException e) {
                // the other name
            }
        }
        throw new IllegalStateException(menu.getName() + " has neither m_38927_ nor getItems");
    }
}
