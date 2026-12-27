# minecraft-lunar-data

Data for [Prometheus' Lunar patch](https://github.com/prometheusreengineering/minecraft-lunar), kept up to date by a
job that runs several times a day.

[![Record](https://img.shields.io/github/actions/workflow/status/prometheusreengineering/minecraft-lunar-data/record.yml?branch=main&style=for-the-badge&label=Record)](https://github.com/prometheusreengineering/minecraft-lunar-data/actions/workflows/record.yml)
[![Build](https://img.shields.io/github/actions/workflow/status/prometheusreengineering/minecraft-lunar-data/build.yml?branch=main&style=for-the-badge&label=Build)](https://github.com/prometheusreengineering/minecraft-lunar-data/actions/workflows/build.yml)
[![Discord](https://img.shields.io/discord/1197794960985043034?style=for-the-badge&label=Discord&color=rgb(88%2C%20101%2C%20242)%20)](https://discord.gg/BFDWmPfmXg)

- **[`cosmetics.json`](cosmetics.json)**: every cosmetic, emote, spray and badge Lunar's public files have ever listed, and
  the files they use. Each run adds the new ones; one Lunar stops listing stays.
- **[`gone.json`](gone.json)**: those Lunar no longer lists. The patch downloads it, so players keep them.
- **The `snapshot` branch**: a test fixture for the patch's CI. It holds:
  - `published.jsonl`: what Lunar's servers answered one session of the test account, stripped of the account's data;
  - `lunar-replay.jar`, which plays it back as Lunar's servers on loopback;
  - `lunar-launch.jar`, the games' main class, which signs Lunar in as Verity's player;
  - `lunar_client.py`, which downloads Lunar for a game without its launcher;
  - `manifest.json`: when it was recorded, and by which run.

  The patch's CI replays it on every Forge and Fabric version Lunar ships, on Linux and Windows, so its games run signed in
  without an account or a secret. It is not a service for players.

## How it works

`record.yml` runs every 6 hours, on main only (GitHub runs it less often):

1. Download the latest Lunar, build `lunar-launch` and `lunar-replay`, and run their unit tests.
2. Start `lunar-replay record` on port 443, and one game with
   [Verity](https://github.com/prometheusreengineering/verity): Fabric 1.21.11 with plain Lunar (no Prometheus patch),
   signed in with the test account.
3. The game reaches Lunar's authenticator and websocket through the recorder, which passes everything on to the real ones.
   It cuts the answers down to what can be published, and only then writes them to a file.
4. The recording, both jars, `lunar_client.py` and `manifest.json` replace the single commit on `snapshot`.
5. New and changed entries of Lunar's public lists go into `cosmetics.json` on main, and those gone from them into
   `gone.json`.

If two runs in a row fail, the Alert job opens a "Recording is failing" issue, which lists the usual causes. The next
successful run closes it.

**What the recording keeps:** the cosmetics, emotes, sprays, badges and jams the account owns, what it has equipped, its
logo and Lunar+ colors, and a few public settings (server discovery, promotions).

**What it drops:** the sign-in, outfits (the player names them), gifts, dates, coins, friends, chats, hosted worlds, and
anything else that isn't on `Published`'s lists.

## The token

`VERITY_MSA_REFRESH_TOKEN` (from `verity account ci-token <name>`) lives only in the `verity-account` environment,
which is limited to deployment branch `main`, so the only code that runs next to the token is code merged to main:
- `build.yml` runs a pull request's code, with no secrets and no game.
- `record.yml` has no `pull_request` trigger, and the token reaches only its Verity step.

## Locally

```bash
python scripts/lunar_client.py jar lib/lunar.mock.jar    # Lunar's jar, to compile against
mvn -B package
java -jar verity-cli.jar account login                   # once, with the account to record with
VERITY_CLI=/path/to/verity-cli.jar scripts/record.sh     # records published.jsonl
```

On Linux, port 443 needs `sudo sysctl -w net.ipv4.ip_unprivileged_port_start=443`. [CONTRIBUTING.md](CONTRIBUTING.md#replaying) explains how to play a recording back.

## Disclaimer

This project is intended for educational purposes only. We are not responsible for any damage caused by this project.

Prometheus is not affiliated with or endorsed by Moonsworth. Lunar Client and its cosmetics belong to their owners. Using
Prometheus may go against Lunar's terms of service: you use it at your own risk, including to your Lunar account.

## License

AGPL-3.0-or-later © Prometheus Reengineering
