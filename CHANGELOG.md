# Changelog

Fruit Basket for Android. Each `## vX.Y.Z` section is the GitHub release's notes for that tag.

## Unreleased

- The NES core is Crabapple v1.0.0 (no emulation changes from v0.12.1).

## v0.2.1

- Tests in-app updates: the first release to arrive through v0.2.0's update check, end to end
  from the site's signed update list to Android's installer. No other changes.

## v0.2.0

In-app updates, so later versions arrive without another trip to the website.

- Settings › About › Check for updates (on by default): once a day, when the app opens and never
  during a game, Fruit Basket asks projects.ethanaldrich.net whether a newer version is out.
  Check now asks straight away.
- A new version shows as a card at the top of the Basket (and a dot on the Basket tab). Update
  downloads it with progress, checks the site's signature, the size, the checksum, and that it
  is Fruit Basket signed with the same key, then hands it to Android to install.
- The first in-app update walks you through Android's "Install unknown apps" for Fruit Basket.
- Games, battery saves and save states stay exactly as they were across an update.
- New permissions: Internet (the check and the download, nothing else is sent), Request install
  packages (installing its own verified update) and Update packages without user action (once
  Fruit Basket installed the current version, a later update you tap needs no second
  confirmation, on Android 12 or newer).

## v0.1.0

The first release: the Android twin of Fruit Basket for iOS, sideloaded from
projects.ethanaldrich.net (no Play Store).

- Four fruits built in: Strawberry (Game Boy Advance), Crabapple (NES), Olive (Game Boy and
  Game Boy Color) and Mulberry (Super Nintendo), the same cores as Fruit Basket for iOS.
- Library with covers, Continue, sort and view, find and per-fruit filters; Basket; per-fruit
  libraries; Settings with Paper and Night.
- Add games from the system file picker, any number at once; zips are unpacked. Games, battery
  saves and save states stay inside the app (no cloud backup).
- Play in portrait and landscape at integer scale (or Fill), with touch controls and haptics,
  or a game controller (touch controls hide while one is connected).
- Battery saves beside each game, four save-state slots with Undo, Continue from where you left
  off, NES rewind and Turbo, fast-forward, Game Boy palettes, the SNES 4:3 TV aspect, NES
  cheats.
- Android 10 or later; arm64 phones (x86_64 too, for emulators).
