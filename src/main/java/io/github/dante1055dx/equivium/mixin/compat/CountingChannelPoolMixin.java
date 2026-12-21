package io.github.dante1055dx.equivium.mixin.compat;

import com.mojang.blaze3d.audio.Channel;
import io.github.dante1055dx.equivium.fixes.compat.SoundChannels;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Set;

/** sound_start_no_wait ({@link SoundChannels}): how many channels the pool has in use. */
@Mixin(targets = "com.mojang.blaze3d.audio.Library$CountingChannelPool")
public abstract class CountingChannelPoolMixin implements SoundChannels.ChannelPool {
    @Shadow
    @Final
    private int limit;
    @Shadow
    @Final
    private Set<Channel> activeChannels;

    @Override
    public int equivium$busy() { return this.activeChannels.size(); }

    @Override
    public int equivium$total() { return this.limit; }
}
