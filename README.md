<p align="center"><img src="docs/images/equivium-github-banner.png" alt="Equivium logo" width="640"></p>

# Equivium

Performance mod for Minecraft 1.20.1 on Forge. The game does the same things with less work: no fewer entities, particles, sounds or chunks, and no lower quality.

**This is an alpha.** Back up your worlds. See [Tested with](#tested-with) before reporting a compatibility problem.

## Settings

Every change has its own entry in the `[fixes]` table of `config/equivium-common.toml`:

| Value | Meaning |
|---|---|
| `"default"` | The default of the version you are running (what a new file contains) |
| `"on"` | On |
| `"off"` | Off: its mixins are not even applied |
| `"check"` | Runs both the original and the new code, counts differences and always keeps the original result. Slow, for diagnosis only |

Each entry is named after what the change does (`entity_collision_section_skip`, `selector_type_index`, ...); the comment above it in the file explains it. Changes take effect after restarting the game. A JVM argument overrides the file for one session: `-Dequivium.fix.<name>=off`.

Off by default:

- `entity_box_index` (an index of entity boxes for faster nearby-entity searches): it relies on no other mod writing an entity's bounding box behind the game's back. Most ways of doing that are detected, but reflection is not.
- `itemblacklist_slot_lookup` (Item Blacklist): new, not yet compared inside the game.
- `parallel_structure_search` (structure search on background threads): experimental.
- `thread_priorities`: its effect depends on the processor and has been measured on one machine only.
- `structure_search_metrics`: only measures.

### Upgrading from an earlier build

Builds before 0.1.0-alpha.1 used Spanish entry names under an `[arreglos]` table (for example `colisiones_entidades`), and a private predecessor was called Cadence. On the first start, Equivium reads the old file, keeps every value you had set and rewrites it with the current names. If a file has both the old and the new name for one change with different values, the new name wins and the log says so. Old `-Dequivium.arreglo.<old name>` and `-Dcadence.*` arguments are still read.

Equivium does not use the network, collect data, download code or run other programs. It writes its configuration file. It writes diagnostic files to the `equivium` folder only if you start the game with `-Dequivium.log=true`.

## Build

You need Git, an internet connection for the first build and a Java 17 JDK. On Windows use `gradlew.bat` instead of `./gradlew`.

```
git clone <this repository>
cd equivium
./gradlew build
```

The mod is `build/libs/equivium-forge-1.20.1-<version>.jar`. `build` also runs the tests and `verifyJar`, a structural check of the final jar's bytecode: the mixin configs named in the manifest are present and declare their package, every declared mixin is in the jar and carries `@Mixin`, no other class sits in a mixin package, the plugin can be created, no mixin with several targets has a remappable `@Shadow`, and each refmap is present. It does not apply the mixins or resolve their targets against Minecraft: only starting the game does that. Its report is `build/reports/verifyJar/report.txt`.

The Gradle distribution is pinned by its SHA-256, and the dependencies that Gradle downloads, by `gradle/verification-metadata.xml`. Not covered: what ForgeGradle downloads by itself (Minecraft, Forge and their mappings) and the two jars it builds from that on your computer. Two clean builds of the same commit, with the same Java 17 JDK on one Windows PC, gave a jar with the same bytes; other JDKs and systems have not been tried. The commit is written in `equivium.version.properties` inside the jar.

## Tested with

Built against Forge 47.4.4. This build has been started on Forge 47.4.32, as a dedicated server and as a client, on one Windows PC (AMD Ryzen 5 3400G with its integrated Vega 11 graphics), alone and next to ModernFix, FerriteCore, Canary, Embeddium, Oculus, ImmediatelyFast and EntityCulling. Development builds were played with one large modpack on Forge 47.4.18. Equivium is optional on each side: a client without it can join a server with it, and the other way round. See [NOTICE.md](NOTICE.md) for the mods it integrates with.

It does not load together with Cadence, its former private name.

## How it was made

Equivium was written with AI assistants. Anthropic's Claude wrote most of the code, tests and documentation under the maintainer's direction, and OpenAI's Codex reviewed the changes independently. The maintainer decided what to change and what to release, and is responsible for it. How each change was checked varies: most are compared with the original game code by automated tests and by the `"check"` mode inside the game; a few are covered by unit tests only, and those are off by default (see [Settings](#settings)).

The Equivium logo and banner were designed by the maintainer with the help of OpenAI's ChatGPT.

## License

[LGPL-3.0-or-later](LICENSE). See also [NOTICE.md](NOTICE.md).
