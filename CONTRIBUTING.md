# Contributing

Want help contributing? Join the [Discord](https://discord.gg/BFDWmPfmXg)!

This repository records the test account's Lunar session and serves it to the
[Lunar patch](https://github.com/prometheusreengineering/minecraft-lunar)'s CI. Problems with the patch itself go to its
repository.

Please use [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) in your pull request titles.

## Code Contributions

### Building and testing

`python scripts/lunar_client.py jar lib/lunar.mock.jar` downloads Lunar's jar to compile against, then `mvn -B package`
(Java 25) builds and tests two modules: `launch`, which runs inside the game and targets Java 8, and `replay`, which only
our CI runs and targets Java 25. `PublishedTest` cuts down a made-up session with everything a real one can leak, and `ReplayTest` signs in to one played back.

To record locally, sign Verity in once (`java -jar verity-cli.jar account login`), then run
`VERITY_CLI=/path/to/verity-cli.jar scripts/record.sh`. Do that before changing the recorder: CI only records with the
account after a change is merged.

### Rules

- **What is published is an allowlist and stays one.** A new call or field is dropped until it's listed in `Published`.
  When the replay needs one, add it with a case in `PublishedTest` showing what personal data around it is still removed.
- **The replay answers from what was recorded,** and makes up only the sign-in, which is never recorded. When it lacks
  an answer, record one.

### Replaying

`python scripts/lunar_client.py fetch lunar 1.21.11-fabric` downloads a game and its client file for Verity. Copy
`lunar-launch.jar` and `lunar-replay.jar` into `lunar/`, then start
`java -jar lunar/lunar-replay.jar serve --setup lunar/setup --recording published.jsonl`. It listens on port 443; on Linux that needs `sudo sysctl -w net.ipv4.ip_unprivileged_port_start=443`.

`--unanswered FILE` lists the calls that had no answer, and `--changes FILE` those the patch answers itself (anything about
cosmetics, emotes, sprays and badges). The patch's CI fails when one gets here.

### AI

The use of AI-generated code is allowed so long as
 - It is used alongside human-generated code (fully vibe-coded PRs are not allowed)
 - You are the one creating and discussing the PR. We do not want to talk to your agent.
 - You are able to explain the code your agent has written as if you wrote it.
