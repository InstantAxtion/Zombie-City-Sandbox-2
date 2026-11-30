# Zombie City Sandbox 2, version 2.3: design

> Superseded by [`V3_DESIGN.md`](V3_DESIGN.md) (version 3.0 is a different game). Kept for the history of 2.x.

Version 2.0 is a new game written from scratch. It has one mode: **outbreak containment**. You get a real town
(from OpenStreetMap) or a generated one, a budget and a few minutes' warning. You plan your defenses, then watch the
outbreak spread in real time and react. You win by keeping people alive: getting them out of town or into safe
zones, and stopping the infection before it gets out.

This document is the spec. Phase 1 was 2.0; Phase 2 was 2.1: checkpoints, snipers, quarantine fences, ammunition and
resupply, reinforcements, safe zones with guards and a bus, ten missions with goals and events, a balance pass with a
bot, and the slow field rebuilds spread over several steps. 2.2 added progression (section 6a). **2.3 (this release)
is polish** (section 7a): sound, vibration, the world map, a clearer map, motion, the tour, accessibility.
2.2's progression (section 6a):
missions in order, tools and quick game towns unlocked by stars, and force upgrades bought with command points.
Later phases are listed at the end.

## 1. Core loop

```
 pick a mission or quick game ─▶ PLAN (budget, place, pick patient zero) ─▶ START
        ▲                                                                       │
        │                                                                       ▼
   DEBRIEF (lives saved, evacuated, infected, score, stars) ◀── LIVE (watch, order, call in help, alarm)
        │
        ▼
   PROGRESS (stars open missions, tools and towns; stars buy force upgrades for the next game)
```

One game is 5 to 15 minutes at 1x. Every game ends in a debrief with a score, so there's always a "one more try".

## 2. The town

* **Real places.** `.zcm` files (the compact vector format from 1.9, unchanged) made by `OsmImport` from
  OpenStreetMap: roads by class, buildings, water, rivers, parks, railways, bridges, place names. Bundled: Mystic
  (Connecticut, USA), Kinsale (Ireland), Lindau (Germany). Credit "© OpenStreetMap contributors" is shown on the town
  picker, in the corner of the map while playing, and in Help. See `docs/MAP_DATA.md`. Only US, Irish and German
  towns are bundled or generated; no British towns (a test checks).
* **Generated towns.** `TownGen` writes the same vector format from a seed: a main street, a grid of blocks with
  houses, a river with bridges, a park and a few landmarks. Names are US style ("Cedar Point", "Birch Landing").
* **Play area.** A mission plays a square crop of the map (1.6 to 3.8 km). The crop is rasterized once into a
  **4 m grid** (`Town`): road, ground, park, building (solid), water (solid), bridge. Exits are found where roads
  cross the edge of the area.
* **Population** is spread over buildings by footprint × levels, capped by the mission (1,000 to 5,000 people).

## 3. Planning phase

The clock is stopped. A bottom sheet lists the mission's tools (only those it allows and the player has unlocked) in
a grid of four, each with its cost and a bar in its color, plus Patient zero and Undo; after them, greyed, the
mission's tools not unlocked yet, each with a padlock and the stars it takes (a tap says how many more). Tap a tool, then tap the map. Tap a placed item to see
what it is and remove it (full refund while planning).

| Asset | Cost | What it does |
|---|---|---|
| Police squad (4 officers) | $400 | Holds a post, shoots zombies within 25 m. Cheap, fragile. 40 rounds each. |
| Army squad (6 soldiers) | $1,000 | Holds a post, shoots within 40 m, accurate and harder to bite. 90 rounds each. |
| Sniper team (2 marksmen) | $700 | On a rooftop near a street. 90 m, sees over roofs, slow fire, quieter shots, can't be reached or moved. 30 rounds each. |
| Roadblock | $150 | Barrier across a street: zombies can't pass until they break it (people can). |
| Quarantine fence | $50 per 10 m | A line drawn with two taps (up to 60 m): closed to everyone. Only a crowd of zombies wears it down. |
| Checkpoint (3 officers) | $500 | At an exit: screens everyone leaving there, stops the infected. Slows the way out. |
| Safe zone | $700 | A shelter for 250 people with 3 guards (and 1,500 rounds for them) and a bus out of town. |
| Supply point | $400 | Units within 30 m refill their rounds from its stock (2,500). |
| Patient zero | free | Where the outbreak starts: reported (missions), your pick, or unknown (quick game). |

Squads, snipers, supply points and safe zones can't be planned within 150 m of a known patient zero, and fences can't
end within 60 m of it (the first cases are already there), so the outbreak can't be smothered before it starts. A
checkpoint snaps to the exit nearest the tap (within 70 m); a sniper team snaps to the middle of the roof cell; a
fence can't come within 24 m of an exit (that's a checkpoint's place). Patient zero is a few zombies plus twice as
many people already bitten nearby, who don't know it yet.

## 4. Live phase

A fixed-step simulation: **16 ticks per real second at 1x, each tick 0.25 s of game time** (game time runs 4x
real time at 1x). Speeds: 1x, 2x, 4x and pause.

### Spread model

* **Contact infection.** A zombie within 1.2 m of a person attacks every 1.5 s. A bite lands with a chance by
  target: civilian 70%, police 35%, soldier and marksman 15%. Zombies can tell who is already bitten and leave them be.
* **Incubation.** A bitten person turns after 40 to 90 s of game time. Until then they look and act like everyone
  else: they keep fleeing, and they carry the infection into crowds, safe zones and out of exits. This is what makes
  the outbreak spread and what makes containment hard.
* **Zombies** wander slowly (0.8 m/s). They see people within 30 m (with a clear line) and chase them (3.1 m/s),
  giving up when they stop gaining. Out of sight they follow the "scent" of civilians who are staying put (2 m/s): a
  breadth-first field over regions (the connected open cells of each 16 m square, linked where they touch),
  stepping cell by cell inside a region. Squads at their posts give off no scent: zombies find them by sight or by
  their gunfire. Gunfire draws zombies within 120 m (snipers' 50 m) to where it was heard.

### Civilians

* **Calm**: wander near home.
* **Alerted** (notices a zombie within 18 m, half the time per look unless it's within 6 m; sees panic within
  12 m; hears gunfire within 80 m, a sniper's within 30 m): **flee** to the nearest open exit or safe zone along a
  distance field on the 4 m grid, steering away from the nearest zombie. Running (3.2 m/s) lasts a minute; tired
  people walk (1.8 m/s).
* **Town alarm** (live, free, once, from 3 minutes in when the outbreak is confirmed): everyone walks (1.5 m/s) to
  the nearest exit or safe zone. It empties the town, but carries the bitten out with everyone else.
* **Evacuated** at an exit: counted as saved. An infected person who leaves is a **breach**, unless a checkpoint
  stops them.
* **Queuing** at a checkpoint: they wait in line (still able to be bitten, and still turning) until screened.
* **Sheltered** in a safe zone (up to its capacity). A full zone closes. An infected person who reaches a zone turns
  there later; zombies inside a zone bite the sheltered (one every 2 s) unless guards, soldiers or police are within
  the zone. A zone with nobody left is **overrun**.

### Police, army and snipers

Squads hold a post in formation, shoot the nearest zombie in range with line of sight (sampled on the 4 m grid;
snipers see over roofs), and can be bitten. Each shot uses a round; a unit with none can't shoot. Tap a squad to
select it (its card shows who's left and its ammunition), tap the map to send it there (a distance field from the
post, worked out over a few steps while the squad waits). Fire is noisy: it alerts civilians and draws zombies, so
a well placed squad is also bait. A squad below a quarter of its rounds is reported and marked with an amber dot.

### Ammunition and resupply

* **Supply points** (planned) refill units within 30 m, 6 rounds a second each, from a stock of 2,500.
* **Supply trucks** (live, $200, from a squad's, checkpoint's or zone's card): a truck drives from the nearest exit
  along the exit field to the squad, hands out 800 rounds to every unit within 40 m, and drives back out.
* **Safe zones** keep 1,500 rounds for their own guards.

### Reinforcements

Police, army and sniper teams bought live are **reinforcements**: they arrive after a delay (police 45 s, army 90 s,
snipers 60 s of game time). Squads come in at the exit at the end of the way out from where they were sent (or the
nearest open exit) and walk there; snipers are flown onto the roof. A flag with a countdown marks each one on the
way. Missions can also send help free (an event).

### Checkpoints

A checkpoint stands at an exit with 3 officers (a squad that holds and shoots, but can't be moved). Anyone reaching
that exit joins the line. The staff screen one person every 15 ticks divided by the staff left (1.25 s of game time
with all 3, about 48 a minute; slower as they fall); an infected person is stopped (95%) and taken away, the rest leave. Lines form when
crowds arrive at once (after the alarm). If the staff are all lost the checkpoint is **overrun**: the line goes on
its way and the exit is open, unscreened. A safe zone's bus is screened too if it leaves through a checkpoint.
Checkpoints are the main answer to breaches.

### Roadblocks, fences and raised bridges

A roadblock marks road cells within 7 m as a barrier with 600 hit points: solid to zombies, open to people. Zombies
next to it batter it down. A quarantine fence marks a 4-connected line of cells solid to everyone; zombies pushing on
it add pressure each step, and only a crowd (3 or more at once) does damage (1,200 points). Zombies route around
barriers when there's another way, so blocks shape the outbreak; fences also reroute people, squads and vehicles. A
mission can raise a bridge: open cells within a radius become solid for a time or for good.

### Safe zones

A safe zone shelters 250 people. It has **3 guards** (a squad that holds at the zone and refills from the zone's own
rounds) and a **bus** (60 seats, 12 m/s): when 60 are waiting, or at least 10 have waited half a minute, it fills up
(carriers board at random), drives along the exit field to the nearest exit, unloads (screened if that exit has a
checkpoint), and comes back. Room it makes reopens a full zone. The map shows each zone's count and a fill bar; its
card shows the guards, the bus and how many it has taken out.

### Mission events

A mission can list events at set times. Each has news when it happens and (optionally) a warning a minute before;
the next one shows as a chip under the top bar from two minutes before, and the brief lists them all.

| Event | What happens |
|---|---|
| Bus | A bus pulls in at a stop: n passengers get off, m of them bitten (they turn in 25 to 75 s). |
| Bridge | Open cells within a radius become solid (a raised span) for a time, or for good. |
| Road closed | The nearest open exit closes (its checkpoint's line goes elsewhere). |
| Money | The budget grows. |
| Outbreak | New cases: n zombies and 2n bitten nearby. |
| Help | A free squad (police or army) arrives at an exit and walks to a spot. |

### Mop-up

When nobody is left in town (everyone out or sheltered) but squads are still standing, the game goes on: the player
can hunt the zombies left to contain the outbreak, or end the operation. With no squad left, it ends there.

## 5. Win, loss and scoring

The game ends when: the outbreak is **contained** (no zombies, no infected anywhere, none waiting in a zone or a bus,
and no outbreak events still to come), or **no one is left to save and no one to fight** (no free civilians, no
infected, no units), or the **mission clock** runs out, or you end the operation.

* **Lives saved** = evacuated (healthy, by foot or bus) + sheltered (in zones that held) + free civilians still in
  town if contained. Infected stopped at checkpoints are not counted as saved.
* **Score** = 10 per life saved + 2,000 if contained + 1 per $10 unspent − 100 per breach − 50 per unit lost.
* **Stars**: each mission sets the share of the population saved for 1, 2 and 3 stars, the breaches allowed (more
  caps it at one star), which star also needs containment (`containStars`: 3, 2 or none) and, optionally, a breach
  cap for 3 stars (`breaches3`). One star or more is a win. The brief and the debrief show the targets.

## 6. Missions

Ten curated missions, each: town and play area, population, budget, allowed tools, patient zero, clock, targets,
breaches allowed, events and a short brief. Towns: five generated US towns, Mystic (twice, different crops), Kinsale
and Lindau (twice).

| Mission | Town | People | Budget | Clock | Tools | Events | Stars (saved, goal) | Breaches |
|---|---|---|---|---|---|---|---|---|
| 1. First Response | Cypress Junction (generated, 2 km) | 1,500 | $3,000 | 30 min | police, roadblocks, checkpoints | | 50 / 85 / 95%, ≤15 breaches | 15 |
| 2. County Line | Cedar Point (generated, 14 exits) | 2,000 | $5,500 | 30 min | police, roadblocks, checkpoints, zones | | 50 / 75 / 80% + contained, ≤3 breaches | 10 |
| 3. River Crossing | Mystic, 3 km | 2,500 | $6,000 | 30 min | all but fences | | 50 / 84 / 95% + contained | 70 |
| 4. County Fair | Birch Landing (generated) | 2,500 | $6,000 | 30 min | all | bus of 45 (14 bitten) at 8:05 | 50 / 80 / 90%, ≤30 breaches | 150 |
| 5. Harbor Lockdown | Kinsale, 2.6 km | 2,000 | $5,500 | 30 min | all | new cases at 8:09 | 50 / 70 / 80%, ≤30 breaches | 40 |
| 6. Drawbridge | Mystic, 2.4 km round the bridge | 2,500 | $6,000 | 30 min | all | drawbridge up 8:06 to 8:16 | 50 / 84 / 90% + contained | 120 |
| 7. Second Wave | Spruce Rapids (generated, 28 exits) | 3,000 | $6,500 | 35 min | all | $2,500 at 8:08, new cases at 8:10 | 50 / 75 / 80%, ≤25 breaches | 70 |
| 8. Island Town | Lindau, 2.8 km | 3,000 | $6,000 | 35 min | all | free army squad at 8:08 | 50 / 78 / 84% + contained | 15 |
| 9. Lake Festival | Lindau mainland, 2.4 km | 4,000 | $7,000 | 35 min | all | shuttle (40, 10 bitten) at 8:04, road east closed at 8:08 | 50 / 75 / 80%, ≤50 breaches | 80 |
| 10. Last Stand | Oak Lake (generated) | 3,500 | $7,000 | 40 min | all | free army 8:05, bridge up for good 8:10, new cases 8:13, $3,000 at 8:15 | 50 / 75 / 80% + contained | 40 |

**Quick game**: any town (bundled, imported or generated with a seed), area size, population, budget, patient zero;
every tool, no events.

Personal bests (score, stars) are kept per mission, in the progress file (section 6a).

### Balance

Measured with a bot on the desktop (`Bot`, `Balance`; `./test.sh --balance [seeds]`), which plans and plays through
the same commands as the screen, using only what a player can see:

* **Nothing**: places nothing, does nothing.
* **Basic**: two squads near the outbreak, the alarm as soon as it can be sounded.
* **Good**: a sound plan left to play itself: a ring of squads just outside the 150 m line, roadblocks inside it,
  checkpoints on the three exits nearest the outbreak, a squad waiting where the brief says trouble will come, the
  alarm.
* **Excellent**: a fuller plan (checkpoints on the exits the outbreak will reach, army squads, snipers, a supply point,
  a safe zone if there's money) and active play: supply trucks for squads running low, squads sent after the zombies
  (anywhere, once the town is empty) and to new outbreaks, reinforcements to the worst of it.

The targets were set from 5 seeds per mission (200 games), then checked on 5 other seeds:

| Bot | 0 stars | 1 star | 2 stars | 3 stars | On target, tuning seeds | On target, other seeds |
|---|---|---|---|---|---|---|
| Nothing | 50 | 0 | 0 | 0 | 50 of 50 | 50 of 50 |
| Basic | 0 | 40 | 10 | 0 | 40 of 50 | 37 of 50 |
| Good | 0 | 10 | 36 | 4 | 36 of 50 | 32 of 50 |
| Excellent | 0 | 6 | 10 | 34 | 34 of 50 | 35 of 50 |

(The star counts are from the tuning seeds.) Doing nothing loses every mission (10 to 45% saved). The alarm alone
saves most people (80 to 98%) but lets the infected out, so breaches cap a basic plan at one star; checkpoints are
what lift a good plan to two; three stars take containment or very few breaches, which takes active play. Weakest
spots: Island Town (the island empties slowly, so basic and good plans score alike) and Second Wave, where a basic
plan sometimes slips under the breach line.

## 6a. Progress and unlocks (2.2)

Progress is the best stars and score per mission, and the force upgrades bought. Everything else follows from it by
fixed rules (`Progress`):

* **Missions** open in order: the first from the start, mission N+1 once mission N has at least one star. A locked
  mission is greyed in the list with a padlock and "Win (mission) (1 star) to unlock"; a tap says so.
* **Tools** unlock by total stars (of 30):

  | Tool | Stars |
  |---|---|
  | Police, roadblocks, checkpoints | from the start (First Response teaches all three) |
  | Safe zones | 1 |
  | Sniper teams | 2 (River Crossing's brief counts on them; it opens with 2 stars at the least) |
  | Army squads | 3 |
  | Quarantine fences | 5 (Second Wave's brief counts on them; it opens with 6 at the least) |
  | Supply points | 7 |

  Mission N can be reached with N−1 stars (one in each before it), so a tool its brief counts on must unlock at
  N−1 or fewer; a test reads every brief for the tools it names and checks. A game has the mission's tools that are
  unlocked (a quick game: every unlocked tool). Help sent by a mission event (the free army squads) comes whatever is
  unlocked.
* **Quick game towns**: a made-up town from the start; a bundled real town (Mystic, Kinsale, Lindau) once any mission
  played there has a star; an imported map always.
* **Command points**: one per star earned. Upgrades have three tiers costing 1, 2 and 3 points, so all fifteen
  tiers take all 30 stars. Reset upgrades gives every point back; there is no other refund.

| Upgrade | Per tier | At tier 3 |
|---|---|---|
| Ammunition | +10% rounds per officer, soldier and marksman (and their refill cap) | police 52, army 117, snipers 39 |
| Rapid response | reinforcements arrive 10% sooner | police 31.5 s, army 63 s, snipers 42 s |
| Emergency funds | +5% starting budget (not mission money events) | +15% |
| Screening drills | checkpoints screen 10% faster | 30% faster |
| Heavy barriers | roadblocks and fences 10% stronger | roadblock 780, fence 1,560 |

The upgrades are **fixed per game**: when a mission or quick game is set up, `Progress.applyTo` writes the unlocked
tools into `Scenario.allowed`, the levels into `Scenario.upgrades` and the bigger budget into `Scenario.budget`. The
scenario is saved with the game, and `Sim` works the effects out once from it (`ammoMax`, `reinforceTicks`,
`roadblockHp`, `fenceHp`, `screenRate`), so a saved game or a replay plays the same whatever is bought later; Back to
planning keeps the game's upgrades, Try again takes the current ones. The checkpoint timer counts hundredths of a
step so a faster rate can be a fraction of a step; with no upgrades every value is the 2.1 one and a game plays
exactly as 2.1's (a test plays a 2.1 save on).

**The debrief** shows a "NEW" card when the result earned stars: the command points and each unlock (tools, the next
mission, towns). **The Progress screen** (main menu): stars of 30 with a bar, missions won, the next tool to unlock
and how many stars to go, points to spend; the upgrades shop (tier pips, the effect now or next, Upgrade with its
price, Reset upgrades); the unlock track (every tool with its stars, the three towns and the mission that opens each);
every mission with its best stars and score, or why it's locked.

**On disk**: `progress.zcp`: "ZCSP", a format version (1), the payload's length, the payload (records: id, stars,
best score; then the upgrade levels), a CRC-32. Saved after every debrief and purchase: written to a temporary file
(synced), the current file (if it reads back) renamed to `progress.zcp.bak`, then the new one renamed into place. On
start the file is read, else the backup (with a note that it was damaged), else nothing. Both files are in Android's
backup and stay through app updates. 2.1 kept stars in the settings; they aren't carried over, so 2.2 starts with
no progress. **Reset progress** is at the bottom of Settings and asks first (saying how many stars go); it deletes
both files and the saved game.

**Balance**: the targets are set with no upgrades and every tool the mission has (the bot's table in section 6 is
unchanged in 2.2). With every upgrade bought (`./test.sh --balance 5 "" 0 0 0 1`), on the tuning seeds: basic 0 / 40
/ 10 / 0 (the same), good 0 / 13 / 33 / 4, excellent 0 / 5 / 10 / 35. A test (`balance.upgrades`) checks that every
upgrade doesn't give the basic bot three stars on most missions.

## 7. Phone UI (portrait, one hand)

* The map fills the screen. **Top bar** (thin): clock, budget, and the live counts (people, saved, zombies). Under
  it, the next mission event as a chip from two minutes before.
* **Bottom sheet** (thumb zone): planning: the tool grid (four across, the mission's tools only, labels shrunk to
  fit) and Start; live: speed buttons (pause, 1x, 2x, 4x), Alarm, and either the live tools (three across, with
  cost and delay) or the card of what's selected: a squad (members, ammunition meter, Resupply, Done), a checkpoint
  (staff, line, screened, stopped, ammunition, Resupply), a safe zone (count, guards, bus, taken out, Done). A hint
  pill above the sheet says what a live tool needs (a rooftop, an exit, two taps).
* **Look**: flat and readable, no textures. Muted ground, white roads, light gray buildings, blue water. People are
  dots: civilians dark, fleeing violet, queuing teal, zombies red, police blue, army green, snipers purple. Marks:
  squads (numbered badges), sniper posts (crosshair, range ring when picked), checkpoints (a gate, gray and struck
  through when overrun, with the line's length), fences (a line with posts and a strength bar), supply points (a
  crate with its stock), zones (circle, count, fill bar), buses and trucks, reinforcement flags with countdowns, raised
  bridges (red, with when they come down), closed exits (gray with a cross). Bold sans-serif text, high contrast,
  48 dp touch targets, rounded cards.
* Pan with one finger, pinch to zoom (double tap zooms in). The map is drawn from cached 512 px tiles at six
  power-of-two scales (0.25 to 8 px a meter), made a few a frame nearest the middle first; a coarser tile stands in
  until a finer one is ready.
* Menus: Main (Continue, Missions, Quick game, Progress, Settings, Help), Missions (list with stars and best scores,
  locked ones greyed), the brief (facts, tools, locked tools, upgrades, events, targets), Quick game setup (a locked
  town says which mission opens it), Progress (section 6a), Settings (sound and volumes, vibration, larger text,
  color-blind colors, heat, FPS, the tour; reset progress at the bottom, with a confirmation), Help (how to play, What's new by version, credits and map attribution). Every button
  drawn is handled (a test taps them all, on every screen including Progress).

## 7a. Polish (2.3)

**Sound.** Every sound is synthesised in code when the app starts (`Sfx`: noise, oscillators, envelopes, one-pole and
state-variable filters, echoes; 25 sounds, 44 s, about 0.4 s to make, on the audio thread so the game doesn't wait),
16-bit mono at 22,050 Hz; loops (two ambience beds, two engines) are cross-faded end into start. `Mixer` plays up to
24 voices (gain, pan, pitch; gains ramp over each buffer so nothing clicks; a soft limiter) into 16-bit stereo, and
caps each kind (gunfire 6, groans 3, screams 2, the interface 3, the rest 6); it allocates nothing while rendering.
On Android a thread writes it to a streaming `AudioTrack` (the music stream: the volume buttons work), stopped when
the app is put away. `Audio` decides what plays, once a frame, by **reading** the simulation and the screen:

| Sound | From |
|---|---|
| Gunfire (pistol, rifle, sniper rifle) | new shots in `Sim.fx*`, by `fxKind` (who fired); 3 a frame at most |
| Groans | a zombie on screen picked at random, more often the more there are (one off screen, faint, if none) |
| Screams | new bite marks (`Sim.mark*`), at most every 0.35 to 0.75 s |
| Breach buzzer, siren | new breach marks (every 2.5 s at most); the alarm going on |
| Engines | the nearest moving bus and supply truck (loops, level by distance) |
| Chimes, radio, crash, unit lost | the game's news (`Sim.E_*`): warnings, arrivals, barriers down, units lost |
| Thud and money, taps, stars, stingers | placing, buttons, the debrief |
| Ambience | a calm bed (menus, planning) and a tense one rising with zombies / (5% of the people + 25) |

A sound on the map is quieter the farther it is from the middle of the screen and the farther out the zoom, and
panned left or right. `Audio` has its own random numbers. Two screen-only records were added to `Sim`: who fired each
shot (`fxKind`) and where bites landed and the infected got out (`mark*`, a ring of 256); like the existing shot and
corpse rings, they're written in the step (no allocation), never read by the game, not saved and not hashed. A test
plays a game through the screen with sound mixed, heat on and the camera moving, and again silent, and again from its
plan and command log with no screen: all three hashes match.

**Vibration**: patterns for something placed (12 ms), a unit or checkpoint lost, a breach (the first, then every
fifth), a warning, a win and a loss; off in Settings.

**The world map** (`World`): Missions opens it (or the list: a "List"/"Map" pill switches, and the choice is kept).
The land is Natural Earth's 1:110m land polygons (public domain, credited "Made with Natural Earth"), simplified with
Douglas-Peucker at 0.25 degrees and without islands under 2.5 square degrees by the desktop tool `WorldGen` into
`assets/world/land.bin` (85 rings, 2,530 points, 10 KB). Equirectangular, longitude squeezed by cos 35°. Pins: each
bundled or imported map at the middle of its map's latitude/longitude box (one without coordinates goes in a tray of
buttons), and each made-up mission town at a made-up place in a US state that suits its name (Cypress Junction in
Georgia, Cedar Point in Texas, Birch Landing in Minnesota, Spruce Rapids in Montana, Oak Lake in Oregon). A pin shows
its stars (gold when all are won), or a padlock and what opens it; labels show where they don't cover each other (the
picked one first); towns out of sight get a chip at that edge. A tap opens a card: the town's missions (locked ones
say why) and "Quick game here". It opens on the Americas; Europe is a swipe or a tap on its chip away. Pan, pinch,
glide and smooth zoom as on the town map.

**The map's look.** Warmer palette; buildings cast a soft shadow (their shape, offset) and the water a shaded edge,
both made once into the tiles; drop shadows under markers, the top bar, the sheet and people when zoomed in; every
tool and marker has an icon drawn in code (`Icons`); muzzle flashes; blood where zombies fall (40 s of game time) and
rings where bites land (30 s), fading; pulsing rings where something went wrong (breach, zone overrun, checkpoint
lost, fence broken), with an arrow at the edge when off screen. **Infection heat** (the flame button, or Settings):
zombies splatted on a grid of up to 128 x 128, blurred twice, eased from the last update, a few times a second,
uploaded as one small picture and stretched over the town (the scaling smooths it). Only zombies count: the bitten
who haven't turned stay hidden.

**Motion.** A flick keeps the map gliding (speed from the last moves, decaying at e^-4.5t); double tap and the wheel
zoom smoothly. Movement between steps was already interpolated. Screens slide 40 dp and fade in over 0.28 s; buttons
sink 1.5 dp when pressed; dialogs (pause, end, reset) are one style and rise in; the debrief pops its stars in one by
one (0.55 s, then every 0.42 s, with a chime a note higher each) and counts the score up over 1.5 s; a tap shows it
all. A town loads on a background thread behind a loading screen (its picture, a spinner, tips). Mission cards show
their town, drawn in the background once (`Thumbs`).

**The tour** (`Tutorial`) on the first mission, the first time: welcome; the tools (only Police can be tapped); post
the squad (only the map can be tapped, patient zero's ring circled); Start (everything open); the clock (try 2x);
orders and the alarm. Skip at any step (or Back); take it again from Help or Settings.

**Accessibility and layout.** Larger text (x1.15); color-blind colors from Okabe and Ito's palette (infected orange
with a heavier black ring, healthy dark gray, fleeing sky blue, queuing pink, police blue, army bluish green; the heat
goes yellow to vermilion); one type scale (`Ui.T_*`) and spacing; labels shrink to fit (to 3/4) and then end with an
ellipsis. The safe area: on Android the map is drawn under a notch or camera hole and the bars and buttons are kept
below it (`Game.setInsets`). The test `ui.labels-fit` draws every screen (lists scrolled to the end, every brief, the
world map and every pin's card, the cards, dialogs, the tour, the debrief) at 360 dp, usual and larger text, with a
camera hole, and checks every label stays on screen, inside its button or card, and clear of the labels around it.

## 8. Time controls

Pause, 1x, 2x, 4x. The game pauses itself when the app goes to the background. Planning is always paused.

## 9. Save and load

* One save slot plus an autosave when the app is paused or the player leaves a game. Main menu shows Continue.
* A save holds: format version (3; 2.1's version 2 still loads, with no upgrades), mission (or quick game settings, with events and goals), map id (FNV-1a hash of
  the .zcm, the map itself is not copied) or generated town seed, the plan, the command log and pending commands, and
  the full simulation state (agents as arrays with their rounds, squads, roadblocks, fences, raised bridges, zones,
  checkpoints and their lines, supply points, vehicles and their paths, reinforcements on the way, counters, random
  number generator, the zombies' scent, and the field jobs under way), and the force upgrades it was set up with (in
  the scenario). Derived data (the town grid, regions, the exit,
  zone and squad fields) is rebuilt on load, deterministically; a field whose job is under way is saved as it was
  (the one in use), and the job is worked out again at once but takes effect at the step it would have.
* Format: a small binary stream with a magic, a version and a CRC, written to a temp file and renamed. 2.0 saves are
  refused with a message.

## 10. Performance targets

* 5,000 agents at 60 fps on a mid phone at 1x; the simulation step at most 2 ms on desktop for 5,000 agents.
* **No allocation per tick** in the simulation (structure of arrays; preallocated queues, buckets, fields, vehicle
  paths and checkpoint lines; free lists for spawned agents). Measured in tests with the JVM's per-thread allocation
  counter.
* **No slow steps.** 2.0 rebuilt the people's way out in full whenever a zone filled or reopened (7.6 ms on a 3 km
  town) and the zombies' scent regions in full whenever a roadblock fell (7 to 20 ms). In 2.1:
  * The way out is two fields: steps to the nearest open exit (one field) and to the nearest open safe zone (each zone
    has its own 600 m window; the town's zone field is the nearest open window, patched over one window when a zone
    opens or closes, about 0.2 ms). People follow the smaller.
  * Fields are worked out by **jobs**: one at a time, 24,000 cells a step, in the order asked (a squad's way goes
    ahead of field jobs not yet begun, and stops a few steps past the last of its members). A job whose inputs change
    (a fence falls, a bridge goes up, an exit closes, a squad is sent again) starts again. The old field is used until
    the new one is done.
  * Scent regions have fixed slots (up to 4 per 16 m cell) and links as bit masks, so a change rebuilds only the cells
    it touched and their neighbors' links, and a rebuild from scratch on loading gives the same result.
* Measured (desktop, `perf.5000` and `perf.hitch`): 5,000 people, 0.49 ms a step on average, worst 1.9 ms, 0 bytes
  allocated in 1,600 steps; with zones filling, roadblocks falling, a fence broken, a bridge raised and a road closed,
  0.43 ms on average, 99th percentile 1.3 ms, worst 2.9 ms, field work spread over 38 steps, 0 bytes allocated.
* Spatial hash of 16 m buckets rebuilt each tick (head/next int arrays). Expensive queries are staggered: zombies
  look for targets every 4 ticks, people check for threats every 4 ticks, units every 2.
* Rendering (2.3, `perf.render`): a crowded frame (Lindau, 5,000 people, the outbreak well along, heat on, 1080 x
  2340) costs 0.7 ms of the game's own work on the desktop (0.5 ms zoomed in) and allocates under 400 bytes (labels
  that rarely change are kept, scratch arrays reused); Java2D, a software renderer, takes about 60 ms to fill it, a
  phone's GPU far less. The mixer renders a second of a full 24-voice mix in about 3 ms.
* Rendering: the map comes from cached tiles (opaque 16-bit bitmaps on Android); people are batched dots, one
  `drawPoints` call per color.

## 11. Determinism and replay

* All randomness comes from one seeded generator inside the simulation; nothing reads the clock.
* Agents are updated in index order; float math only uses + − × ÷ and sqrt (exact in IEEE), so a game runs the same
  on any JVM or Android phone. Field jobs run a fixed number of cells a step, so they finish on the same step
  everywhere.
* Player actions in the live phase are **commands** (move squad, place roadblock, fence or checkpoint, call in
  police, army or snipers, resupply, alarm) stamped with their tick, applied at the start of that tick and logged
  (tick, type, squad, two points). Plan + seed + command log = the whole game: a replay runs it again.
* `Sim.hash()` over the whole state checks determinism in tests (same inputs, same hash; save, load, continue gives
  the same hash as running straight through, including a save taken while field jobs are under way).

## 12. Code layout

* `src/core/com/instantaxtion/zcs2/v2/`: the game, plain Java with no Android code: `Sim` (simulation), `Town`
  (grid), `ZcmMap` (map format), `TownGen`, `Missions`, `Scenario` (with events and goals), `Plan`, `SaveIO`, `Game`
  (screens, input, loop), `Play` (the game screen), `MapView`, `Ui`, `Texts`.
* `src/android/com/instantaxtion/zcs2/`: the Android shell (activity, Canvas view, platform).
* `desktop/src/com/instantaxtion/zcs2/v2/`: desktop window, tests, benchmarks, the screenshot tool, `OsmImport`, and
  the balance bot (`Bot`, `Balance`).
* The 1.x code is gone from the build and stays in git history.

## 13. Build plan

| Phase | Content |
|---|---|
| 1 (2.0) | Towns (3 real, generated), flat renderer with pan and pinch, civilians (calm, flee, evacuate), contact infection with incubation, zombies (wander, chase, scent, noise), police and army squads that shoot and move, roadblocks, safe zones, planning with budget and patient zero, live phase with pause/1x/2x/4x and town alarm, debrief and score, 4 missions and quick game, save and resume, determinism, save/load, mission and 5,000-agent performance tests. |
| 2 (2.1) | Checkpoints at exits (the answer to breaches), snipers, quarantine fences, ammunition with supply points and trucks, reinforcements arriving at exits, safe zones with guards, capacity and a bus, 10 missions with goals and events (bus, bridge, road closed, money, outbreak, help), mop-up after the town empties, a balance pass with a bot over every mission and seed, field rebuilds spread over steps. |
| 2.2 | Progression: missions in order, tools and quick game towns unlocked by stars, force upgrades bought with command points (fixed per game, saved with it), a Progress screen, a progress file with a CRC and a backup copy. |
| **2.3 (this release)** | Polish: synthesised sound and an ambience bed, vibration, the world map of towns, a clearer map with shadows, effects and infection heat, gliding and smooth zoom, screen transitions, the debrief's reveal, town pictures, background loading, the first-mission tour, larger text, color-blind colors, the safe area, every label fitting a 360 dp phone. |
| 3 | Air support and mortars with friendly fire, night and weather, sparse music. |
| 4 | Replays (watch, scrub, share as a code), a challenge code for quick games, a daily outbreak. |
| 5 | Map import on the phone (pick a .zcm), larger towns (up to 8 km) with a streamed grid, OpenGL renderer if Canvas is the limit. |
| 6 | Localization. |
