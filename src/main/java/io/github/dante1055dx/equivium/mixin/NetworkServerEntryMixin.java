package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * lan_double_click_fix (correction): {@code NetworkServerEntry.mouseClicked} returns false also when it has just joined the game (the one for a saved
 * server returns true). {@code ContainerEventHandler.mouseClicked} then keeps iterating over the children of the screen that was just closed, and if
 * something changed that list in the meantime, it throws ConcurrentModificationException. FancyMenu 3.11.0 changes it: {@code ScreenCustomizationLayer.onCloseScreen}
 * removes its elements from the screen being closed (TESTED 2026-12-19). With a single click nothing changes: it keeps returning false.
 */
@Mixin(ServerSelectionList.NetworkServerEntry.class)
public abstract class NetworkServerEntryMixin {
    @Shadow @Final private JoinMultiplayerScreen screen;

    @Inject(method = "mouseClicked", at = @At("RETURN"), cancellable = true)
    private void equivium$onJoined(double x, double y, int button, CallbackInfoReturnable<Boolean> cir) {
        if (Fixes.LAN_DOUBLE_CLICK_FIX.mode() == Mode.OFF) return;
        Fixes.LAN_DOUBLE_CLICK_FIX.runs.increment();
        if (Minecraft.getInstance().screen == screen) return;
        Fixes.LAN_DOUBLE_CLICK_FIX.skips.increment();
        cir.setReturnValue(true);
    }
}
