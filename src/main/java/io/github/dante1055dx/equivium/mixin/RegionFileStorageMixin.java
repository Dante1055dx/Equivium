package io.github.dante1055dx.equivium.mixin;

import io.github.dante1055dx.equivium.fixes.NoEmptyRegionFiles;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.nbt.StreamTagVisitor;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.chunk.storage.RegionFileStorage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;

/** no_empty_region_files ({@link NoEmptyRegionFiles}): reading structures from a region that has no file does not create the file. */
@Mixin(RegionFileStorage.class)
public abstract class RegionFileStorageMixin {
    @Shadow
    @Final
    private Long2ObjectLinkedOpenHashMap<RegionFile> regionCache;
    @Shadow
    @Final
    private Path folder;
    @Unique
    private final NoEmptyRegionFiles.MissingRegions equivium$missingRegions = new NoEmptyRegionFiles.MissingRegions();
    /** CHECK: the read in progress was decided as "no data" and has to be inspected on return. Only touched by the IOWorker thread of this storage. */
    @Unique
    private boolean equivium$inspectOnReturn;

    @Inject(method = "scanChunk", at = @At("HEAD"), cancellable = true)
    private void equivium$beforeRead(ChunkPos pos, StreamTagVisitor visitor, CallbackInfo ci) {
        int rx = pos.getRegionX(), rz = pos.getRegionZ();
        long region = ChunkPos.asLong(rx, rz);
        NoEmptyRegionFiles.Decision decision = NoEmptyRegionFiles.decide(equivium$missingRegions, region, regionCache.containsKey(region), folder, rx, rz);
        equivium$inspectOnReturn = decision == NoEmptyRegionFiles.Decision.CHECK_ON_RETURN;
        if (decision == NoEmptyRegionFiles.Decision.SKIP) ci.cancel();
    }

    @Inject(method = "scanChunk", at = @At("RETURN"))
    private void equivium$afterRead(ChunkPos pos, StreamTagVisitor visitor, CallbackInfo ci) {
        if (!equivium$inspectOnReturn) return;
        equivium$inspectOnReturn = false;
        int rx = pos.getRegionX(), rz = pos.getRegionZ();
        RegionFile file = regionCache.get(ChunkPos.asLong(rx, rz));
        NoEmptyRegionFiles.onReturn(file != null && file.hasChunk(pos), rx, rz, pos.x, pos.z);
    }

    @Inject(method = "getRegionFile", at = @At("HEAD"))
    private void equivium$onOpen(ChunkPos pos, CallbackInfoReturnable<RegionFile> cir) {
        equivium$missingRegions.forget(ChunkPos.asLong(pos.getRegionX(), pos.getRegionZ()));
    }
}
