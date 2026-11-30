# Zombie City Sandbox 2

An outbreak containment game for Android phones. Version 2.0 was a new game, written from scratch; 2.1 added
checkpoints, snipers, quarantine fences, ammunition, reinforcements, better safe zones and ten missions; 2.2 added
unlocks: missions in order, tools and towns opened by stars, and force upgrades bought with them.

You get a town (a real one from OpenStreetMap, or a made-up one), a budget and a few minutes' warning. Plan your
defenses: police, soldiers, snipers, roadblocks, fences, checkpoints at the exits, supply points and safe zones. Then
start the outbreak, watch it spread in real time and react: move squads, block streets, call in reinforcements,
resupply, sound the alarm. You're scored on lives saved, evacuated and sheltered, and on
keeping the infection from getting out of town.

The design, and the plan for later versions, is in [`docs/V2_DESIGN.md`](docs/V2_DESIGN.md). What changed in each
version is in [`CHANGELOG.md`](CHANGELOG.md).

## What's in it (2.3)

* **Towns**: Mystic (Connecticut, USA), Kinsale (Ireland) and Lindau (Germany), made from OpenStreetMap data
  (Map data © OpenStreetMap contributors, ODbL: see [`docs/MAP_DATA.md`](docs/MAP_DATA.md)), and made-up towns from
  any seed.
* **Planning**: a budget; police squads, army squads, sniper teams on rooftops, roadblocks, quarantine fences,
  checkpoints at the exits, supply points and safe zones; patient zero (reported, your pick, or unknown); Start.
* **Live**: thousands of people living, fleeing and evacuating through the exits or into safe zones; infection by
  bite, with a hidden incubation; zombies that chase what they see and follow the scent of people; squads that hold,
  shoot, run out of ammunition and move; checkpoints that stop the infected at the exits; fences only a crowd can
  break; reinforcements and supply trucks that come in from the exits; safe zones with guards and a bus out; timed
  mission events; the town alarm; pause, 1x, 2x and 4x.
* **Debrief**: lives saved, evacuated, sheltered, infected, breaches, a score and up to three stars.
* **Missions**: First Response, County Line, River Crossing, County Fair, Harbor Lockdown, Drawbridge, Second Wave,
  Island Town, Lake Festival, Last Stand; and a quick game on any town.
* **Progress**: each mission opens when the one before is won; tools unlock as stars add up (police, roadblocks and
  checkpoints from the start, then safe zones, snipers, army, fences, supply points); Mystic, Kinsale and Lindau open
  for quick games with their missions. Every star is a command point for force upgrades (ammunition, reinforcements,
  budget, screening, barriers: three small tiers each, refundable). A Progress screen shows it all.
* **Polish (2.3)**: sound made by the game itself (gunfire by unit, groans, screams, the siren, engines, warnings,
  stingers, a tense ambience that grows with the outbreak) with volume controls; vibration; a world map to choose
  towns on; a clearer map with soft shadows, icons, muzzle flashes, fading blood and an infection heat fog; a gliding
  map and smooth zoom; screen transitions and a debrief that reveals its stars; a tour on the first mission; larger
  text and color-blind colors; every label fits a 360 dp phone.
* **Saving**: the game in progress is saved when the app is put away or you choose Save and quit; Continue picks it
  up exactly where it was.

## Controls

Drag to move the map, pinch to zoom, double tap to zoom in. Pick something in the bottom bar, then tap the map to
place it; tap something you placed to remove it. While the outbreak is on, tap a squad, then tap the map to send it.
The back button closes what's open, or pauses.

## Building and testing

The game is plain Java with no libraries and no game engine. The game itself (`src/core`) has no Android code; the
Android shell is `src/android`; the desktop window, tests and tools are `desktop/src`.

```
./test.sh              # the test suite, on a desktop JVM (about a minute)
./test.sh mission      # only the tests whose names start with "mission"
./test.sh --shots      # the tests, then every screen played through with taps, as screenshots in build/shots
./test.sh --balance 5  # the balance bot plays every mission on 5 seeds at 4 levels: the star table (about 90 s)
./test.sh --balance 5 "" 0 0 0 1   # the same with every force upgrade bought
./build.sh             # the signed APK, into release/ZombieCitySandbox2.apk
./play.sh              # the game in a desktop window (mouse = finger, wheel = zoom, Esc = back)
```

The tests cover determinism (same inputs, same game: hashes of the whole state), replay from the command log, save
and load mid-game (saved, loaded and played on gives the same game as played straight through), damaged saves, every
mission's setup and events, a mission won and lost, checkpoints, fences, ammunition and resupply, reinforcements,
the safe zone bus, 5,000 people (the time a step takes, and that it allocates nothing), no slow steps when fields
are rebuilt, a save taken mid-rebuild, every button on every screen (each one does something), save and resume
through the app, the planner's rules, and the OpenStreetMap converter. For progress (2.2): the unlock rules (and that
every mission's brief only counts on tools a player can have by then), upgrades and their effects, the progress file
(round trip, a damaged or cut-off file, the backup copy, reset from Settings), unlocking through the screens, a
game with upgrades saved, loaded and played on the same, a save from 2.1 playing on as 2.1 did, and that every
upgrade bought doesn't give the basic bot three stars on most missions. For polish (2.3): every sound made and
looping cleanly, the mixer (caps, mute, no allocation), that sound and drawing never change the game (with sound, silent
and from the log alone: the same hash), vibration, every label fitting a 360 dp phone at both text sizes, the safe
area, the tour, the map's glide and zoom, the heat, the world map (pins, locks, cards, pan and zoom), and the cost of a
crowded frame.

`java -cp build/test com.instantaxtion.zcs2.v2.Shots dir 1080 2340 2.75` takes the screenshots at another size.
Making a town from OpenStreetMap data: see [`docs/MAP_DATA.md`](docs/MAP_DATA.md).

`build.sh` needs the Android command-line tools: on Ubuntu or Debian,
`sudo apt-get install aapt dalvik-exchange zipalign apksigner android-sdk-platform-23`.
The tests and `play.sh` only need Java 8 or newer. CI (`.github/workflows/build-apk.yml`) runs the tests and
builds the APK on every push (signed with the debug key).

## Building a release

**The version** is kept in one place, `Texts.VERSION` in `src/core/com/instantaxtion/zcs2/v2/Texts.java`. `build.sh`
reads it and writes `versionName` (2.3.0) and `versionCode` (major x 100 + minor x 10 + patch: 230) into the APK.
For a new version: change `Texts.VERSION`, write its notes in `Texts.WHATS_NEW` and [`CHANGELOG.md`](CHANGELOG.md),
and build.

**The platform.** The app targets Android 16 (`targetSdkVersion` 36) and runs from Android 5.0 (`minSdkVersion` 21).
It compiles against API 34 when `tools/fetch-platform.sh` has downloaded that platform's `android.jar` into `sdk/`
(not committed), and otherwise against the Debian `android-23` package, leaving out the manifest's newer attributes.
Newer Android is reached only by reflection (`Compat.java`), so the source compiles against either.

**Signing.** `build.sh` signs with the release key if it finds one, and otherwise with the debug key in
`keystore/debug.keystore` (committed on purpose, for CI and test builds). Make the release key once:

```
tools/make-release-key.sh     # writes ~/.config/zcs2/release.jks and release.properties (its random password)
RELEASE=1 ./build.sh          # RELEASE=1: fail rather than fall back to the debug key
```

`build.sh` looks for the key's properties file in `$RELEASE_PROPS`, then `keystore/release.properties`, then
`~/.config/zcs2/release.properties`. Keystores and properties files are in `.gitignore`: never commit them. Every
update must be signed with the same key and keep the package name `com.instantaxtion.zcs2`, or Android won't
install it over the version on the phone. 2.0 keeps both, and its version code (200) is higher than 1.9's (190).

**The store.** [`store/`](store) holds the listing: `icon-512.png`, `feature-graphic-1024x500.png`, phone
screenshots (`screenshots/`, from the Shots tool at 1080 x 2340), `short-description.txt`, `full-description.txt`
and `privacy-policy.md` (no data collected, no network: the app has no Internet permission). The icons are drawn by
`tools/IconGen.java`.

**On the phone.** The app is full screen, portrait, and kept out of a camera cutout. It saves when put away. A crash
is written to the app's files and offered next time, to read, copy or share (nothing is sent by the app). The game
in progress, the settings and the progress file are in Android's backup (`res/xml/backup_rules.xml`,
`data_extraction_rules.xml`).

## Layout

```
src/core/com/instantaxtion/zcs2/v2/   the game (no Android code)
    Game, Play, Ui, MapView, MapArt     screens, input, drawing
    Sim                                 the outbreak: people, zombies, squads, roadblocks, safe zones
    Town, TownGen, ZcmMap, Maps         towns: the 4 m grid, made-up towns, the .zcm map format, the bundled maps
    Scenario, Plan, Missions, SaveIO    a game's setup, the player's plan, the missions, saves
    Progress                            stars, unlocks, force upgrades and the progress file
    Texts                               the version, What's new, help and credits
    Sfx, Mixer, Audio                   the synthesised sounds, the mixer, what plays when (reads the game only)
    World, Thumbs, Tutorial, Icons      the world map, town pictures, the first-mission tour, icons drawn in code
src/android/com/instantaxtion/zcs2/   the Android shell (MainActivity, GameView, AndroidGfx, ...)
desktop/src/com/instantaxtion/zcs2/v2/ tests, the desktop window, the screenshot tool, OsmImport, the balance bot
assets/maps/                           the bundled towns (.zcm, from OpenStreetMap)
assets/world/land.bin                  the world map's land (Natural Earth, simplified by the desktop's WorldGen)
docs/                                  the design (2.3), map data and its license
```

The 1.x game (a country-sized sandbox) is in the git history: 1.9 is commit 3eaa9ed.
