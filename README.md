# Fruit Basket for Android

Fruit Basket for Android is one app for Android 10 or newer with 13 of the emulators built in. It's part of Fruit Basket: 15 console emulators and one launcher. You don't need BIOS files.

<img src="docs/screenshots/a4-basket.png" alt="Fruit Basket for Android, the Basket tab" width="270">

[![Download Fruit Basket for Android](https://img.shields.io/badge/download-Fruit%20Basket%20for%20Android-c0392b)](https://projects.ethanaldrich.net/fruit-basket/android/)

A signed APK, not on Google Play. On a desktop, the Fruit Basket launcher: https://projects.ethanaldrich.net/fruit-basket/launcher/

One Android app with thirteen Fruit Basket emulators built in:

| No. | Fruit | Plays |
|--:|---|---|
| 2 | **Strawberry** | Game Boy Advance |
| 4 | **Fig** | PlayStation |
| 5 | **Starfruit** | Nintendo 64 |
| 7 | **Crabapple** | NES / Famicom |
| 8 | **Mulberry** | Super Nintendo |
| 9 | **Olive** | Game Boy / Game Boy Color |
| 10 | **Pear** | Nintendo DS |
| 11 | **Plum** | Genesis / Mega Drive |
| 14 | **Kumquat** | PlayStation Portable |
| 17 | **Cherry** | Master System / Game Gear |
| 18 | **Kiwi** | PC Engine / TurboGrafx-16 |
| 21 | **Durian** | Neo Geo (MVS / AES) |
| 22 | **Coconut** | Atari 2600 |

It's the Android version of Fruit Basket for iOS, ported from it file for file. It uses the same Rust cores under a
Kotlin + Jetpack Compose app. They're linked in-process through one JNI library (`libfbandroid.so`). It doesn't
come with any games, so you add your own.

The current release is v0.8.2, from 2026-10-16. It's on projects.ethanaldrich.net as a signed APK for Android 10 or
newer. The APK covers arm64 phones, and x86_64 for emulators. Earlier installs get it through the in-app updater.
It isn't on the Play Store.

What the recent versions added:

- v0.8.2 lists every component and its licence in Settings › Licences
- v0.8.1 polished titles and Starfruit's sprites
- v0.8.0 added Starfruit (N64)
- v0.7.0 added Kumquat (PSP) on the new frame queue, and Fig v1.0.1

Releases: v0.1.0 (`03e5c57`), v0.2.0 (`b15e32e`), v0.2.1 (`4fd1f1f`), v0.3.0 (`f8df65b`), v0.4.0 (`7f69afb`),
v0.5.0 (`8d6be95`), v0.6.0 (`fe4cd08`), v0.7.0 (`6533630`), v0.8.0 (`3863e94`), v0.8.1 (`fff8c71`), v0.8.2
(`2dcdc2c`). The notes are in [CHANGELOG.md](CHANGELOG.md). [CONTRIBUTING.md](CONTRIBUTING.md) covers how to build,
test and release.

## What it does

- Library: your games as covers or a list. It has filter chips per fruit, Find, sort (Recent,
  A–Z, Most played) and a Continue card. Play time and last played are kept per game.
- Add your games: the system file picker takes any number of game files, or zips holding them.
  That's `.gba`, `.nes`, `.gb`, `.gbc`, `.sfc`, `.smc`, `.nds`, `.md`, `.gen`, `.smd`, `.sms`,
  `.gg`, `.pce`, `.a26` and `.neo`. The app sorts each into its fruit. PS1 games are a disc's
  files or a game's folder. Neo Geo games are MAME-style zip sets, kept whole, and a clone also
  needs its parent's zip. Games, battery saves and save states live in the app's own storage.
  They're never backed up.
- Play: portrait and landscape at integer scale (or Fill). There's a multi-touch overlay laid out
  per fruit with haptics. Game controllers work too, and the overlay hides while one is
  connected. It also has NES rewind and Turbo, fast-forward, Game Boy palettes, the SNES and PC
  Engine TV aspect and NES cheats. Then there's the DS's two screens and stylus, PS1 disc swaps
  and DualShock sticks, and the 2600's console switches and paddles. Last, the PC Engine's
  6-button pad, and the Neo Geo's MVS / AES, region and free play.
- Pause: four save-state slots with thumbnails and Undo. The battery save and an auto-save state
  are written whenever the app leaves the foreground. Continue picks up from there.
- Basket and Settings: the fruits and the still-growing ones, Paper and Night, and About.
- Updates (v0.2.0+): once a day on launch, the app reads the site's signed `update.json`. It
  never checks during a game, and you can switch it off in Settings › About. A newer version
  shows as a card at the top of the Basket. Update downloads it and checks the signature, size,
  sha256, package and signing key. Then it hands it to Android to install. Games and saves are
  kept. The first in-app update asks for Android's "Install unknown apps" once. Later ones skip
  Android's own confirmation.

## Layout

| Path | What |
|---|---|
| `app/` | The Kotlin + Compose app, one package per iOS module (see CONTRIBUTING.md) |
| `rust/fbandroid` | The JNI cdylib: the thirteen core FFI crates by git rev, golden tests, `update.rs` |
| `rust/fbtools` | Host-only: throwaway minisign keys and signatures for the update tests |
| `installstub/` | A code-free app the installer test installs; never shipped |
| `scripts/` | Theme and icon generators, CI helpers, the screenshot tour, update-survival |
| `.github/workflows/` | `ci.yml` (GitHub-hosted, started by hand) |

## Building

`./gradlew assembleDebug` builds the debug APK (cargo-ndk builds the Rust library first).
Host goldens: `cd rust && cargo test`. Toolchain, tests, CI and
the release process are in [CONTRIBUTING.md](CONTRIBUTING.md).

## How it's built

Most of this code is written by an AI coding agent. I set the rules it works under and the
documents it can use. I write some of the code myself and review the rest. I test the builds by
hand and decide what ships.

## Licences

MIT licensed (see `LICENSE`). The Fruit Basket and fruit names, marks and icons are not covered
by the MIT License. See `NOTICE`. The cores are MIT. The bundled fonts are under the SIL Open
Font License 1.1. Settings › Licences in the app lists every component with its licence text.
`scripts/gen-licences.py` generates that list (see [CONTRIBUTING.md](CONTRIBUTING.md)).
