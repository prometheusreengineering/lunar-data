Until it records again, the Lunar patch's CI replays an older snapshot. This issue closes itself after the next
successful run. (`cosmetics.json` and `gone.json` come from Lunar's public files, so they're kept up to date meanwhile.)

- **Sign-in failing** (Microsoft or Xbox Live refusing the refresh token): the test account's token expired or was
  revoked. Make a new one with `verity account ci-token <name>` and replace the `VERITY_MSA_REFRESH_TOKEN` secret in the
  `verity-account` environment, here and in the other data repositories.
- **"Lunar never got the account's items from its servers"**: Lunar's servers were down, or Lunar changed how it signs in
  or asks. The recorder's lines, in the same step, show which servers it reached and which answers it got.
- **"not resolved, left out"**, or a game that never gets to its sign-in: it only finds the servers `Hosts` lists. Add a
  new one there.
