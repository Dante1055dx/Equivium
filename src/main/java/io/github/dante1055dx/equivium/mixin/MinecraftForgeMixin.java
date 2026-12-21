package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.eventbus.DirectDispatch;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.BusBuilder;
import net.minecraftforge.eventbus.api.IEventBus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * event_bus_direct_dispatch ({@link DirectDispatch}): {@code MinecraftForge.<clinit>} builds {@code EVENT_BUS} with
 * {@code BusBuilder.builder().startShutdown().useModLauncher().build()} (Forge 47.4.26, javap); here the final {@code build()} builds an
 * EquiviumEventBus from the same builder. Forge and eventbus are not obfuscated: no refmap.
 */
@Mixin(value = MinecraftForge.class, remap = false)
public abstract class MinecraftForgeMixin {
    @Redirect(method = "<clinit>", remap = false,
            at = @At(value = "INVOKE", target = "Lnet/minecraftforge/eventbus/api/BusBuilder;build()Lnet/minecraftforge/eventbus/api/IEventBus;"))
    private static IEventBus equivium$buildBus(BusBuilder builder) {
        return DirectDispatch.build(builder);
    }
}
