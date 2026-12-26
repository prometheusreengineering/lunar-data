# CLAUDE.md

Recorder and replay of Lunar's servers for the Prometheus Lunar patch (`prometheusreengineering/minecraft-lunar`).
Read `README.md` and `CONTRIBUTING.md` first. Every patch's data repository follows the same model
([.github](https://github.com/prometheusreengineering/.github)'s GUIDELINES.md, "Recorded sessions"); the shared steps
are its `recording.py`: change them there.

- **The account never meets unmerged code.** `record.yml` runs on main only, in the `verity-account` environment, with no
  `pull_request` trigger. `build.yml` is the only thing that runs a pull request's code: no secrets, no game.
- **Never loosen `Published`**: it's an allowlist of calls and fields. `Recorder` reads only the RPC websocket's calls and
  answers, never the sign-in, the headers or the handshake, which hold the account's session, and nothing is written but
  what `Published` lets through: keep it that way.
- **What was read from Lunar** (`lib/lunar.mock.jar`; verify again when it changes):
  - Every server is TLS on port 443, and production builds ignore Lunar's `serviceOverride` properties. So `Hosts` writes a
    hosts file (`jdk.net.hosts.file`) and a trust store for the game. Java then resolves only names in that file: a new
    server Lunar needs goes in `Hosts.REAL`. A resolver provider, as LabyMod's replay uses, needs Java 18, and Lunar runs
    some versions on 17.
  - The account comes from Lunar's launcher's `accounts.json`, not the game arguments: `Launch`, the games' main class,
    writes it from Verity's player, then starts Lunar's own main class.
  - The authenticator proves the player to Lunar with Mojang's `join`. The replay answers both itself for its offline
    player, and nothing reaches Lunar's or Mojang's real servers.
  - `Replay` and `Wire` read protobuf by field number, so the replay needs no Lunar jar. `Published` needs it (`lunar.jar`
    next to `lunar-replay.jar`).
  - The logins for cosmetics, emotes, sprays and badges come only once Lunar has loaded its lists, and a first start spends
    over a minute building a class cache.
- **`lunar_client.py`** is the only copy: the patch's CI takes it from the snapshot. Lunar's launch API gives some
  installations a canary build; it asks again until it gets a release (`no-canary`, or `control:<id>` while a rollout runs, when nobody gets `no-canary`).
- **Code style:** Java 8 in `launch`, which runs in the game's own Java, and Java 25 in `replay`; match the surrounding
  code; sparse comments that explain why. Conventional Commits.
