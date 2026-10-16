# Fruit Basket for Android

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

It is the Android twin of Fruit Basket for iOS, ported from it file for file: the same Rust
cores, linked in-process through one JNI library (`libfbandroid.so`), under a Kotlin + Jetpack
Compose app. It ships no games: you add your own.

**Status (2026-10-16):** **v0.8.1** is live on projects.ethanaldrich.net as a signed APK
(Android 10 or newer, arm64 phones; x86_64 for emulators), offered to earlier installs through
the in-app updater. No Play Store. v0.8.1 polished titles and Starfruit's sprites; v0.8.0 added Starfruit (N64); v0.7.0 added Kumquat (PSP) on
the new frame queue and Fig v1.0.1. Releases: v0.1.0 (`bdcd88b`), v0.2.0 (`d4335eb`), v0.2.1 (`8af8b55`), v0.3.0
(`f17826f`), v0.4.0 (`abcc9cf`), v0.5.0 (`13e8846`), v0.6.0 (`29ed7b0`), v0.7.0 (`9c4714b`), v0.8.0 (`cc74f62`), v0.8.1 (`9aeddab`); notes in
[CHANGELOG.md](CHANGELOG.md). History, decisions and what's next: [docs/PLAN.md](docs/PLAN.md).
How to build, test and release: [CONTRIBUTING.md](CONTRIBUTING.md).

## What it does

- **Library:** your games as covers or a list, with filter chips per fruit, Find, sort (Recent,
  A–Z, Most played) and a Continue card. Play time and last played are kept per game.
- **Add your games:** the system file picker takes any number of game files (`.gba`, `.nes`,
  `.gb`, `.gbc`, `.sfc`, `.smc`, `.nds`, `.md`, `.gen`, `.smd`, `.sms`, `.gg`, `.pce`, `.a26`,
  `.neo`) or zips holding them, and sorts each into its fruit. PS1 games are a disc's files or a
  game's folder; Neo Geo games are MAME-style zip sets, kept whole (a clone also needs its
  parent's zip). Games, battery saves and save states live in the app's own storage and are
  never backed up.
- **Play:** portrait and landscape at integer scale (or Fill), a multi-touch overlay laid out per
  fruit with haptics, and game controllers (the overlay hides while one is connected). NES rewind
  and Turbo, fast-forward, Game Boy palettes, the SNES and PC Engine TV aspect, NES cheats, the
  DS's two screens and stylus, PS1 disc swaps and DualShock sticks, the 2600's console switches
  and paddles, the PC Engine's 6-button pad, the Neo Geo's MVS / AES, region and free play.
- **Pause:** four save-state slots with thumbnails and Undo; the battery save and an auto-save
  state are written whenever the app leaves the foreground, and Continue picks up from there.
- **Basket and Settings:** the fruits and the still-growing ones, Paper and Night, and About.
- **Updates (v0.2.0+):** once a day on launch (never during a game; switch it off in Settings ›
  About) the app reads the site's signed `update.json`. A newer version shows as a card at the
  top of the Basket; Update downloads it, checks the signature, size, sha256, package and signing
  key, and hands it to Android to install. Games and saves are kept. The first in-app update
  asks for Android's "Install unknown apps" once; later ones skip Android's own confirmation.

## Layout

| Path | What |
|---|---|
| `app/` | The Kotlin + Compose app, one package per iOS module (see CONTRIBUTING.md) |
| `rust/fbandroid` | The JNI cdylib: the thirteen core FFI crates by git rev, golden tests, `update.rs` |
| `rust/fbtools` | Host-only: throwaway minisign keys and signatures for the update tests |
| `installstub/` | A code-free app the installer test installs; never shipped |
| `scripts/` | Theme and icon generators, CI helpers, the screenshot tour, update-survival |
| `.github/workflows/` | `ci.yml` (every push) and `release.yml` (`v*` tags) |

## Building

`./gradlew assembleDebug` builds the debug APK (cargo-ndk builds the Rust library first; the
core repos are private). Host goldens: `cd rust && cargo test`. Toolchain, tests, CI and
the release process are in [CONTRIBUTING.md](CONTRIBUTING.md).

## Licences

A private repo with no LICENSE file; the Rust crates are marked MIT in `rust/Cargo.toml`. The
cores are MIT and the bundled fonts are under the SIL Open Font License 1.1 (Settings › About ›
Licences in the app).
