# Notices

Equivium is an independent project. It is not an official Minecraft product and it is not approved by or associated with Mojang, Microsoft, Forge or the authors of any mod named here.

## License

Equivium is free software under the GNU Lesser General Public License, version 3 or (at your option) any later version. The text is in `LICENSE`, and the GNU General Public License it builds on is in `COPYING`.

## Minecraft

Minecraft is not included and is not covered by this license. A few methods have to repeat short pieces of Minecraft's and Forge's own logic, because they replace it and must give the same result:

- `EntityCollisions`: the vanilla path used to compare both results (`EntityGetter.getEntityCollisions`), and in `Collector` the filtering of Forge multipart entities that `Level.getEntities` does.
- `ShaderVertices.write`, `EntityVertices` and `ModPatches.entityVertices`: the byte layout of the vertex formats that `BufferBuilder` writes.
- `SelectorScoreIndex.readScores` and `SelectorTypeIndex.readType`: the steps that read the `scores` and `type` options of an entity selector, so that the index sees the same values as the vanilla parser.
- `StructureSearchRing`: the ring order in which `ChunkGenerator` visits structure candidates, which decides which structure is found first.

## Forge event bus

Forge's event bus (EventBus, LGPL-2.1) is not included. `EquiviumEventBus` extends it, and `EquiviumEventBus.post` and the classes that `DispatchCompiler` generates follow the same dispatch steps as `EventBus.post` and `ASMEventHandler.invoke` (shutdown check, type check, listeners in order, exception handler), so that listeners see exactly the same behaviour. No code of the event bus is copied.

## Ideas from other projects

- `thread_priorities` follows the idea of Smooth Boot (Reloaded) 0.0.4 (MIT): lower priorities for the game's worker threads. The implementation is Equivium's own; no code of Smooth Boot is included.

## Optional integrations

These only apply when the mod is installed and its code is exactly the one that was reviewed. No class, asset or source file from them is included.

| Mod | License stated in its jar | What Equivium does |
|---|---|---|
| The Lost Cities 7.5.9 (McJty) | MIT | Remembers street layouts and chunk plans that the mod computes again and again |
| Item Blacklist 1.1.5 (pitbox46) | MIT | Builds the list of menu slots once per pass instead of once per slot (off by default) |
| Create 6.0.6 and 6.0.8, with Ponder 1.0.80 and 1.0.91 (Create: simibubi and contributors; Ponder: simibubi, Pepper, zelophed) | MIT (both) | Makes two texture tables safe to fill from several threads |

## Build and test tools

ForgeGradle, MixinGradle, Mixin, the Forge event bus and JUnit are used to build and test. They are not included in the Equivium jar. `gradle/wrapper/gradle-wrapper.jar` comes from Gradle and is under the Apache License 2.0.
