package io.github.dante1055dx.equivium.mixin.compat;

import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.Mixin;

/**
 * itemblacklist_slot_lookup ({@link io.github.dante1055dx.equivium.fixes.compat.SlotLookup}): adds nothing. It only makes the plugin see the final menu class, with
 * Item Blacklist's code already inside, and call {@code ModPatches.itemBlacklistSlots}.
 */
@Mixin(AbstractContainerMenu.class)
public abstract class AbstractContainerMenuMixin {}
