# Contributing

Thank you for your interest in Equivium. It is an alpha maintained in spare time: answers can take a while.

## Reporting a bug

Open an issue with:

- the Equivium, Forge and Minecraft versions, and the full mod list;
- whether it happens on a dedicated server, a client, or both;
- `logs/latest.log` and, for a crash, the crash report;
- whether it still happens with the fix turned off: every change has its own entry in `config/equivium-common.toml`, and `-Dequivium.fix.<name>=off` turns one off for a session. Naming the entry that causes it saves a lot of time.

Security problems go through private reporting instead: see [SECURITY.md](SECURITY.md).

## Changing the code

The principle is that the game does exactly the same things with less work: no fewer entities, particles, sounds or chunks, no lower quality, no distance cut-offs. A change that skips work must give the same result as vanilla, and it must be possible to turn it off.

1. Build with Java 17: `./gradlew build` (on Windows, `gradlew.bat build`). It compiles, runs the tests and runs `verifyJar` on the final jar.
2. Every fix is registered in `Fixes` with a name that describes what it does (`selector_type_index`, not `fix_3`), its description and its default. `FixSpecs` lists its mixins and its validation.
3. Where it can, a fix supports `"check"` mode: it runs both paths, compares them and always keeps the vanilla result.
4. Add tests that compare the new path with the vanilla one.

## Conventions

- English everywhere: code, comments, config keys, log messages, tests and commit messages.
- Names describe responsibility, not implementation history: a class is named after what it is (`EntityTypeIndex`), a mixin after its target (`EntityLookupMixin`), a fix after what it does.
- Mixin members added to game classes use the `equivium$` prefix.
- Config keys and system property names are public interface: renaming one needs an entry in `LegacyNames` so that old files and arguments keep working.

## Code from elsewhere

Do not paste code from other mods or from Minecraft. Equivium is LGPL-3.0-or-later; ideas from other projects are welcome, but write your own implementation and credit the idea in the fix description. Say so in the pull request if any part of it was written with an AI assistant.
