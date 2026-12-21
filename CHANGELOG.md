# Changelog

## [0.1.0] - Unreleased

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
- `gradlew :client:appImage`, which bundles the client with its own Java runtime.

### Fixed

- A server that couldn't be reached showed "null" instead of an explanation.
