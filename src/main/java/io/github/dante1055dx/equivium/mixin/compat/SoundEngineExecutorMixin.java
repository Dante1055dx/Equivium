package io.github.dante1055dx.equivium.mixin.compat;

import io.github.dante1055dx.equivium.fixes.compat.FullSoundChannels;
import net.minecraft.client.sounds.SoundEngineExecutor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sound_full_channels_no_wait ({@link FullSoundChannels}): {@code flush} waits for the sound thread to finish and throws away its queue; no tick task is left. */
@Mixin(SoundEngineExecutor.class)
public abstract class SoundEngineExecutorMixin {
    @Inject(method = "flush", at = @At("RETURN"))
    private void equivium$vaciada(CallbackInfo ci) { FullSoundChannels.drained(); }
}
