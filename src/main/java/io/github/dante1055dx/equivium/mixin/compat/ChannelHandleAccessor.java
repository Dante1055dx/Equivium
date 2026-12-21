package io.github.dante1055dx.equivium.mixin.compat;

import com.mojang.blaze3d.audio.Channel;
import net.minecraft.client.sounds.ChannelAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

import javax.annotation.Nullable;

/** The channel of a sound and whether it has finished, for sound_start_no_wait. */
@Mixin(ChannelAccess.ChannelHandle.class)
public interface ChannelHandleAccessor {
    @Invoker("<init>")
    static ChannelAccess.ChannelHandle equivium$create(ChannelAccess owner, @Nullable Channel channel) { throw new AssertionError(); }

    @Accessor("channel")
    void equivium$setChannel(Channel channel);

    @Accessor("stopped")
    void equivium$setStopped(boolean stopped);
}
