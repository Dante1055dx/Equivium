package io.github.dante1055dx.equivium.fixes.compat;

import io.github.dante1055dx.equivium.fixes.Fixes;

/**
 * Create 6.0.8 and Ponder 1.0.91: when the game starts, Create and its add-ons are loaded at the same time on several threads and register their textures
 * in two tables that cannot cope with it ({@code StitchedSprite.ALL} and {@code CTSpriteShifter.ENTRY_CACHE}): sometimes the game fails to start
 * ("Mod loading error": ConcurrentModificationException while loading Create Deco, 2026-12-16) and sometimes a texture can be lost.
 * Here those tables are touched by one thread at a time. What gets registered is the same. This is a correction: it is also applied in CHECK. There is a
 * single lock and no mod class is loaded inside it.
 */
public final class CreateTextureRaces {
    /** The lock for both tables. */
    public static final Object LOCK = new Object();

    private CreateTextureRaces() {}

    public static void count() { Fixes.CREATE_TEXTURE_RACE_FIX.runs.increment(); }
}
