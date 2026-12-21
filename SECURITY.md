# Security policy

## Supported versions

Only the latest release of Equivium receives security fixes. Equivium is an alpha: back up your worlds.

## Reporting a vulnerability

Please report security problems privately, not in a public issue:

1. Open the **Security** tab of this repository.
2. Choose **Report a vulnerability** (GitHub private vulnerability reporting).
3. Describe the problem, the Equivium version (the `commit` line of `equivium.version.properties` inside the jar helps), Forge version, other mods involved and the steps to reproduce it.

The report is visible only to the maintainers. You will get an answer when the report has been read; fixes are published as a new release together with a GitHub Security Advisory that credits you, unless you prefer not to be named.

## What counts

A security problem is anything that lets someone affect a server or a player's computer beyond what the game itself allows, for example through a crafted world, packet, config file or mod interaction that Equivium handles. Crashes and wrong behaviour that need no attacker are ordinary bugs: report them as issues.

## What Equivium does not do

Equivium does not use the network, collect data, download code or run other programs. It reads and writes `config/equivium-common.toml` and, only when started with `-Dequivium.log=true`, writes diagnostic files to the `equivium` folder.
