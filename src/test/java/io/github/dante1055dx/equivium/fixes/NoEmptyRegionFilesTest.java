package io.github.dante1055dx.equivium.fixes;

import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import io.github.dante1055dx.equivium.fixes.NoEmptyRegionFiles.Decision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * no_empty_region_files: the read is skipped only if the region is not open and its file does not exist or has 0 bytes; the memory of regions
 * without data is forgotten as soon as vanilla opens the file and never exceeds 256; CHECK mode lets vanilla read and its negative control is visible.
 */
class NoEmptyRegionFilesTest {
    private static final Fixes.Fix FIX = Fixes.NO_EMPTY_REGION_FILES;

    @TempDir
    Path directory;

    @BeforeEach
    void setUp() { FIX.resetForTests(); }

    @AfterEach
    void tearDown() {
        FIX.setModeForTests(Mode.ON);
        NoEmptyRegionFiles.setControlForTests(false);
        FIX.resetForTests();
    }

    private static long region(int x, int z) { return (long) x & 0xFFFFFFFFL | ((long) z & 0xFFFFFFFFL) << 32; }

    private Path regionFile(int x, int z) { return directory.resolve(NoEmptyRegionFiles.file(x, z)); }

    @Test
    void nameIsVanillasName() {
        assertEquals("r.0.0.mca", NoEmptyRegionFiles.file(0, 0));
        assertEquals("r.-1.3.mca", NoEmptyRegionFiles.file(-1, 3));
        assertEquals("r.-157.-94.mca", NoEmptyRegionFiles.file(-157, -94));
    }

    @Test
    void noDataOnlyIfMissingOrZeroBytes() throws IOException {
        assertTrue(NoEmptyRegionFiles.noData(regionFile(1, 1)));
        assertTrue(NoEmptyRegionFiles.noData(directory.resolve("no_existe").resolve("r.0.0.mca")));
        Files.createFile(regionFile(2, 2));
        assertTrue(NoEmptyRegionFiles.noData(regionFile(2, 2)));
        Files.write(regionFile(3, 3), new byte[8192]);
        assertFalse(NoEmptyRegionFiles.noData(regionFile(3, 3)));
        Files.write(regionFile(4, 4), new byte[1]);
        assertFalse(NoEmptyRegionFiles.noData(regionFile(4, 4)));
    }

    @Test
    void onSkipsOnlyWhatHasNoData() throws IOException {
        FIX.setModeForTests(Mode.ON);
        NoEmptyRegionFiles.MissingRegions regions = new NoEmptyRegionFiles.MissingRegions();
        Files.write(regionFile(0, 0), new byte[8192]);
        // no file: skipped and remembered
        assertEquals(Decision.SKIP, NoEmptyRegionFiles.decide(regions, region(5, -2), false, directory, 5, -2));
        assertTrue(regions.contains(region(5, -2)));
        // with data: vanilla reads and it is not remembered
        assertEquals(Decision.VANILLA, NoEmptyRegionFiles.decide(regions, region(0, 0), false, directory, 0, 0));
        assertFalse(regions.contains(region(0, 0)));
        // open: vanilla reads even if there is no file on disk (what is open may have data that was not written yet)
        assertEquals(Decision.VANILLA, NoEmptyRegionFiles.decide(regions, region(7, 7), true, directory, 7, 7));
        assertEquals(3, FIX.runs.sum());
        assertEquals(1, FIX.skips.sum());
    }

    @Test
    void memoryIsForgottenWhenVanillaOpensTheFile() throws IOException {
        FIX.setModeForTests(Mode.ON);
        NoEmptyRegionFiles.MissingRegions regions = new NoEmptyRegionFiles.MissingRegions();
        assertEquals(Decision.SKIP, NoEmptyRegionFiles.decide(regions, region(1, 2), false, directory, 1, 2));
        // vanilla writes a chunk in that region: getRegionFile forgets it and creates the file with data
        regions.forget(region(1, 2));
        Files.write(regionFile(1, 2), new byte[8192]);
        assertFalse(regions.contains(region(1, 2)));
        // open, or closed afterwards: vanilla reads it
        assertEquals(Decision.VANILLA, NoEmptyRegionFiles.decide(regions, region(1, 2), true, directory, 1, 2));
        assertEquals(Decision.VANILLA, NoEmptyRegionFiles.decide(regions, region(1, 2), false, directory, 1, 2));
    }

    @Test
    void memoryNeverExceeds256AndForgetsTheOldest() {
        FIX.setModeForTests(Mode.ON);
        NoEmptyRegionFiles.MissingRegions regions = new NoEmptyRegionFiles.MissingRegions();
        for (int i = 0; i < 300; i++) NoEmptyRegionFiles.decide(regions, region(i, 0), false, directory, i, 0);
        assertEquals(NoEmptyRegionFiles.REMEMBERED, regions.size());
        assertFalse(regions.contains(region(0, 0)));
        assertFalse(regions.contains(region(43, 0)));
        assertTrue(regions.contains(region(44, 0)));
        assertTrue(regions.contains(region(299, 0)));
    }

    @Test
    void offDoesNothing() {
        FIX.setModeForTests(Mode.OFF);
        NoEmptyRegionFiles.MissingRegions regions = new NoEmptyRegionFiles.MissingRegions();
        assertEquals(Decision.VANILLA, NoEmptyRegionFiles.decide(regions, region(9, 9), false, directory, 9, 9));
        assertEquals(0, regions.size());
        assertEquals(0, FIX.runs.sum());
    }

    @Test
    void checkModeLetsVanillaReadAndChecksOnReturn() throws IOException {
        FIX.setModeForTests(Mode.CHECK);
        NoEmptyRegionFiles.MissingRegions regions = new NoEmptyRegionFiles.MissingRegions();
        Files.write(regionFile(0, 0), new byte[8192]);
        assertEquals(Decision.CHECK_ON_RETURN, NoEmptyRegionFiles.decide(regions, region(3, 3), false, directory, 3, 3));
        assertEquals(Decision.VANILLA, NoEmptyRegionFiles.decide(regions, region(0, 0), false, directory, 0, 0));
        NoEmptyRegionFiles.onReturn(false, 3, 3, 96, 96);
        assertEquals(1, FIX.comparisons.sum());
        assertEquals(0, FIX.mismatches.sum());
        assertEquals(0, FIX.skips.sum());
        assertNull(NoEmptyRegionFiles.describeMismatch(false, 3, 3, 96, 96));
    }

    /**
     * Negative control: with the control, CHECK mode also treats the region with data as empty; on return vanilla had the chunk
     * and the mismatch is counted, with the file name and the chunk (no paths).
     */
    @Test
    void negativeControlMismatchIsVisible() throws IOException {
        FIX.setModeForTests(Mode.CHECK);
        NoEmptyRegionFiles.setControlForTests(true);
        NoEmptyRegionFiles.MissingRegions regions = new NoEmptyRegionFiles.MissingRegions();
        Files.write(regionFile(0, 0), new byte[8192]);
        assertEquals(Decision.CHECK_ON_RETURN, NoEmptyRegionFiles.decide(regions, region(0, 0), false, directory, 0, 0));
        assertFalse(regions.contains(region(0, 0)));
        NoEmptyRegionFiles.onReturn(true, 0, 0, 4, 5);
        assertEquals(1, FIX.mismatches.sum());
        String description = NoEmptyRegionFiles.describeMismatch(true, 0, 0, 4, 5);
        assertNotNull(description);
        assertTrue(description.contains("r.0.0.mca") && description.contains("(4, 5)"), description);
        assertFalse(description.contains(directory.toString()), description);
        // in ON mode the control does nothing
        FIX.setModeForTests(Mode.ON);
        assertEquals(Decision.VANILLA, NoEmptyRegionFiles.decide(regions, region(0, 0), false, directory, 0, 0));
    }
}
