# Zombie City Sandbox 2

The sequel to Zombie City Sandbox. The first game was one city and one outbreak, watched from above. This one is
a country at its real size: on the default Country map, 115 km across at 4 m a tile, a capital of about 1.2 million
people in 16-19 km of streets, five other cities of 150-450 thousand, fifty towns and two hundred and fifty villages,
farms, forests, rivers, a coast, interstates, railways and bridges, army bases, an air base, an airport, a naval
station and prisons, divided into states. Over four million people live in it (the State map, 82 km, about three
million; the Large country, 147 km, over five million, offered where the phone has the memory). Every street, block
and building is there, made as the camera or the simulation comes close. Start an outbreak anywhere and watch every
part of it respond, or take a place in the response at any level, from the President down to one police officer, or
try to live through it as one person.

**Download:** [`release/ZombieCitySandbox2.apk`](release/ZombieCitySandbox2.apk) (Android 5.0 and newer, targets
Android 16, about 1.2 MB: every picture and sound is made by code). It installs alongside the first game. What
changed in each version: [`CHANGELOG.md`](CHANGELOG.md).

## What's in it

- **Countries of their own.** Coast, River Valley, Highlands and Lake District, and now Islands (towns on islands
  off the coast) and Archipelago (a country of islands), linked by bridges or by ferries that carry refugees and the
  infection until they're stopped; Desert, Swamp and Frozen North, each with its ground, colours and weather (heat
  that rots the dead, fog, cold that slows them, frozen lakes). Suburbs and towns have curving streets, crescents,
  cul-de-sacs and ragged edges, old towns their own crooked streets; trains run through every city's central station;
  named landmarks (the Capitol, a stadium, a cathedral, twin towers, a university, a general hospital, a mall, a port,
  the longest bridge) can be tapped and are where some outbreaks start; power lines run from each station to the
  towns it feeds, and storms and blasts bring them down until engineers mend them.
- **One camera from a street corner to the whole country.** Pinch to zoom. Close in, every person, car and
  shot, and buildings that stand up and lean as you pan. Further out, people become dots. From high up you see
  the infection as a red stain over the map, hordes on the march, refugee columns on the roads, formations as
  unit symbols with arrows and front lines, state borders and the towns' populations.
- **Map layers** (the Map tool): infection, utilities (power, water and phones for every town), supplies
  (ammunition, food and fuel at each depot and station), public trust and fear, forces and fronts, where people
  died, and the peak of the infection.
- **Millions of people, simulated two ways.** Everyone indoors is counted by the sector (256 m squares). Where
  something is happening (the dead near the living, police and soldiers, or the camera), the counts come out as
  individuals; when it's quiet they fold back in. Every sector with anything going on is simulated every second,
  watched or not; quiet districts sleep until something comes near.
- **A normal day.** By day a town's people are at work, school and in the centre, at night at home, so an outbreak
  at 3 pm hits the offices and one at 3 am the homes. Wherever you look at street level the city is going about its
  day: cars driving between buildings and through (busiest in the centre and at the rush hours), parked cars along
  the kerbs, city buses on their lines, passenger trains, police patrols round each station's district, officers
  and patrol cars in the station yards, sentries, fence patrols and drill at the bases, and people walking to work,
  the shops or home, some in families and groups. When the dead come, cars flee, jam and are left in the road,
  alarms go off and draw the dead, crowds trample. All of it is drawn from the counts and folded back into them.
- **Forces at every level.** Police wait at their stations as numbers and come out as squads when sent. The army
  moves as formations on the national map (infantry and armoured battalions, artillery batteries, marines,
  National Guard brigades) and holds ground; where nobody is watching, fights are settled by the numbers. Outside
  help arrives by the interstates as the alert level rises.
- **Air and emergency services.** Transport helicopters fly squads into fights no soldiers are near, pull out
  soldiers cut off from their vehicles and lift people out of streets the dead hold (and take your orders: air
  assault, lift out). Ambulances and paramedics bring the hurt and the bitten to hospital, and with the bitten the
  infection, until the mayor (or you) stops them. Firefighters get down and hose the fire, and the engine pulls out
  when the dead come. Police man the checkpoints of a quarantined town (turning people back, holding the bitten),
  escort the road out of a town being evacuated, and go in with a bus for people trapped among the dead. Coast
  guard boats come in to the shore, aid agencies drive convoys to the refugee camps, engineers drive out and build
  barricades, walls and forward bases over time (or blow a bridge) and the dead can stop them. Martial law seizes
  vehicles, each strain changes how the forces fight, and civilian flights carry the infection to other cities until
  the President closes the airport. Each has a switch in content.ini's `[rules services]`.
- **Officers and soldiers who think.** Each one weighs fighting, cover, falling back, pulling back when wounded,
  reloading in cover, searching and the rear guard, with their own nerve (training, rank, a commander near, losses,
  the odds, ammunition): they break and run, and rally. Police, the army and SWAT fight by their own doctrine, and
  squads bring combat medics, commanders, marksmen on the rooftops, K9 handlers whose dogs find the hidden bitten,
  traffic officers who take a junction and direct it (holding the other way, waving convoys and sirens through,
  turning the town's cars back in a quarantine) and drone operators.
- **Time.** An hour passes every minute at 1x. Fast-forward at an hour, six hours or a day per second through
  weeks of a campaign. Seasons and weather: the cold slows the dead, the heat rots them, rain and fog shorten
  sight, snow lies on the ground.
- **The dead.** They chase what they see, follow the scent of the living round buildings, drift towards people
  and lights, break into buildings, and gather into hordes that march across the country. New strains appear as
  the days pass.
- **Play as anyone** (chosen on the New Game screen; the AI runs everything else):
  - *God*: every tool. Paint the dead (up to a quarter of a million at a stroke), place any unit, vehicle or squad
    in the game's content, build defences and the ground itself, strike, order anyone, drive any vehicle or take
    over any person, change the rules, decide everything.
  - *President*: alert level (up and down), martial law and mobilisation (declared and lifted), curfews, quarantines, evacuations, air strikes,
    artillery, bridges, and every formation, or hand the army to the AI general ("Let the general command" in the
    Order tool) or release single formations to it (and take them back) from a formation's sheet.
  - *Military commander*: the formations, air strikes, artillery and bridges, with the same hand-over to the
    general; the civil government decides the rest.
  - *Incident commander*: one city's police and the soldiers sent there, its evacuation, and asking for the army (the army comes when you ask; on the coast your goal is your own city).
  - *Precinct commander*: one police station; send its squads out and move them, cordon the district's edge,
    evacuate it. In a campaign your goal is your own district and its station: the other stations leave its calls
    to you.
  - *Squad leader*: one squad; tell it where to go (in a campaign: put down sixty of the dead and keep it alive).
  - *Police officer*: one officer with a patrol following; move with the stick, you shoot by yourself, with the
    survivor's shove and a baton, weapons, tap-to-aim and cars (in a campaign: get to the scene of four 911 calls
    and live).
  - *Survivor*: one person at street level. Move with the stick (all the way to sprint, on your breath); hide in a
    building and barricade the door so the dead must break it in; search buildings (once each: homes, shops,
    police stations and hospitals hold different things, and a street runs dry) for food, water, medkits, tools,
    fuel and guns; keep fed, watered and rested; shove the dead off, or use a bat or crowbar; carry several weapons,
    each with its own rounds, and tap to aim when you want to choose; drive a parked or abandoned car on what's in
    its tank (the dead mob a slow one); take up to three people with you, who follow, stay or carry, and can be
    bitten and turn. A card shows your needs, your weapon and the nearest safe place; the Kit holds the rest. Get
    to the army base, an evacuation point, a survivor settlement (and join it) or the boats on the shore.
- **Stakes (Easy, Normal, Hard).** Orders cost money, fuel, shells, reserve units, air strikes and trust, shown before you confirm; when something runs out its orders are refused. Decision cards at key moments (send everything or keep it quiet, seal a town with healthy people inside, blow a bridge with refugees on it, the last reserve, martial law, evacuate early or late, the bomb) change the game and are remembered by the news days later. Towns fall and stay fallen, veterans are mourned by name, low trust brings riots and resignations and can remove the President. A scorecard, objectives with deadlines, waves building to a final push on the capital, a daily report, a grade, and game over screens with Try again and Another role. On by default (Normal); Off gives the old open sandbox. A recorded input (Actions.STAKES), so golden games and old saves are unchanged.
- **Scenarios and campaigns.** Sandbox starts: an open country, a lab leak, a crashed airliner, a prison riot, a
  summer festival, a ship in the port, somewhere random. Campaigns: hold the capital for 30 days, evacuate the
  coast, retake a fallen state, protect the capital from hordes of tens of thousands. A campaign's progress (and
  the days left) is a line under the top bar and a section of the pause menu. Survival: as a survivor or on patrol
  as an officer.
- **Hold the base.** A mode of its own (Custom game, Hold the base): a police station, a farm, a mall, a prison, or
  any kind of place (a town square, a compound, a farm, a police station, a mall, a prison, an island) picked on the
  map. A budget of supplies and a few defenders (police, soldiers or armed survivors, by the place); walls,
  barricades, gates, sandbags, razor wire, machine-gun nests, watchtowers (further, steadier shots), floodlights and
  the generators they need, ammunition crates and medkits, each for its price. Waves of the dead come from the
  edges, bigger each time, from more sides, with runners, dogs, brutes and giants among them; the next one's
  direction and countdown are shown while you build, and nights are harder (nobody aims well in the dark outside a
  lit floodlight). Between waves: repair, send scavengers out (some don't come back), take in survivors and arm
  them, and tell the defenders to hold the walls, fall back to the keep or sortie. Survive 8, 10 or 12 waves, or
  play endless for a score; the report has the base's own section. Every order is a recorded input, so a game
  replays and saves exactly (`Base`, `BaseScreens`).
- **Director mode.** Every game records what the player did and where the camera looked; save a replay from the
  pause menu (a few kilobytes) and it rebuilds the whole outbreak from its start, exactly, and you can take over
  when it ends. A timelapse plays the country back hour by hour. Under a replay, a scrubber goes to any moment
  (snapshots kept as it plays make going back quick, and it still comes out exactly the same), with back an hour,
  pause, step and speed; camera keyframes make a smooth path the view glides along, saved with the replay as a
  director's cut.
- **Clips.** From the replay bar, Clip exports a stretch (a minute to twelve hours of the game, from where the
  replay is) as numbered PNG frames and an animated GIF, at a chosen width, frame rate, length and shape (wide,
  square, or the screen's), along the camera path or the view as it is. It is drawn in the background from a copy
  of the replay, with a progress bar and Cancel; the replay itself stays exactly where it was. On a phone the clip
  is kept in the app's files, Share GIF sends it, and Save to Pictures puts it in the photos (through the media
  store from Android 10; on 5-9 the public Pictures folder). On a desktop it goes to a folder (`clips/` in the
  game's data, or `-Dzcs2.clips=dir`).
- **Shared worlds.** A challenge code (map size, terrain, seed, scenario, role), shown on the New Game screen
  and in the pause menu, can be typed in to play the same game. Your best for each code (fewest lives lost,
  fastest containment) is kept and shown.
- **Modding.** Make your own scenarios in the editor, on any map (a national one from a challenge code too):
  where it starts and how many, more outbreak points, squads and defences put down on the map, the rules sheet,
  the strain, goals of your own (survive N days, keep a town above N%, kill all the dead, keep losses under N), and
  triggers ("after 3 hours, a horde of 2,000 here"; "when the capital has 1,000 dead, an air strike"; "when the
  power station is lost, a storm"; a formation sent; a message), which fire the same way in every replay.
  Settings, Mods imports a `content.ini` from the phone (checked first: a mistake is shown with its line), shares
  the one in use, or goes back to the built-in one.
- **Readable at every scale.** Everything on the map is sized for the phone's screen (people, vehicles, unit
  symbols, labels with outlines), crowds glow where they're thick, and labels don't pile on top of each other. Tap
  anyone or anything: names, ranks, ammunition, orders, a formation's strength
  and losses, a town's people, the dead and its power. The radio log keeps the whole story, thousands of messages, each said once (tap one to go there).
  The after-action report has a timeline, the turning point, the numbers, where people were lost (in their homes,
  on the roads, to hordes, to our own guns, in fires), the best fighters, what happened, the fallen, and your best
  for the challenge.
- **Sound, all made by code.** Guns near and far, blasts, shells whistling in, screams and the dead's groans,
  police and fire sirens (rising and falling as they pass), engines, tank tracks, helicopters and jets, car
  alarms, the radio. Under them the place: a town's hum, wind, birds by day and crickets at night, rain and
  thunder, fires, a panicking crowd, a horde's rumble, a fight a few streets away. Everything is placed left or
  right and quieter the further out you zoom. The score changes with what's happening (calm, tension, battle,
  aftermath, the strategic map) and cross-fades between them.
- **Settings for everyone.** Mono sound, captions for important sounds (with an arrow to where they came from),
  vibration on blasts and bites, screen shake, effects level, a 30 fps battery saver, place and unit name tags,
  and a colour-blind-safe palette for the dead, the living, police and army. On a phone that can't keep up, the
  game lowers its own detail a step at a time (effects, then 3D buildings and people in detail) when frames stay
  under 20 a second; Settings, Auto detail turns that off.

## Controls

New to it? **Learn to play** on the menu (offered the first time the game opens, and in Settings and Help) is a
short guided game on a small country of its own. Each step rings the control it means with a line or two of help
and waits for you to do it: moving and zooming from a street to the whole country, tapping to look, painting the
dead, placing police and ordering a squad, an aimed and confirmed air strike, fast-forward and how it slows down for
big events, the map layers, the roles, the numbers and the report. Skip and Back move between steps, the cross stops
it, and the menu picks it up where it left off. The first time each tool is picked a one-line tip says what it does
(Settings: First-time tips).

Drag to move, pinch to zoom, tap to look. The **Build** tool puts down barricades, walls, sandbags, razor wire,
machine-gun nests, ammunition crates, medical kits and command posts (God also lays roads, builds houses, clears the
ground and puts people on the street); the **Clear** tool drags the dead away or clears wrecks, blood, barricades,
everyone, or a town's dead. In the **Order** tool a squad can move, follow a route, fall back, hold a cordon line,
clear an area or escort someone, with a stance (hold fire, normal, aggressive) and mount up; formations attack,
defend, screen, withdraw or dig in; God can send any vehicle (go, orbit, attack an area, return; a transport
helicopter flies an air assault or lifts people out) or take the wheel, and take over any person (Control on their
sheet). The Build tool also sends the engineers (a wall, a forward base, a bridge blown), and the Town tool closes
the airport, opens an escorted corridor and decides whether ambulances take the bitten to hospital. **Rules** on the New Game screen and in God's pause menu set the
dead's speed and infection, the forces' strength, civilians, fleeing, outside help, the weather and the time of
day. Every one of these is recorded, so replays stay exact. The tools are along the bottom (down the left side when the phone is
sideways); each says in a line above its options what a tap does. The **Map** tool switches the national map's
layers, and its first button jumps out to the whole country and back (on a tall phone the country fills the
screen's height and can be panned sideways); the minimap jumps too. Strikes are aimed,
then confirmed. Red arrows at the map's edge point to the biggest fights out of view. The **?** button explains the
marks on the map. Top right: pause and speed (1x to 16x, then fast-forward). The menu button (or the phone's back
button) pauses, and the back button also cancels a load in progress. The officer and the survivor can't
fast-forward (the speed button goes round 1x to 16x), but while none of the dead are near, Skip ahead runs time on
as fast as the phone can and stops by itself when they come close; when the phone can't keep up with a fast-forward speed, the
button shows the rate it really reaches ("~15h/s"). The game saves itself every three minutes of play and whenever
the app is paused. On a desktop: the mouse is a finger, the wheel zooms, space
pauses, 1-8 set the speed, M toggles the map, Esc is back.

## Building and testing

The game is plain Java with no libraries and no game engine.

```
./test.sh              # the test suite, on a desktop JVM
./test.sh --ui         # plus a scripted run through the interface, saving screenshots to build/uishots
./build.sh             # the signed APK, into release/ZombieCitySandbox2.apk
./play.sh              # the game in a desktop window
```

The suite takes four to five minutes on two cores. `ScaleProbe` measures the real-scale maps (memory, new-game
time, the step, the active set, fast-forward), `NationView` draws one at every zoom and flies across it, `VarietyShot outDir [preset] [seed]` shoots a
preset's country, capital, central station, suburbs, towns, ferries, landmarks and power lines at every zoom.

`build.sh` needs the Android command-line tools: on Ubuntu or Debian,
`sudo apt-get install aapt dalvik-exchange zipalign apksigner android-sdk-platform-23`.
The tests and `play.sh` only need Java 8 or newer. CI (`.github/workflows/build-apk.yml`) runs the tests and
builds the APK on every push (signed with the debug key). See "Building a release" below for the release build.

Headless tools (run from the repository root, with `build/test` on the classpath): `SurvivalBot [seeds] [size] [days]`
(a scripted survivor against an idle one: how often each reaches safety), `Probe` (an outbreak of any
size, printing the numbers; `STRAT=days` then fast-forwards, `OVERLAP=1` counts vehicles standing on each other), `Shot` (the world at five zooms), `UiShot` (the
interface driven by scripted taps; `UiShot dir 1080 2400 2.75` shoots a phone in portrait, `UiShot dir 2400 1080
2.75` sideways, and `UiShot dir 1080 2400 2.75 director` walks the roles, campaigns, editor, layers, the hand-over
to the general, the timelapse and replays; `UiShot dir 1080 2400 2.75 survival` the survivor's card, Kit, a
building, a car and companions; `director14` the editor's tabs, a scripted game, the replay's scrubber, camera
keyframes and path, a director's cut and a content.ini import; `tutorial` every step of the guided game, done by
scripted taps, and the first-time tips; `clip` a replay's stretch exported from the clip sheet, with the GIF), `ServicesShot dir [size] [seed] [scenes...]` (the
air and emergency services in action, each shot to a PNG: assault, lift, ambulance, fire, boats, checkpoint,
corridor, rescue, engineers, aid, flight; a size of 8192 or more is a national map).

`tools/balance.sh 5000,20000,50000,100000,250000 8 28672 30 2` plays each outbreak size on many seeds in
fast-forward and prints the spread of outcomes (days to contain or fall, share of the country lost, losses); every
run goes to `build/balance.csv` (a run counts as lost when a third of the country's people are gone). At the time of
writing (8 seeds each, the Country map, 30 days): 5,000 dead are put down in about two days; 20,000 in five to nine
days (1% of the country lost); 50,000 become wars of about two weeks, all won, with about 5% lost; 100,000 take
about three weeks (10% lost); 250,000 are fought for most of the month (15% lost) and are not always over by its
end. The test suite checks the bands on the State map (3,000, 50,000 and 200,000 dead). The army answers every size with the same mix of formations, sized to what is reported, up to what the
country can field, so a bigger outbreak is always longer, costlier and more often lost. Once it's over the alert,
curfews, shelter orders and evacuations come down, outside units go home and people return to their towns.

The game draws with Android's Canvas by default. Settings has "Renderer (next start)": choosing GPU (OpenGL ES
2.0, experimental) takes effect when the app next starts. On its first frame the GPU renderer draws a test pattern
and reads it back; if that fails, or GL reports an error in the first frames, it switches to Canvas for good and
says so. The GPU renderer has only been compiled, not yet run on a real phone.

## Building a release

**The version** is kept in one place, `Texts.VERSION` in `src/core/com/instantaxtion/zcs2/Texts.java`. `build.sh`
reads it and writes `versionName` (1.4) and `versionCode` (major x 100 + minor x 10 + patch: 140) into the APK; the
manifest has neither. For a new version: change `Texts.VERSION`, put its notes at the top of `Texts.NOTES` and
[`CHANGELOG.md`](CHANGELOG.md) (a test checks the three agree), and build.

**The platform.** The app targets Android 16 (`targetSdkVersion` 36) and runs from Android 5.0 (`minSdkVersion` 21).
It compiles against API 34: `tools/fetch-platform.sh` downloads that platform's `android.jar` from Google's SDK
repository (checked against its SHA-1 and SHA-256) into `sdk/`, which isn't committed, and `build.sh` uses it from
then on. Debian's `aapt` can't read the API 35 and newer jars (they store their resource table in a newer form), so
34 is the newest this toolchain can compile against; that doesn't hold the app back, since the target is what
decides how Android treats it. Without the download `build.sh` falls back to the `android-23` package and leaves out
the manifest's newer attributes (the round icon for Android 7.1, Android 12's backup rules, Android 13's back
callback opt-in, the game category and the resize flags); that APK still installs and runs everywhere. To compile
against API 35 or newer you would need Google's own build tools (`aapt2` and `d8` from build-tools 35+) in place of
the Debian packages. The source calls newer Android only by reflection (`Compat.java`), so it compiles against 23
or 34 alike.

**Signing.** `build.sh` signs with the release key if it finds one, and otherwise with the debug key in
`keystore/debug.keystore` (committed on purpose, so CI and test builds work; it says so loudly). Make the release
key once:

```
tools/make-release-key.sh     # writes ~/.config/zcs2/release.jks and release.properties (its random password)
RELEASE=1 ./build.sh          # RELEASE=1: fail rather than fall back to the debug key
```

`build.sh` looks for the key's properties file in `$RELEASE_PROPS`, then `keystore/release.properties`, then
`~/.config/zcs2/release.properties`. Keystores and properties files are in `.gitignore`: never commit them, never
paste the password anywhere. **Keep the key safe and backed up**: copy both files (`release.jks` and
`release.properties`) to two safe places off the build machine (a password manager, an encrypted drive). Every
update must be signed with the same key: Android won't install an update signed with another one over the
installed app, and Google Play won't accept it, so a lost key means the app can never be updated under its name
again, and a leaked one lets someone else sign "updates". If you publish on Google Play, enrol in Play App Signing:
Play then keeps the key that signs what users download, and the key above becomes your upload key, which Play can
replace if it's lost. An APK signed with the release key can't be installed over one signed with the debug key (or
the other way round): uninstall the old one first (Android's backup, if it is on, keeps the saves).

**The store.** [`store/`](store) holds what a store listing needs: `icon-512.png`, `feature-graphic-1024x500.png`,
phone screenshots at 1080 x 2400 (`screenshots/`), `short-description.txt` (80 characters), `full-description.txt`
and `privacy-policy.md` (no data collected, no network: the app has no Internet permission). The icons and the
feature graphic are drawn by `tools/IconGen.java` (`javac -d build/icongen tools/IconGen.java && java -cp
build/icongen IconGen`), the screenshots are picked from `UiShot dir 1080 2400 2.75` (a phone in portrait: play, an aimed strike, a sheet, the city, the infection layer, the report, the radio log, the menu).

**On the phone.** The app keeps itself full screen and dark from the first frame (a launch screen of the icon on
the game's night colour; Android 12 and newer show the adaptive icon), out of a camera cutout, in any orientation
without restarting. It saves when paused; if Android closes it with a game open (or it is swiped away), the next
start asks "Continue your game?". When Android is short of memory the game drops its street chunks and painted
pictures (made again as needed). A crash is written to the app's files and offered next time, to read, copy or share
(nothing is sent by the app). A full phone doesn't spoil a save: the new one is written beside the old and only then
put in its place, and the game says the storage is full. Phones with less than 240 MB of heap start on the State
map. Saves and settings are in Android's backup (`res/xml/backup_rules.xml`, `data_extraction_rules.xml`).

## When something goes wrong

If something goes wrong in a frame the game doesn't close: it saves (unless the world was in the middle of a step),
says what happened and offers the menu. A save that can't be read is renamed to `.bad` and no longer offered.
Replays copied into the app's files as `.zcr` appear in the replay list.

## Changing the game: content.ini

Every person, weapon, vehicle, zombie type, squad, formation, scenario and the simulation's balance rules are
defined in [`assets/content.ini`](assets/content.ini), not in code. Add a section to add a type. A scenario can
set its role (`role = officer`), its season (`season = 355`), and start anywhere (`origin = xy:0.4,0.6`), and
carry what the editor makes: `points` (more outbreak points), `place` (squads and defences), `rules`, `strain`,
`goals = days:7; keep:0:50; cleared; losses:5000` and triggers, one a line:

```
trigger.1 = time:180 -> horde:0.40,0.62,2000
trigger.2 = dead:0:1000 -> strike:0.5,0.5
trigger.3 = lost:12 -> weather:4
trigger.4 = falls:3 -> send:0.45,0.5
trigger.5 = time:30 -> message:Reports of the dead in the hills
```

The data the map makers use is there too: `[names]` (places, people, callsigns), `[building]` (each kind's name,
roof colours on today's and national maps, pitched or flat, lit at night), `[preset]` (a map preset's terrain
and the numbers that shape it, and on national maps its biome, offshore islands or a country of islands; add one with
index 9 on), `[landmark]` (the named places of a real-scale country: name, building, which places get one, the
districts and distance from the middle it likes, its layout), `[origin]` (where an outbreak can start: a built-in start,
or any kind of facility) and `[outside]` (the formations national mobilisation sends). These are kept out of the
rules' fingerprint, and the built-in file makes exactly the maps the code made before. A `content.ini` without one
of them keeps the built-in one. Mistakes are reported with the line and section.

## Layout

```
src/core/      the whole game, platform-free (simulation, rendering through Gfx, interface, audio synthesis)
src/android/   the Android shell: activity, view, Canvas drawing, AudioTrack, files, settings, text input
desktop/src/   the desktop shell, tests, probes and screenshot tools
assets/        content.ini
docs/          DESIGN.md (how it works and why) and the first game's design brief
```

See [`docs/DESIGN.md`](docs/DESIGN.md) for how the simulation works, and how it answers the lessons of the
first game.
