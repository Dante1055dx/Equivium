package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.ThreadPriorities;
import net.minecraft.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ThreadFactory;

/**
 * thread_priorities ({@link ThreadPriorities}): wraps the thread factories of {@code Util} (Forge 47.4.4: {@code makeExecutor} for
 * {@code Worker-Main} and {@code makeIoExecutor} for {@code IO-Worker}). With priority 2000 it is applied after ModernFix's {@code UtilMixin}
 * (1000, the default), which wraps the same factory to set 4: Equivium's wrapper ends up on the outside and its priority is the last one set.
 */
@Mixin(value = Util.class, priority = 2000)
public abstract class UtilMixin {
    @ModifyArg(method = "makeExecutor", at = @At(value = "INVOKE", target = "Ljava/util/concurrent/ForkJoinPool;<init>(I"
            + "Ljava/util/concurrent/ForkJoinPool$ForkJoinWorkerThreadFactory;Ljava/lang/Thread$UncaughtExceptionHandler;Z)V"), index = 1)
    private static ForkJoinPool.ForkJoinWorkerThreadFactory equivium$wrapWorker(ForkJoinPool.ForkJoinWorkerThreadFactory factory) {
        return ThreadPriorities.wrap(factory);
    }

    @ModifyArg(method = "makeIoExecutor", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/Executors;newCachedThreadPool(Ljava/util/concurrent/ThreadFactory;)Ljava/util/concurrent/ExecutorService;"))
    private static ThreadFactory equivium$wrapIo(ThreadFactory factory) {
        return ThreadPriorities.wrap(factory);
    }
}
