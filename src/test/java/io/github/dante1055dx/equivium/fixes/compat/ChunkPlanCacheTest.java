package io.github.dante1055dx.equivium.fixes.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class ChunkPlanCacheTest {
    static class Part {
        final int[] heights;

        Part(int... heights) { this.heights = heights; }
    }

    static class Building {
        final int floors;
        final Part[] parts;
        Object xmin = new Object();

        Building(int floors, Part... parts) {
            this.floors = floors;
            this.parts = parts;
        }
    }

    @Test
    void comparesWhatItDecidesAndNotWhatIsComputedLater() {
        assertNull(ChunkPlanCache.differs(new Building(3, new Part(1, 2)), new Building(3, new Part(1, 2))));
        assertNotNull(ChunkPlanCache.differs(new Building(3, new Part(1, 2)), new Building(4, new Part(1, 2))));
        assertNotNull(ChunkPlanCache.differs(new Building(3, new Part(1, 2)), new Building(3, new Part(1, 5))));
    }

    @Test
    void doesNotRememberOutsideACall() {
        ChunkPlanCache.Memory m = new ChunkPlanCache.Memory();
        m.answered(true, "x");
        assertNull(m.lookup(true));
    }
}
