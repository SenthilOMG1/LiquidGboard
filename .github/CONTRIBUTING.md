# Contributing to LiquidGboard

Thanks for helping. Bug reports, screenshots from your phone and pull requests are all welcome.

## Reporting a bug

Open an issue with the **Bug report** form. The most useful things to include:

- Your phone model and Android / MagicOS version
- Your Gboard version and the LiquidGboard keyboard version (Settings > LiquidGboard shows both)
- Which glass you see: Honor liquid glass (MagicOS 11+) or the universal glass (every other phone)
- A screenshot or short screen recording
- The keyboard log, if you can get it: `Android/data/com.liquidglass.keyboard/files/lkb.log`

## Ground rules for code

- **No Google code or APKs in this repository.** The patcher modifies a copy of Gboard the user
  already has. Never commit Gboard APKs, dex files or decompiled Gboard sources.
- **Works on every phone.** Fixes must be device-agnostic. Honor-only behaviour goes behind
  `HonorGlass.available()`; everything else must keep working on the universal path.
- **Never replace Honor's real liquid glass with drawn glass** on MagicOS 11.
- **One feature per file.** Keep files small and focused; split a file instead of growing it.
- **Find Gboard code by fingerprint, not by obfuscated name.** Gboard renames its classes every
  release; the patch engine locates targets by strings and signatures so it keeps working.
- **Guard newer Android APIs** with `Build.VERSION.SDK_INT` checks (the installer supports Android 12+).

## Building

See [Install](../README.md#install) and [How it works](../README.md#how-it-works) in the README for
the build tools and the patch engine. In short:

- `helper/src/com/liquidglass/kb/`: the keyboard code (glass, haptics, settings), compiled against
  the stubs in `helper/stubs/`.
- `installer/engine/`: the Java patch engine; `installer/app/`: the Android installer.
- `installer/build-installer.sh <APKEditor.jar> <classes.dex>` builds the installer.

## Pull requests

1. Fork the repository and create a branch from `main`.
2. Keep the change focused on one thing.
3. Test on a real phone. Say which path you tested (Honor glass, universal glass, or both).
4. Fill in the pull request template.

By contributing you agree that your contribution is licensed under the [GPL-3.0](../LICENSE).
