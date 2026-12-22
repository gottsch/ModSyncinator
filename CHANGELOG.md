# Changelog

## [Unreleased]

### Added

- When CurseForge already has a profile with the pack's name, the import steps say so and
  suggest renaming it first.
- The README explains how the publisher decides which mods are for players, the server or
  both, and how to correct it.

### Changed

- A pack page without its own banner shows the same blocky landscape as the app, instead of
  smooth hills.

### Fixed

- If a pack was imported into CurseForge more than once, adding it opens the newest
  profile instead of the first one by folder name.

## [0.2.0] - 2026-12-21

### Added

- `build --curseforge <profile>` builds the pack straight from a CurseForge app profile:
  its mods, CurseForge pages, game and loader versions, and client-only mods.
- `build --prism <instance>` does the same for a Prism Launcher instance, from the records
  Prism keeps of mods installed through its mod browser.
- `init --curseforge` and `init --prism` start `pack.json` named after the profile.
- The installer includes the publisher as `modsyncinator-publisher`, and puts the app's
  folder on the user's `PATH` so it runs from any terminal.

### Changed

- The pack page's download button gets the installer directly instead of opening the
  release page. The installer is now always named `ModSyncinator-Setup.exe`.

### Fixed

- Clicking a pack link while ModSyncinator is open no longer starts a second window: the
  open window comes forward and shows the pack.

## [0.1.0] - 2026-12-21

### Added

- Manifest format, with validation of paths, hashes and download hosts.
- Sync engine that checks every download first and undoes a failed sync.
- Publisher command line that matches jars to CurseForge, with Modrinth as a fallback.
- Client command line that installs and syncs packs in Prism Launcher.
- CurseForge app support, through a pack the app imports and downloads itself.
- Window for players: installed packs, adding a pack, Sync and play, and help with
  manual downloads.
- Pack artwork: an optional banner and icon, shown in the window.
- Server check that compares the pack with the mods on a server, over SFTP or from a
  folder, without changing anything.
- Adding the pack's servers to the multiplayer list.
- Pack page: `build` writes an `index.html` beside the manifest, with the pack's details,
  its mods and an "Open in ModSyncinator" button. It never replaces a page the owner made.
- Pack links (`modsyncinator://add?pack=...`), accepted in the window, by `install` and at
  startup. ModSyncinator still asks before it installs anything.
- Edit and Delete on a pack's page. Edit changes the pack link, once the new link is
  checked to be the same pack. Delete takes the pack off ModSyncinator's list and keeps
  the launcher's profile and mods; for Prism it also removes the sync step before launch.
- `gradlew :client:appImage`, which bundles the client with its own Java runtime.
- Windows installer (`gradlew :client:installer`): per user with no admin prompt, a Start
  menu entry, and pack links that open ModSyncinator. Uninstalling removes the links.
- ModSyncinator's own icon for its programs, window, taskbar and installer.

### Fixed

- A server that couldn't be reached showed "null" instead of an explanation.
