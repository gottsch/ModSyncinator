# ModSyncinator

Installs a Minecraft server's modpack into the player's own launcher and keeps it
in sync. Mods come from their official pages; nothing is rehosted.

**Status:** early development. It works with CurseForge and Prism Launcher, and has a
Windows installer.

## Modules

- `core`: manifest format, downloads, sync engine, multiplayer list
- `publisher`: builds the manifest from a server's `mods` folder
- `client`: installs and syncs packs

## Build

Needs JDK 21.

    ./gradlew build installDist
    ./gradlew :client:appImage
    ./gradlew :client:installer

`installer` builds `client/build/installer/ModSyncinator-Setup.exe` on Windows. It
needs the [WiX Toolset 3](https://wixtoolset.org). The installer is per user, so it
doesn't ask for admin rights. It registers `modsyncinator://` pack links and puts the
install folder on the user's `PATH`; uninstalling removes both. The icon is drawn by
`client/packaging/make-icon.py`.

Upload the installer to every release under that same name. Pack pages and the Discord
bot link straight to `releases/latest/download/ModSyncinator-Setup.exe`, so a release
without it breaks their download button.

The second command builds the app with its own Java runtime. On Windows it has three
programs: `ModSyncinator.exe` opens the window, `ModSyncinatorCli.exe` is the player's
command line, and `modsyncinator-publisher.exe` is the publisher.

## Server owners

The publisher comes with the app. After installing ModSyncinator, open a new terminal
so it picks up the new `PATH`, and run `modsyncinator-publisher`.

1. Create `pack.json` and edit it:

       modsyncinator-publisher init --curseforge path/to/profile

   or, for a Prism Launcher instance, `init --prism path/to/instance`. It names the pack
   after the profile; set the version, servers and overrides yourself.

2. Build the manifest from the CurseForge app profile you made the pack in:

       modsyncinator-publisher build --curseforge path/to/profile

   or from a Prism Launcher instance:

       modsyncinator-publisher build --prism path/to/instance

   It reads the profile's mods, their CurseForge pages and IDs, the Minecraft and loader
   versions, and which mods are client only. Nothing is downloaded. Prism only keeps a
   record of mods installed through its own mod browser; a jar copied in by hand is looked
   up on Modrinth, and needs an override if it isn't there. Leave
   `minecraft` and `loader` out of `pack.json` to take them from the profile; if they're
   there, they have to match it. Check which
   mods go to players and which to the server: see
   [Client and server mods](#client-and-server-mods).

   To build from a server's mods folder instead, use `--mods path/to/mods`, with
   `--curseforge-instance` for the CurseForge pages.

3. Host `manifest.json` and `index.html` together on any https address, such as
   GitHub Pages, and send players the page's address.

Useful options for `build`:

- `--client-mods <folder>`: mods that only players need
- `--curseforge-instance <folder>`: a CurseForge app instance with the same mods.
  Use it whenever you can. CurseForge is the main source of mods, and the
  instance's records supply each mod's CurseForge page and IDs.

The build fails if a jar has no known download. Add an entry for it under
`overrides` in `pack.json`, keyed by file name (`*` matches anything), with one of:

- `url`: a direct download on GitHub, GitLab or Modrinth
- `page`: its CurseForge file page
- `skip`: `true` to leave it out

An override can also set `side` (see below), or set `required` to `false`.

### Client and server mods

Every mod in the manifest has a `side`:

- `both`: players and the server need it. This is most mods.
- `client`: only players need it, such as shaders, minimaps and performance mods for
  the game's graphics. Leave these off the server.
- `server`: only the server needs it. ModSyncinator never installs these for players, so
  the app shows fewer files than the manifest has.

The publisher picks the side itself, using the first of these that applies:

1. `side` in the mod's override in `pack.json`.
2. `client`, if the mod is in the `--client-mods` folder, or if the profile you build from
   marks it as client only. For a CurseForge profile, that means the file is tagged
   Client and not Server.
3. `server`, if Modrinth lists the mod as server only.
4. `both`.

Authors' tags can be missing or wrong, so check the result. Look for `"side"` in
`manifest.json`, and correct any mistakes under `overrides` in `pack.json`, then build
again:

    "overrides": {
      "SomeMinimap-*.jar": { "side": "client" },
      "SomePregenerator-*.jar": { "side": "server" }
    }

If you aren't sure, leave a mod as `both`. A mod wrongly marked `server` is missing for
players, who may not be able to join. A mod wrongly marked `client` is reported by
`check` as one the server shouldn't have.

To test it, install the pack from its own link and join with that profile. The profile
you built the pack from also has the server's mods, so joining with it proves less.

### Pack page

`build` also writes `index.html`, a page for players with the pack's details, its mods
and two buttons: one to download ModSyncinator, and one that opens the pack in it.
The page finds the manifest beside itself, so it works on any https address. It
doesn't load anything from other sites.

The publisher never replaces an `index.html` it didn't write. Settings in `pack.json`:

    "page": {
      "download": "https://example.com/where-to-get-modsyncinator",
      "write": true
    }

- `download`: where players get ModSyncinator, if not its usual download page
- `write`: `false` to leave the page out

The button opens a `modsyncinator://add?pack=...` link. Players who don't have
ModSyncinator installed yet can copy the pack link from the page instead.

### Server check

Players join the server with the pack's mods, so the two have to match. Compare them
whenever either one changes:

    modsyncinator-publisher check --sftp user@host:port

It lists mods that are missing, extra or different on the server. It only reads from
the server. It asks for your password every time and never saves it.

- The first time, it shows the server's fingerprint and asks if you trust it. Trusted
  servers are kept in `.modsyncinator/known_hosts` in your user folder.
- `--manifest <file or https address>`: the pack to compare, `manifest.json` by default
- `--remote-mods <folder>`: where the mods are on the server, `mods` by default
- `--full`: compare the contents of every jar, not only its name and size. It
  downloads them all to do that, without keeping them.
- `--mods <folder>`: compare a folder on this computer instead of using SFTP

It exits with 0 if they match and 3 if they don't.

### Pack artwork

To show your own images instead of the drawn landscape, add this to `pack.json`:

    "artwork": {
      "banner": "art/banner.png",
      "icon": "art/icon.png"
    }

- Paths are relative to `pack.json`. Either image can be left out.
- Use PNG or JPEG files of at most 5 MB, with only letters, digits, `.`, `-` and `_`
  in their names.
- The banner is trimmed to fit, so keep the important part in the middle and leave the
  lower left for the pack's name. About 1920 x 440 works well.
- The icon should be square, such as 256 x 256.

The publisher copies the images beside the manifest. Publish them together.

## Players

Run `modsyncinator` without a command to open the window. It lists your packs, adds
new ones from a link, and has one button to sync and play. CurseForge can't be told
to start a profile, so there the button opens CurseForge and you press Play.

The same steps work from the command line:

    modsyncinator install https://example.com/manifest.json
    modsyncinator sync path/to/instance/minecraft

If you have both launchers, add `--launcher curseforge` or `--launcher prism`.

For CurseForge, `install` creates a pack in your Downloads folder. Import it in the
CurseForge app, which downloads the mods, then run `install` again to finish.
CurseForge can't run `sync` by itself, so run it before you play.

Outside the CurseForge app, mods that are only on CurseForge have to be
downloaded by hand. Others come from Modrinth automatically. ModSyncinator
lists their pages and picks the files up from your Downloads folder.

On a pack's page, **Edit** changes its link, for example when the server moves the pack.
The new link has to be for the same pack. **Delete** takes the pack off ModSyncinator's
list. Its profile and mods stay in the launcher, and it still plays there without updates.

Your own mods are left alone unless the pack forbids them. Anything of yours that
has to make way is moved to `.modsyncinator/backup` in the game folder.

## License

MIT
