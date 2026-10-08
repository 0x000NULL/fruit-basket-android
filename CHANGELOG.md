# Changelog

Fruit Basket for Android. Each `## vX.Y.Z` section is the GitHub release's notes for that tag.

## v0.5.0 (2026-10-08)

Pear and Fig reach 1.0.

- The DS core is Pear v1.0.0 and the PS1 core is Fig v1.0.0.
- PS1 save states have a new format, so PS1 resume points and state slots from v0.4.0 reset:
  those games start fresh once. Memory cards (`.mcd`) are kept. DS states carry over.

## v0.4.0

Fig, No. 4: the PlayStation, the sixth fruit in the basket.

- A PS1 game is a folder: a `.cue` with the `.bin` files it names, or a lone `.iso` / `.bin`.
  Multi-disc games keep a "Disc N" folder per disc, or an `.m3u` playlist. Loose `.exe`
  homebrew plays too.
- Add games… groups a cue with its tracks, gives a lone image its own folder, unpacks a zip
  holding a disc and names a missing track ("Quest.cue: missing Quest (Track 2).bin"). Add a
  folder… copies a game's folder whole. A disc zip over 1.5 GB is refused: unzip it in Files,
  then add the folder.
- Discs are read from storage as the game asks, never loaded into memory.
- Memory card 1 sits beside the game as `.mcd`, shared by every disc. States are kept per disc,
  and Pause has Swap disc… for multi-disc games; the game boots on the disc it was last on.
- PS1 touch controls with L1/L2/R1/R2, the △ ○ ✕ □ faces and an Analog key, lit while the pad
  is in analog mode.
- Game controllers: the sticks are the DualShock's sticks, the triggers L2/R2 and the stick
  clicks L3/R3. On a pad with a Home button, View/Share is Select, Menu is Start and Home
  pauses; other pads keep Start on View/Share and Pause on Menu.
- The picture is 4:3 at integer scale whatever the game's resolution. Fast forward 2×, no
  rewind.
- The DS core is Pear v0.2.0: more accurate 3D, and a file that isn't a DS game is refused. The
  PS1 core is Fig v0.1.1.
- The screenshot tour no longer reaches the live site: every launch checks a local signed list.

## v0.3.0

Pear, No. 10: the Nintendo DS, the fifth fruit in the basket.

- `.nds` games, loose or in a zip, in their own Pear library. Battery saves sit beside the game
  as `.sav`.
- Both screens: stacked in portrait; in landscape the top screen large with the touch screen
  beside it (the default) or the two side by side, picked in Pause › Screens in landscape and
  remembered for every DS game. Integer and Fill work as for the other fruits.
- The bottom screen is a touch screen: a finger on it that isn't on a control is the stylus.
  It works with the touch controls hidden for a game controller too.
- Pause › Close lid / Open lid: games that support it go to sleep while the lid is shut.
- DS touch controls with L, R, X and Y. No fast-forward or rewind for DS.
- Saves restore even before a DS game has said how big its save chip is, and Pause shows
  ".sav written" once it has. A save of a non-standard size (such as a DeSmuME `.dsv`) is
  ignored and the game boots without it.
- The emulation thread runs at a higher priority, for steadier frames on every fruit.
- The NES core is Crabapple v1.0.0 (no emulation changes from v0.12.1). The DS core is Pear
  v0.1.1.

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
