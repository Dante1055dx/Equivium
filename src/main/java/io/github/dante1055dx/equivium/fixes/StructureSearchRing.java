package io.github.dante1055dx.equivium.fixes;

/**
 * The cells of ring {@code r} of the structure search, in the order in which vanilla traverses them
 * ({@code ChunkGenerator.getNearestGeneratedStructure} for spread placement, Forge 47.4.4): {@code j} from −r to r and, within it, {@code k} from −r to
 * r, only those on the edge ({@code |j| == r} or {@code |k| == r}). Vanilla keeps the FIRST one in that order that has the structure: the order is
 * part of the result. No game classes.
 */
public final class StructureSearchRing {
    @FunctionalInterface
    public interface Cell {
        void cell(int j, int k);
    }

    private StructureSearchRing() {}

    public static void traverse(int r, Cell c) {
        for (int j = -r; j <= r; ++j) {
            boolean edgeJ = j == -r || j == r;
            for (int k = -r; k <= r; ++k) {
                if (edgeJ || k == -r || k == r) c.cell(j, k);
            }
        }
    }

    /** How many cells the ring has: 1 for the center and 8r for the others. */
    public static int cells(int r) { return r == 0 ? 1 : 8 * r; }
}
