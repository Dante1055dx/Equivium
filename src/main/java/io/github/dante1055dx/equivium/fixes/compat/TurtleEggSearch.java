package io.github.dante1055dx.equivium.fixes.compat;

import io.github.dante1055dx.equivium.fixes.Fixes;
import io.github.dante1055dx.equivium.fixes.Fixes.Fix;
import io.github.dante1055dx.equivium.fixes.Fixes.Mode;
import io.github.dante1055dx.equivium.mixin.compat.MoveToBlockGoalAccessor;
import io.github.dante1055dx.equivium.mixin.compat.RemoveBlockGoalAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.ai.goal.MoveToBlockGoal;
import net.minecraft.world.entity.ai.goal.RemoveBlockGoal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * Vanilla: every zombie looks for turtle eggs by checking up to 15,000 blocks around it one by one (2026-12-16: 2% of the server thread).
 * Each 16×16×16 section carries the list of blocks it may contain: if none of the nearby sections has the one being searched for, the search cannot find
 * it and is skipped. If any of them has it, the search runs as it always did. Same wait counters and same randomness.
 */
public final class TurtleEggSearch {
    private static final Fix FIX = Fixes.TURTLE_EGG_SEARCH_SKIP;
    /** Does the class search and decide like vanilla? If either of the two methods is overridden, the search always runs. */
    private static final ClassValue<Boolean> LIKE_VANILLA = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> clazz) {
            return isVanilla(clazz, "m_25626_", "findNearestBlock", MoveToBlockGoal.class) && isVanilla(clazz, "m_6465_", "isValidTarget", RemoveBlockGoal.class);
        }
    };

    private TurtleEggSearch() {}

    private static boolean isVanilla(Class<?> clazz, String srg, String name, Class<?> owner) {
        for (Class<?> c = clazz; c != null; c = c.getSuperclass())
            for (var m : c.getDeclaredMethods()) if (m.getName().equals(srg) || m.getName().equals(name)) return c == owner;
        return false;
    }

    public static boolean search(RemoveBlockGoal goal) {
        MoveToBlockGoalAccessor b = (MoveToBlockGoalAccessor) goal;
        Mode mode = FIX.mode();
        if (mode == Mode.OFF || !LIKE_VANILLA.get(goal.getClass()) || b.equivium$verticalSearchStart() != 0) return b.equivium$findNearestBlock();
        FIX.runs.increment();
        RemoveBlockGoalAccessor q = (RemoveBlockGoalAccessor) goal;
        boolean possible = !FIX.control() && mayExist(q.equivium$removerMob().level(), q.equivium$removerMob().blockPosition(), q.equivium$blockToRemove(), b.equivium$searchRange(), b.equivium$verticalSearchRange());
        if (mode == Mode.CHECK) {
            boolean found = b.equivium$findNearestBlock();
            FIX.comparisons.increment();
            if (found && !possible) FIX.mismatch("the original found " + q.equivium$blockToRemove());
            return found;
        }
        if (possible) return b.equivium$findNearestBlock();
        FIX.skips.increment();
        return false;
    }

    /** The sections that touch the box vanilla iterates: ±(range − 1) on the sides and from −height − 1 to height − 1. Only chunks that are already loaded, like vanilla. */
    private static boolean mayExist(Level level, BlockPos p, Block block, int range, int height) {
        int r = range - 1, y0 = SectionPos.blockToSectionCoord(p.getY() - height - 1), y1 = SectionPos.blockToSectionCoord(p.getY() + height - 1);
        for (int cx = SectionPos.blockToSectionCoord(p.getX() - r); cx <= SectionPos.blockToSectionCoord(p.getX() + r); cx++)
            for (int cz = SectionPos.blockToSectionCoord(p.getZ() - r); cz <= SectionPos.blockToSectionCoord(p.getZ() + r); cz++) {
                ChunkAccess c = level.getChunk(cx, cz, ChunkStatus.FULL, false);
                if (c == null) continue;
                for (int y = Math.max(y0, c.getMinSection()); y <= y1 && y < c.getMaxSection(); y++) {
                    LevelChunkSection s = c.getSection(c.getSectionIndexFromSectionY(y));
                    if (!s.hasOnlyAir() && s.maybeHas(e -> e.is(block))) return true;
                }
            }
        return false;
    }
}
