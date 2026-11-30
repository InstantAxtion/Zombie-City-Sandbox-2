# Zombie City Sandbox 2, version 2.0: design

Version 2.0 is a new game written from scratch. It has one mode: **outbreak containment**. You get a real town
(from OpenStreetMap) or a generated one, a budget and a few minutes' warning. You plan your defenses, then watch the
outbreak spread in real time and react. You win by keeping people alive: getting them out of town or into safe
zones, and stopping the infection before it gets out.

This document is the spec. It names what Phase 1 (this release) does, and what later phases add.

## 1. Core loop

```
 pick a mission or quick game ─▶ PLAN (budget, place, pick patient zero) ─▶ START
        ▲                                                                       │
        │                                                                       ▼
   DEBRIEF (lives saved, evacuated, infected, score, stars) ◀── LIVE (watch, move units, alarm, roadblocks)
```

One game is 5 to 15 minutes at 1x. Every game ends in a debrief with a score, so there's always a "one more try".

## 2. The town

* **Real places.** `.zcm` files (the compact vector format from 1.9, unchanged) made by `OsmImport` from
  OpenStreetMap: roads by class, buildings, water, rivers, parks, railways, bridges, place names. Bundled: Mystic
  (Connecticut, USA), Kinsale (Ireland), Lindau (Germany). Credit "© OpenStreetMap contributors" is shown on the town
  picker, in the corner of the map while playing, and in Help. See `docs/MAP_DATA.md`.
* **Generated towns.** `TownGen` writes the same vector format from a seed: a main street, a grid of blocks with
  houses, a river with bridges, a park and a few landmarks. Names are US style ("Cedar Bend", "Harbor Point").
* **Play area.** A mission plays a square crop of the map (1.6 to 3.8 km). The crop is rasterized once into a
  **4 m grid** (`Town`): road, ground, park, building (solid), water (solid), bridge. Exits are found where roads
  cross the edge of the area.
* **Population** is spread over buildings by footprint × levels, capped by the mission (1,000 to 5,000 people).

## 3. Planning phase

The clock is stopped. A bottom sheet lists what you can place, with its cost. Tap an item, then tap the map.
Tap a placed item to remove it (full refund while planning).

| Asset | Cost | What it does |
|---|---|---|
| Police squad (4 officers) | $400 | Holds a post, shoots zombies within 25 m. Cheap, fragile. |
| Army squad (6 soldiers) | $1,000 | Holds a post, shoots within 40 m, accurate and harder to bite. |
| Roadblock | $150 | Barrier across a street: zombies can't pass until they break it (people can). |
| Safe zone | $600 | A guarded shelter for up to 250 people. Civilians run to it like an exit. |
| Patient zero | free | Where the outbreak starts: reported (missions), your pick, or unknown (quick game). |

Squads and safe zones can't be planned within 150 m of a known patient zero (the first cases are already there), so
the outbreak can't be smothered before it starts. Patient zero is a few zombies plus twice as many people already
bitten nearby, who don't know it yet.

Later phases add: sniper team ($700, 80 m, slow fire, on rooftops), mortar ($900, area fire with a delay and
friendly-fire risk), checkpoint ($300, screens people at an exit: infected are stopped), quarantine fence ($50 per
segment, blocks everyone), air support (a limited number of strikes, live only). Each mission chooses which assets
are allowed.

## 4. Live phase

A fixed-step simulation: **16 ticks per real second at 1x, each tick 0.25 s of game time** (game time runs 4x
real time at 1x). Speeds: 1x, 2x, 4x and pause.

### Spread model

* **Contact infection.** A zombie within 1.2 m of a person attacks every 1.5 s. A bite lands with a chance by
  target: civilian 70%, police 35%, soldier 15%. Zombies can tell who is already bitten and leave them be.
* **Incubation.** A bitten person turns after 40 to 90 s of game time. Until then they look and act like everyone
  else: they keep fleeing, and they carry the infection into crowds, safe zones and out of exits. This is what makes
  the outbreak spread and what makes containment hard.
* **Zombies** wander slowly (0.8 m/s). They see people within 30 m (with a clear line) and chase them (3.1 m/s),
  giving up when they stop gaining. Out of sight they follow the "scent" of people who are staying put (2 m/s): a
  breadth-first field over regions (the connected open cells of each 16 m square, linked where they touch), rebuilt
  every 2 s, stepping cell by cell inside a region. Gunfire draws zombies within 120 m to where it was heard.

### Civilians

* **Calm**: wander near home.
* **Alerted** (notices a zombie within 18 m, half the time per look unless it's within 6 m; sees panic within
  12 m; hears gunfire within 80 m): **flee** to the nearest open exit or safe zone along a distance field on the 4 m
  grid, steering away from the nearest zombie. Running (3.2 m/s) lasts a minute; tired people walk (1.8 m/s).
* **Town alarm** (live, free, once, from 3 minutes in when the outbreak is confirmed): everyone walks (1.5 m/s) to
  the nearest exit or safe zone. It empties the town, but carries the bitten out with everyone else.
* **Evacuated** at an exit: counted as saved. An infected person who leaves is a **breach**.
* **Sheltered** in a safe zone (up to its capacity). A full zone closes and the field is rebuilt. An infected
  person who reaches a zone turns there later; zombies inside a zone bite sheltered people unless soldiers or police
  are within the zone. A zone with nobody left is **overrun**.

### Police and army

Squads hold a post in formation, shoot the nearest zombie in range with line of sight (sampled on the 4 m grid),
and can be bitten. Tap a squad to select it, tap the map to send it there (a distance field from the post). Fire is
noisy: it alerts civilians and draws zombies, so a well placed squad is also bait.

### Roadblocks and quarantine

A roadblock marks road cells within 6 m as a barrier with 300 hit points: solid to zombies, open to people. Zombies
next to it batter it down. Zombies route around barriers when there's another way, so blocks shape the outbreak.
Later: quarantine fences (solid to everyone), checkpoints at exits.

### Later live tools (phases 2 to 3)

Snipers (long range, rooftop posts), mortars (area fire after a 4 s delay, can hit people), air support (strafing
run along a line, limited charges and a cooldown), reinforcements arriving from exits after a delay, ammunition.

## 5. Win, loss and scoring

The game ends when: the outbreak is **contained** (no zombies and no infected), or **no one is left to save** (no
free civilians and no infected), or the **mission clock** runs out, or you end the operation.

* **Lives saved** = evacuated (healthy) + sheltered (in zones that held) + free civilians still in town if
  contained.
* **Score** = 10 per life saved + 2,000 if contained + 1 per $10 unspent − 100 per breach − 50 per unit lost.
* **Stars**: each mission sets the share of the population saved for 1, 2 and 3 stars (3 stars also needs
  containment). More breaches than the mission allows caps it at one star. One star or more is a win.

## 6. Missions

A curated list (Phase 1 has 4), each: town and play area, population, budget, allowed assets, patient zero, clock,
star targets, breaches allowed and a short brief.

| Mission | Town | People | Budget | Clock | Stars (saved) | Breaches |
|---|---|---|---|---|---|---|
| 1. First Response | generated, 2 km (police and roadblocks only) | 1,500 | $3,000 | 25 min | 50 / 75 / 90% | 30 |
| 2. River Crossing | Mystic, 3 km | 2,500 | $5,000 | 30 min | 45 / 70 / 85% | 50 |
| 3. Harbor Lockdown | Kinsale, 2.6 km | 2,000 | $4,500 | 30 min | 45 / 70 / 85% | 40 |
| 4. Island Town | Lindau, 2.8 km | 3,000 | $6,000 | 35 min | 40 / 65 / 85% | 30 |

Balance (measured with scripted plans on the desktop; `mission.win` and `mission.loss` in the tests keep two of them): doing nothing loses every mission (13-30% saved); sounding the
alarm as soon as it's ready passes with one star (80-90% saved, but breaches over the limit); a ring of squads
outside the 150 m line plus the alarm reaches two stars where it keeps breaches down. Three stars need containment.

**Quick game**: any town (bundled, imported or generated with a seed), area size, population, budget, patient zero.

Personal bests (score, stars) are kept per mission.

## 7. Phone UI (portrait, one hand)

* The map fills the screen. **Top bar** (thin): clock, budget, and the live counts (people, saved, zombies).
* **Bottom sheet** (thumb zone): planning: asset buttons with costs and Start; live: speed buttons (pause, 1x, 2x,
  4x), Alarm, Roadblock, and the selected squad's card. Everything a thumb needs is in the bottom third.
* **Look**: flat and readable, no textures. Muted ground, white roads, light gray buildings, blue water. People are
  dots: civilians cream, zombies red, police blue, army green, sheltered/evacuated as counts. Barriers orange.
  Bold sans-serif text, high contrast, 48 dp touch targets, rounded cards.
* Pan with one finger, pinch to zoom (double tap zooms in). The map is drawn from cached 512 px tiles at six
  power-of-two scales (0.25 to 8 px a meter), made a few a frame nearest the middle first; a coarser tile stands in
  until a finer one is ready.
* Menus: Main (Play, Quick game, Settings, Help), Missions (list with stars and best scores), Quick game setup,
  Settings (show FPS, vibration, reset progress), Help (how to play, What's new, credits and map attribution).

## 8. Time controls

Pause, 1x, 2x, 4x. The game pauses itself when the app goes to the background. Planning is always paused.

## 9. Save and load

* One save slot plus an autosave when the app is paused or the player leaves a game. Main menu shows Continue.
* A save holds: format version, mission (or quick game settings), map id (FNV-1a hash of the .zcm, the map itself is
  not copied) or generated town seed, the plan, the command log and pending commands, and the full simulation state
  (agents as arrays, squads, barriers, zones, counters, random number generator, the zombies' scent field). Derived
  data (the town grid, regions, exit and squad distance fields) is rebuilt on load, deterministically.
* Format: a small binary stream with a magic, a version and a CRC, written to a temp file and renamed.

## 10. Performance targets

* 5,000 agents at 60 fps on a mid phone at 1x; the simulation step at most 2 ms on desktop for 5,000 agents.
* **No allocation per tick** in the simulation (structure of arrays; preallocated queues, buckets and fields; free
  lists for spawned agents). Measured in tests with the JVM's per-thread allocation counter.
* Spatial hash of 16 m buckets rebuilt each tick (head/next int arrays). Expensive queries are staggered: zombies
  look for targets every 4 ticks, people check for threats every 4 ticks, units every 2.
* Rendering: the map comes from cached tiles (opaque 16-bit bitmaps on Android); people are batched dots, one
  `drawPoints` call per color.

## 11. Determinism and replay

* All randomness comes from one seeded generator inside the simulation; nothing reads the clock.
* Agents are updated in index order; float math only uses + − × ÷ and sqrt (exact in IEEE), so a game runs the same
  on any JVM or Android phone.
* Player actions in the live phase are **commands** (move squad, place roadblock, alarm) stamped with their tick,
  applied at the start of that tick and logged. Plan + seed + command log = the whole game: a replay runs it again.
* `Sim.hash()` over the whole state checks determinism in tests (same inputs, same hash; save, load, continue gives
  the same hash as running straight through).

## 12. Code layout

* `src/core/com/instantaxtion/zcs2/v2/`: the game, plain Java with no Android code: `Sim` (simulation), `Town`
  (grid), `ZcmMap` (map format), `TownGen`, `Missions`, `SaveIO`, `Game` (screens, input, loop), `Ui`, `Render`.
* `src/android/com/instantaxtion/zcs2/`: the Android shell (activity, Canvas view, platform).
* `desktop/src/com/instantaxtion/zcs2/v2/`: desktop window, tests, benchmarks, the screenshot tool, `OsmImport`.
* The 1.x code is gone from the build and stays in git history.

## 13. Build plan

| Phase | Content |
|---|---|
| **1 (2.0, this release)** | Towns (3 real, generated), flat renderer with pan and pinch, civilians (calm, flee, evacuate), contact infection with incubation, zombies (wander, chase, scent, noise), police and army squads that shoot and move, roadblocks, safe zones, planning with budget and patient zero, live phase with pause/1x/2x/4x and town alarm, debrief and score, 4 missions and quick game, save and resume, determinism, save/load, mission and 5,000-agent performance tests. |
| 2 | Checkpoints at exits (stop the infected: the answer to breaches), snipers, quarantine fences, ammo and resupply, reinforcements arriving at exits. Balance pass with a bot over every mission and seed. More missions (8 to 10) with mission-specific events. |
| 3 | Air support and mortars with friendly fire, night and weather, sound (synth effects, sparse music), haptics. |
| 4 | Replays (watch, scrub, share as a code), a challenge code for quick games, a daily outbreak. |
| 5 | Map import on the phone (pick a .zcm), larger towns (up to 8 km) with a streamed grid, OpenGL renderer if Canvas is the limit. |
| 6 | Polish: tutorial overlays, accessibility (color-blind palette, text size), localization. |
