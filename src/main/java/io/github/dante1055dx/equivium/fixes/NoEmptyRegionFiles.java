package io.github.dante1055dx.equivium.fixes;

import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;

/**
 * no_empty_region_files: {@code RegionFileStorage.scanChunk} (Forge 47.4.4) reads only a few fields of a saved chunk. It is used by the structure
 * search ({@code StructureCheck.tryLoadFromStorage}, once per candidate, with the server thread waiting on {@code join}) and by the old-terrain
 * blending check ({@code IOWorker.isOldChunkAround}, all 1024 chunks of each region). Vanilla ALWAYS opens the region file: if it does not exist,
 * it creates it empty, reads an empty header, finds nothing and leaves it open among its 256 open files (when it evicts it, it closes it with
 * {@code force}, which waits for the disk). In a 2026-12-05 session, /locate and maps left 416 empty files out of 450.
 * <p>
 * Now: if the region is not open and its file does not exist or has 0 bytes, there is nothing to read (a 0-byte file gives vanilla a header of
 * zeros: no chunk) and the read is skipped: the reader receives nothing, exactly as in vanilla, and the file is not created. Each storage
 * remembers the last {@link #REMEMBERED} regions without data so it does not ask the disk for every candidate; a region stops counting as soon
 * as vanilla is about to open its file ({@code getRegionFile}, the only path through which the storage creates or writes a file). Whatever has
 * not been written yet is served by {@code IOWorker} before reaching this point ({@code pendingWrites}), as always.
 * <p>
 * CHECK mode: vanilla reads as usual and, if the decision was "no data", on return it checks that its region does not have that chunk
 * ({@code RegionFile.hasChunk}). Negative control: in CHECK mode and with
 * {@code -Dequivium.control.no_empty_region_files=true}, ALL reads are treated as "no data" and CHECK mode must count one mismatch for every saved
 * chunk that is read (a reopened world). In ON mode it does nothing. No game classes: the mixin passes it numbers and the folder.
 */
public final class NoEmptyRegionFiles {
    private static final Fix FIX = Fixes.NO_EMPTY_REGION_FILES;
    /** The regions without data that each storage remembers: as many as the open files vanilla keeps ({@code RegionFileStorage}, 256). */
    public static final int REMEMBERED = 256;
    private static final LongAdder LOOKUPS = new LongAdder(), EMPTY_FILES = new LongAdder();
    private static volatile boolean negativeControl = SystemProperties.flag("control.no_empty_region_files");

    static {
        FIX.extra = NoEmptyRegionFiles::extra;
    }

    /** What the mixin does with a read. */
    public enum Decision {
        /** Vanilla reads, nothing more. */
        VANILLA,
        /** No data: skip it. */
        SKIP,
        /** CHECK mode: vanilla reads and on return it is checked that there was no data ({@link #onReturn}). */
        CHECK_ON_RETURN
    }

    /** The regions without data of one storage, most recent first. Only used by the thread of its IOWorker, like vanilla's file cache. */
    public static final class MissingRegions {
        private final LongLinkedOpenHashSet regions = new LongLinkedOpenHashSet();

        public boolean contains(long region) { return regions.contains(region); }

        void add(long region) {
            if (regions.addAndMoveToFirst(region) && regions.size() > REMEMBERED) regions.removeLastLong();
        }

        /** Vanilla is about to open (and, if missing, create) this region's file: it stops counting as without data. */
        public void forget(long region) { regions.remove(region); }

        public int size() { return regions.size(); }
    }

    private NoEmptyRegionFiles() {}

    /** Once per tick (Equivium): the mode and the negative control. */
    public static void reread() {
        FIX.reread();
        negativeControl = SystemProperties.flag("control.no_empty_region_files");
    }

    /** Tests only. */
    static void setControlForTests(boolean enabled) { negativeControl = enabled; }

    /**
     * At the start of {@code scanChunk}. {@code open}: the region is among vanilla's open files (then vanilla reads: its file may have data
     * that is not on disk yet).
     */
    public static Decision decide(MissingRegions remembered, long region, boolean open, Path folder, int regionX, int regionZ) {
        Mode mode = FIX.mode();
        if (mode == Mode.OFF) return Decision.VANILLA;
        FIX.runs.increment();
        boolean nothing = !open && (remembered.contains(region) || noData(folder.resolve(file(regionX, regionZ))));
        if (nothing) remembered.add(region);
        if (mode == Mode.CHECK) return nothing || negativeControl ? Decision.CHECK_ON_RETURN : Decision.VANILLA;
        if (!nothing) return Decision.VANILLA;
        FIX.skips.increment();
        return Decision.SKIP;
    }

    /** CHECK mode, on return from vanilla's read of a "no data" decision: {@code hadChunk}, whether vanilla's region had that chunk. */
    public static void onReturn(boolean hadChunk, int regionX, int regionZ, int chunkX, int chunkZ) {
        FIX.comparisons.increment();
        String description = describeMismatch(hadChunk, regionX, regionZ, chunkX, chunkZ);
        if (description != null) FIX.mismatch(description);
    }

    /** null if there was no data (the decision was right); otherwise, what went wrong. No paths: only the file name and the chunk. */
    static String describeMismatch(boolean hadChunk, int regionX, int regionZ, int chunkX, int chunkZ) {
        return hadChunk ? "treated " + file(regionX, regionZ) + " as empty but vanilla read the chunk (" + chunkX + ", " + chunkZ + ")" : null;
    }

    /** The name vanilla gives it ({@code RegionFileStorage.getRegionFile}). */
    static String file(int regionX, int regionZ) { return "r." + regionX + "." + regionZ + ".mca"; }

    /** true if the file does not exist or has 0 bytes; on any other doubt (permissions, disk error), false: vanilla reads. */
    static boolean noData(Path file) {
        LOOKUPS.increment();
        try {
            if (Files.readAttributes(file, BasicFileAttributes.class).size() != 0) return false;
            EMPTY_FILES.increment();
            return true;
        } catch (NoSuchFileException e) {
            return true;
        } catch (IOException | SecurityException e) {
            return false;
        }
    }

    private static Map<String, Object> extra() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("disk_lookups", LOOKUPS.sum());
        m.put("zero_byte_files", EMPTY_FILES.sum());
        if (negativeControl) m.put("negative_control", true);
        return m;
    }
}
