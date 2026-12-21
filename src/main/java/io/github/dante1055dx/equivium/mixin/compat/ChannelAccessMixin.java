package io.github.dante1055dx.equivium.mixin.compat;

import com.mojang.blaze3d.audio.Channel;
import com.mojang.blaze3d.audio.Library;
import com.mojang.blaze3d.systems.RenderSystem;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import io.github.dante1055dx.equivium.fixes.compat.FullSoundChannels;
import io.github.dante1055dx.equivium.fixes.compat.SoundChannels;
import net.minecraft.client.sounds.ChannelAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** sound_start_no_wait ({@link SoundChannels}) and sound_full_channels_no_wait ({@link FullSoundChannels}). */
@Mixin(ChannelAccess.class)
public abstract class ChannelAccessMixin {
    @Shadow
    @Final
    private Set<ChannelAccess.ChannelHandle> channels;
    @Shadow
    @Final
    Library library;
    @Shadow
    @Final
    Executor executor;
    @Unique
    private SoundChannels.Reservation[] equivium$reservas = new SoundChannels.Reservation[2];
    @Unique
    private boolean equivium$apartado;
    @Unique
    private boolean equivium$sinCanal;

    @Inject(method = "createHandle", at = @At("HEAD"), cancellable = true)
    private void equivium$sinEsperar(Library.Pool pool, CallbackInfoReturnable<CompletableFuture<ChannelAccess.ChannelHandle>> cir) {
        if (!RenderSystem.isOnRenderThread()) return;
        boolean streaming = pool == Library.Pool.STREAMING;
        Mode mode = SoundChannels.mode();
        if (mode != Mode.OFF) {
            SoundChannels.used();
            boolean reserved = SoundChannels.reserve(this.library, this.equivium$reservas, streaming);
            SoundChannels.Reservation reservation = this.equivium$reservas[streaming ? 1 : 0];
            if (mode == Mode.CHECK) {
                if (reserved) SoundChannels.created(reservation, true);
                this.equivium$apartado = reserved;
            } else if (reserved) {
                this.equivium$apartar(pool, reservation, cir);
                return;
            }
        }
        // Here vanilla waits for the whole sound-thread queue.
        Mode fullMode = FullSoundChannels.mode();
        if (fullMode == Mode.OFF) return;
        FullSoundChannels.used();
        boolean noChannel = FullSoundChannels.surelyNoChannel(this.library, streaming);
        if (fullMode == Mode.CHECK) {
            this.equivium$sinCanal = noChannel;
            return;
        }
        if (!noChannel) return;
        FullSoundChannels.saved();
        cir.setReturnValue(CompletableFuture.completedFuture(null));
    }

    @Unique
    private void equivium$apartar(Library.Pool pool, SoundChannels.Reservation reservation, CallbackInfoReturnable<CompletableFuture<ChannelAccess.ChannelHandle>> cir) {
        ChannelAccess.ChannelHandle handle = ChannelHandleAccessor.equivium$create((ChannelAccess) (Object) this, null);
        ChannelHandleAccessor accessor = (ChannelHandleAccessor) handle;
        this.executor.execute(() -> {
            Channel channel = null;
            try {
                channel = this.library.acquireChannel(pool);
                if (channel != null) {
                    accessor.equivium$setChannel(channel);
                    this.channels.add(handle);
                } else accessor.equivium$setStopped(true);
            } finally {
                SoundChannels.created(reservation, channel != null);
            }
        });
        SoundChannels.saved();
        cir.setReturnValue(CompletableFuture.completedFuture(handle));
    }

    @Inject(method = "createHandle", at = @At("RETURN"))
    private void equivium$compare(Library.Pool pool, CallbackInfoReturnable<CompletableFuture<ChannelAccess.ChannelHandle>> cir) {
        if (!RenderSystem.isOnRenderThread()) return;
        boolean waiting = SoundChannels.mode() == Mode.CHECK, full = FullSoundChannels.mode() == Mode.CHECK;
        if (!waiting && !full) return;
        // Whoever asks waits right afterwards anyway.
        boolean gotChannel = cir.getReturnValue().join() != null;
        if (waiting) SoundChannels.compare(this.equivium$apartado, gotChannel);
        if (full) FullSoundChannels.compare(this.equivium$sinCanal, gotChannel);
        this.equivium$apartado = this.equivium$sinCanal = false;
    }

    /** sound_full_channels_no_wait: counts the tick task (the only one that releases channels) while it is queued or running. */
    @ModifyArg(method = "scheduleTick", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/Executor;execute(Ljava/lang/Runnable;)V"))
    private Runnable equivium$contarTick(Runnable task) { return FullSoundChannels.mode() == Mode.OFF ? task : FullSoundChannels.count(task); }

    /** Before clearing, vanilla throws away the pending tasks of the sound thread: the reserved channels will never be created. */
    @Inject(method = "clear", at = @At("HEAD"))
    private void equivium$olvidar(CallbackInfo ci) { this.equivium$reservas = new SoundChannels.Reservation[2]; }
}
