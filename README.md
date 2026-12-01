# Zombie City Sandbox 2

A plan-then-hold-out outbreak game for Android phones, on real towns. Version 3.0 rebuilt it around the rules of a
PC horde-defense game (the mechanics only: our own names, words, look and levels). 2.x was an outbreak containment
game with squads and checkpoints; it is in the git history.

You get a real town (from OpenStreetMap: three bundled, or any place in the world but the UK, fetched on the phone)
or a made-up one, money from its population and skill points. With the clock stopped, draw havens with your finger,
give them gates, put riflemen, marksmen and autoguns on real buildings, lay hazards and lanes, and buy abilities.
Press Ready: the outbreak starts out of your guns' reach and spreads in real time. Kill every zombie and save as many
people as you can: the share saved earns a badge.

The design (every rule, where it comes from, and our names) is in [`docs/V3_DESIGN.md`](docs/V3_DESIGN.md); the
research it rests on in [`docs/research/PC_GAME_MECHANICS.md`](docs/research/PC_GAME_MECHANICS.md). What changed in
each version is in [`CHANGELOG.md`](CHANGELOG.md).

## What's in it (3.0)

* **Planning** (paused): havens drawn as loops that become clean, street-aligned outlines on an 8 m plot grid ($2 a
  plot; as many as money buys: there is no count limit on anything placed since 3.0.2), gates, barriers, walls levelled up
  side by side; units on buildings (riflemen, marksmen with an aimed cone, autoguns, mortar crews, rocket racks, long
  guns), their reach from the building's footprint or height; caltrops, mines, oil slicks, charges; lanes and rally
  points; a loadout of ten abilities bought with skill points, and an edge. Height and class overlays.
* **Battle** (real time; pause, ½×, 1×, 2×, 4×): thousands of people, calm, wary or panicked, heading for your gates;
  zombies on the streets, crossing water only on bridges, battering the weakest walls, growing to 30 hp, mutating from
  stage 2; breaches; special buildings (precincts, loudspeakers, armories, relay masts, airlifts, markets, workshops,
  depots, command posts, clinics, fuel stores); abilities with aircraft; Guard and Pursue; Detonate.
* **The end**: cleared, stragglers collapsing after a quiet spell, or a horde cut off; lost under the stage's minimum.
  The result: the share saved, a badge (Grit to Legend), kills by unit, what it unlocked.
* **Campaigns**: five campaigns of five growing stages (Mystic, Kinsale, Lindau, two made-up US towns); Retry moves
  the outbreak and keeps the plan; Fixed or Adaptive; Normal, Hard, Brutal. **Free play** on any town at any size,
  with rule changes (unranked). **Unlocks** by stages and campaigns cleared.
* **Any place**: a world map you tap; one Overpass request for a 2 km box; converted on the phone; kept offline.
  Map data © OpenStreetMap contributors (ODbL): see [`docs/MAP_DATA.md`](docs/MAP_DATA.md).
* **Feel**: sound made by the game, vibration, a guided first stage, larger text, color-blind colors, every label
  fitting a 360 dp phone, saves when put away (Continue picks a battle up exactly where it was).

## Controls

One finger pans the map, two pinch to zoom; double tap zooms in. Pick a tool at the bottom, then tap (or drag, for
havens, barriers, lanes, rally points and caltrops) on the map. With no tool, tap a building, a wall or a haven to see
it. In battle, tap an ability then the map (drag a strip for a bomb run); tap a unit or officers for their card; drag
to aim a marksman. The back button closes what's open, or pauses.

## Building and testing

The game is plain Java with no libraries and no game engine. The game itself (`src/core`) has no Android code; the
Android shell is `src/android`; the desktop window, tests and tools are `desktop/src`.

```
./test.sh              # the test suite, on a desktop JVM
./test.sh sim          # only the tests whose names start with "sim"
./test.sh --shots      # the tests, then every screen played through with taps, as screenshots in build/shots
./test.sh --balance 2  # the bots play every campaign stage twice at four levels (on every core): saved %, wins, badges, minutes
./build.sh             # the signed APK, into release/ZombieCitySandbox2.apk
./play.sh              # the game in a desktop window (mouse = finger, wheel = zoom, Esc = back)
```

The tests cover every rule: the money and skill point formulas, badges, zombie hp, prices and modifiers, reach by
footprint and height; havens (closed outlines, nesting, overlap refused, no count limit, clean lasso outlines), building shares for free
reloads and class buildings; infection and turning, water and bridges (blasts and mines bring them down, everyone on
them drowns, brittle bridges), the landlocked win, the straggler countdown (and a kill resetting it), clearing, the
minimum, the score; gates (no gate: nobody gets in), breaches (people scatter, units lose free reloads, a flag),
nested havens holding, zombies battering walls; magazines and reloads, autoguns never reloading; class buildings
working only wholly inside (precinct officers, relay reach, a breach stopping them); friendly fire by weapon and
difficulty; abilities (charges, locks, landing, stances, muster); mutants (knots, plating, fire, bloaters on walls);
determinism, replay from the command log, a different outbreak on retry; saving mid-battle with field work under way;
no allocation per step; a 7,000-agent battle's speed; the UK block, the Overpass request, converting OSM data on the
phone's path (the same bytes as the desktop tool) and playing it offline; progress (unlocks, adaptive difficulty, the
file with its CRC and backup); every button on every screen, planning by finger, save and resume, retry, picking a
place, the tour, every label fitting a 360 dp phone at both text sizes, the safe area; the sounds, the mixer, that
sound and drawing never change the battle, vibration, and the cost of a crowded frame.

**Balance** (`./test.sh --balance 2`: 5 campaigns x 5 stages x 2 outbreaks, four bots, on every core): doing
nothing loses every stage; the basic bot (one square haven, four gates, riflemen) wins 22 of 50, every stage 1, 7 of 10
stage 2s and 1 stage 5; the good bot (a haven sized to the money, riflemen spread along the walls zombies can reach,
autoguns by the gates, marksmen, stronger walls, air drops and strikes on the thickest crowds) wins 39, including 3
stage 5s with Steel or Honor; the excellent bot (havens weighed by people, class buildings and how much wall the
zombies can reach, rally points, a loudspeaker, mines on the bridges and at the walls, guns covering every exposed
plot, a practice outbreak to pick its plan, troopers on the outbreaks, strikes on swarm knots, the gunship) wins 48,
every stage at least once, 44 of them with Laurel or Legend. No battle reaches the 60-minute safety cap; the median
lasts 14 minutes, the longest 48. `./test.sh balance` runs the pacing rules and a quick subset of the bots. What
changed from 3.0 and why: `docs/V3_DESIGN.md` section 16.

`java -cp build/test com.instantaxtion.zcs2.v2.Shots dir 1080 2340 3` takes the screenshots at another size.
Making a town from OpenStreetMap data on the desktop: see [`docs/MAP_DATA.md`](docs/MAP_DATA.md) (`OsmImport`, now in
`src/core` so the phone uses it too).

`build.sh` needs the Android command-line tools: on Ubuntu or Debian,
`sudo apt-get install aapt dalvik-exchange zipalign apksigner android-sdk-platform-23`.
The tests and `play.sh` only need Java 8 or newer. CI (`.github/workflows/build-apk.yml`) runs the tests and
builds the APK on every push (signed with the debug key).

## Building a release

**The version** is kept in one place, `Texts.VERSION` in `src/core/com/instantaxtion/zcs2/v2/Texts.java`. `build.sh`
reads it and writes `versionName` (3.0.2) and `versionCode` (major x 100 + minor x 10 + patch: 302) into the APK.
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
and `privacy-policy.md` (no data collected; the Internet permission is used only to fetch a place the player picks). The icons are drawn by
`tools/IconGen.java`.

**On the phone.** The app is full screen, portrait, and kept out of a camera cutout. It saves when put away. A crash
is written to the app's files and offered next time, to read, copy or share (nothing is sent by the app). The game
in progress, the settings and the progress file are in Android's backup (`res/xml/backup_rules.xml`,
`data_extraction_rules.xml`).

## Layout

```
src/core/com/instantaxtion/zcs2/v2/   the game (no Android code)
    Game, Play, Ui, MapView, MapArt     screens, input, drawing
    Rules                               every number and formula
    Sim, Field                          the battle: people, zombies, units, havens, hazards, abilities; distance fields
    Town, TownGen, ZcmMap, Maps         towns: the 4 m grid, buildings and classes, bridges, made-up towns, maps
    Scenario, Plan, Layout, SaveIO      a battle's setup, the player's plan, the plan on the town (walls, costs), saves
    Campaign, Progress                  the campaigns; results, unlocks and the progress file
    OsmImport, Places                   OpenStreetMap to .zcm (desktop and phone); fetching a place; the UK block
    Texts                               the version, What's new, help and credits
    Sfx, Mixer, Audio                   the synthesised sounds, the mixer, what plays when (reads the game only)
    World, Thumbs, Tutorial, Icons      the world map, town pictures, the first-stage tour, icons drawn in code
src/android/com/instantaxtion/zcs2/   the Android shell (MainActivity, GameView, AndroidGfx, ...)
desktop/src/com/instantaxtion/zcs2/v2/ tests, the desktop window, the screenshot tool, the balance bot
assets/maps/                           the bundled towns (.zcm, from OpenStreetMap)
assets/world/land.bin                  the world map's land (Natural Earth, simplified by the desktop's WorldGen)
docs/                                  the design (3.0, and 2.x), the mechanics research, map data and its license
```

The 1.x game (a country-sized sandbox) is in the git history: 1.9 is commit 3eaa9ed.
