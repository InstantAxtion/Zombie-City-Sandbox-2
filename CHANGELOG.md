# Changelog

Every release of Zombie City Sandbox 2, newest first. The version lives in one place, `Texts.VERSION` in
`src/core/com/instantaxtion/zcs2/v2/Texts.java`; `build.sh` makes the Android `versionName` from it and the
`versionCode` as major × 100 + minor × 10 + patch (2.0.0 is 200). The in-game "What's new" screen
(`Texts.WHATS_NEW`) says the same in a few lines. 2.3 was never released: its polish is part of 3.0.

## 3.0 (2026-11-30)

A new game on the same towns: plan with the clock stopped, press Ready, hold out. Its rules follow a PC
horde-defense game as closely as we could make them (the mechanics, never its name, art, words or levels):
`docs/research/PC_GAME_MECHANICS.md` is the research, `docs/V3_DESIGN.md` maps each rule to ours with where it
comes from.

- **Two phases.** Planning is paused: havens, gates, barriers, units on buildings, street hazards, lanes, rally
  points, and a loadout of abilities bought with skill points. Then Ready: the battle runs in real time (½×, 1×, 2×,
  4× and pause), with no money; you act with abilities, stances, the marksmen's aim and charges.
- **Money and skill points** from the town's people: $1,000 + $6,000 × C / (C + 15,000); SP from the square root of
  the crowd, one more each stage.
- **Havens.** Drawn with a finger as a loop, snapped to an 8 m plot grid, $2 a plot ($1 a 4 m cell). Gates let
  people in (no gate: closed). Walls have HP by level (250 to 4,000); zombies hit the weakest first; one plot down
  breaches the whole haven: its people scatter, its units lose their free reloads, its class buildings stop. A haven
  inside another is a last line. People living inside start sheltered.
- **Units on real buildings**, never moved: riflemen (reach and price by footprint), marksmen (an aimed 60° cone,
  reach by height, mutants first), autoguns (1,000 rounds, never resupplied), mortar crews (price rising with each),
  rocket racks and long guns to unlock. Inside a haven: free reloads; outside: 20% more, 3 reloads, 12 s to set up.
- **Building classes** from OpenStreetMap tags and size, working only when wholly inside an intact haven: precincts
  (officers, Guard or Pursue), loudspeakers, armories, relay masts, airlifts, markets, surplus houses, workshops,
  depots, command posts, clinics, fuel stores (they blow up). Height and class overlays on the map.
- **Hazards**: caltrops, mines, oil slicks, charges (Detonate, after 15 s). **Lanes** and **rally points** lead calm
  people along the streets to your gates.
- **Abilities**: air drop, muster, sortie, bomb run, pinpoint strike, firebomb, demolish, gun chopper, lift chopper,
  orbit gunship. Strikes you aim hit everyone; weapons that aim themselves spare people and walls (but not on Brutal).
- **Zombies** start at a few points (1 to 3 each, out of your guns' reach), bite at once (turning 1 to 2 s later),
  follow the streets toward people and walls, cross water only on bridges (which blasts bring down, drowning everyone
  on them), and grow from 1 hp to 30 (3 a minute). From stage 2, swarm knots turn them into bloaters, plated and
  divers.
- **People** are calm, wary or panicked; panic on sight of a zombie or fire; run for a gate when one is near.
- **The end**: every zombie dead; or 10 quiet seconds and a 30 s countdown for stragglers; or a minute with every
  zombie cut off. Lost if the living fall under the stage's minimum. The score is the share saved; badges Grit,
  Steel, Honor, Valor, Laurel, Legend; kills listed by unit.
- **Campaigns**: five of five stages (700 m to 2.8 km) on Mystic, Kinsale, Lindau and two made-up towns. Retry moves
  the outbreak and keeps your plan, with flags where your havens fell. Fixed or Adaptive, Normal, Hard or Brutal.
  Units, hazards and abilities unlock by stages cleared; edges by campaigns cleared.
- **Any place**: the world map takes a tap anywhere (not the United Kingdom); the game fetches the place once from
  OpenStreetMap through the Overpass API (one request, a 2 km box, a plain User-Agent) and converts it on the phone
  with the same code as the desktop tool, then plays it offline. Free play with rule changes (unranked).
- **From the unfinished 2.3 polish**: sound made by the game itself (now with blasts and aircraft), volume controls
  and a crowd-noise switch, vibration patterns, the world map, the infection heat, a guided first stage (rewritten),
  larger text, color-blind colors, the safe area.
- **Performance** (desktop): a 7,000-agent battle steps in about 1 ms on average (worst under 4 ms), with nothing
  allocated per step; a crowded frame costs the game about 1.5 ms of its own work.
- **Saves**: a battle saves and loads mid-step (including distance-field work under way) and plays on identically.
  2.x saves and progress don't carry over (they belong to a different game).

## 2.2 (2026-11-30)

Unlocks.

- Missions open in order: the first from the start, each next one when the one before has a star. Locked missions
  are greyed with a padlock and what opens them.
- Tools unlock by total stars: police, roadblocks and checkpoints from the start; safe zones at 1 star, sniper teams
  at 2, army squads at 3, quarantine fences at 5, supply points at 7. Each mission only counts on tools a player can
  have by the time it opens (a test checks the briefs). A tool the game would have but you haven't unlocked shows in
  the planning bar with a padlock and its stars; the brief lists it under "Locked".
- Quick game towns: a made-up town from the start; Mystic, Kinsale and Lindau once a mission there is won (imported
  maps are always open). A quick game has every tool you've unlocked.
- Force upgrades, bought with command points (one per star): Ammunition (+10% rounds a tier), Rapid response
  (reinforcements 10% sooner), Emergency funds (+5% starting budget), Screening drills (checkpoints 10% faster) and
  Heavy barriers (roadblocks and fences 10% tougher). Three tiers each, costing 1, 2 and 3 points: all fifteen take
  all 30 stars. Reset upgrades gives every point back.
- Upgrades are fixed in a game when it's set up and saved with it, so a saved game and a replay play the same
  whatever is bought later. With none, a game plays exactly as in 2.1.
- A Progress screen from the main menu: stars, missions won, the next unlock, the upgrades shop, the unlock track
  (tools and towns) and every mission's best stars and score.
- The debrief shows "NEW": the command points earned and what was unlocked.
- Progress has its own file (`progress.zcp`: a magic, a version, a CRC-32), written to a temporary file and renamed,
  with the last good copy kept as `progress.zcp.bak` and read if the file is damaged. It's in Android's backup. Stars
  from 2.1 (kept in the settings) aren't carried over: everyone starts 2.2 with no progress.
- Reset progress moved to the bottom of Settings, and says what will be lost before it asks.
- Saves from 2.1 still load (with no upgrades) and play on exactly as 2.1 would (a test plays one on).
- Balance: the targets are unchanged and still set with no upgrades (the bot's star table is the same as 2.1's). With
  every upgrade, the basic bot earns the same stars on every mission and never three (a test checks it); the
  excellent bot's three-star games go from 34 to 35 of 50.

## 2.1 (2026-11-30)

Phase 2: the tools to contain it.

- Checkpoints at the exits screen everyone leaving: the infected are stopped, but lines form and the staff have to
  hold. The main answer to breaches.
- Sniper teams on rooftops: 90 m, slow fire, out of reach.
- Quarantine fences: a line drawn with two taps closes a street to everyone; a crowd of zombies can break it.
- Ammunition: every unit carries a few dozen rounds. Supply points refill units near them; a supply truck can be sent
  to any squad.
- Reinforcements: police, soldiers and snipers bought mid-game arrive at an exit after a delay.
- Safe zones: three guards with their own rounds, the places left on the map, and a bus that takes people out of
  town.
- Ten missions on generated US towns, Mystic, Kinsale and Lindau, with varied goals and timed events: a bus of
  infected, a drawbridge going up, a road closing, a second outbreak, money and free help.
- Once everyone is out, squads still standing can hunt the last zombies down to contain the outbreak.
- Balance: a bot plays every mission and seed at four levels; doing nothing loses, a basic plan earns one star, a
  good one two, an excellent one three (`./test.sh --balance`).
- Smoother: the slow route and scent rebuilds (up to 20 ms on a big town) are spread over several steps or done only
  where something changed; no step stalls.
- Saves from 2.0 can't be continued.

## 2.0 (2026-11-30)

A brand new game, rebuilt from scratch: contain the outbreak, save the town.

- One clear goal: keep people alive. Get them out through the exits or into safe zones, and stop the infection
  before it gets out of town.
- Real towns from OpenStreetMap: Mystic (Connecticut, USA), Kinsale (Ireland) and Lindau (Germany). Or a made-up
  town from any seed.
- Plan first: place police, soldiers, roadblocks and safe zones on a budget, and see (or pick) where patient zero is.
- Then react live: pause, 1x, 2x or 4x; move squads; add roadblocks and squads; sound the alarm once the outbreak
  is confirmed.
- Bitten people turn a minute or so later, and until then they keep running: into crowds, safe zones and out of
  town.
- A debrief scores lives saved and evacuated, with up to three stars and your best score.
- Four missions and a quick game on any town.
- A clean, flat map you can pan and pinch, with thousands of people moving smoothly.
- Your game is saved when you leave and picks up exactly where it was.
- Gone: the 1.x country sandbox, roles, survivor mode, base building and the rest. They're in the git history.

## 1.9 (2026-11-30)

Plan ahead.

- Planning phase: place police, army, roadblocks, barricades, checkpoints and quarantines on a budget, pick patient zero and when, then start the outbreak. On for missions; optional for any game.
- 12 Containment missions with a budget, a goal, a clock, a score and 1-3 stars, plus a debrief and personal bests in Records.
- Clean map style (Settings): flat, readable and much cheaper to draw.
- Real places: three towns converted from OpenStreetMap (ODbL), and Import map file in Settings.

## 1.8 (2026-11-30)

Better to watch.

- Lifelike people (freezing, spreading panic, helping the bitten, fighting back) and zombies (gaits, milling, feeding, banging on doors, searching).
- More detail close up: varied clothes, rotting zombie types, litter, building damage in stages, plank barricades, open-door cars, better night look.
- Bigger battles that swing both ways: police, Guard then army; digging in, falling back to bridges and rivers, comebacks, horde waves, ammo trucks.
- Performance: big scaled layers (ground, dark, vignette) kept at screen size on software canvases (desktop street frames about 38% faster, pixel-identical), autosave snapshot about 2x quicker, fewer per-step allocations, leaner Android Canvas paint state; new SimBench and StreetBench call timing.

## 1.7 (2026-11-29)

Biggest update yet.

- 6 new zombies, new troops and vehicles, big tools (nuke, gas, EMP, supply drop, rescue helicopter, flare) and 5 world events.
- Natural countryside: curving roads, dirt farm tracks, smaller fields, hedges with gaps.
- 12 scenarios with stars, challenge modifiers, medals, a Records screen and sandbox side missions.

- Impacts, falling zombies, explosions with shockwaves and debris, airstrike contrails, smoke columns and embers.
- Heavier explosion and gunfire sound; a pop when you place things; banners when a town is retaken or a horde is wiped.

## 1.6 (2026-11-29)

Calmer screen, better map.

- Big-map saves fixed (more than 512 towns crashed every save); a failed save keeps the last one.
- No pop-ups while playing: a Pop-ups setting (Off / Important only / All); news and tips go to the alerts bell.
- Small undo icon that names what it undoes. God mode has no stakes by default.
- Vehicles and people drawn at real-world size.
- Smooth railways with level crossings, seamless natural fields and woods, country lanes and farm tracks.
- Less clutter: refugee labels gone, stacked unit symbols, one-line radio. Build moved into Orders.

## 1.5 (2026-11-29)

Stakes: your choices matter.

- Choose Easy, Normal or Hard. Normal keeps zombies as they were.
- Orders cost money, fuel, shells, reserve units, air strikes and trust. Run out, and orders are refused.
- Decision cards at key moments: quarantines, bridges, the last reserve, martial law, evacuations, and the bomb. The news remembers what you chose.
- Towns fall and stay fallen until retaken. Veterans are mourned by name. Low trust brings riots and resignations, and can cost the President the job.
- A scorecard, objectives with deadlines, waves that build to a final push on the capital, a daily report and a final grade.
- Game over screens say why, with Try again and Another role.

## 1.4 (2026-11-27, packaged for release 2026-11-29)

The whole country, simpler to play.

- The map is a full-size country: a big capital, five cities, fifty towns and hundreds of villages.
- New kinds of country: islands with bridges and ferries, desert, swamp and frozen north.
- A cleaner, friendlier screen: Play starts a game in one tap, simpler words everywhere, tools grouped by what they do, and a text size setting.
- Learn to play: a short guided game, and a tip the first time you pick each tool.
- Hold the base: a new mode. Pick a place, build walls, guns, watchtowers and floodlights, and hold off waves of zombies, day and night. Send scavengers out, take in survivors, and see how many waves you last.
- Survive as one person: hide, search buildings for food and weapons, drive, and bring up to three friends.
- More help in the fight: helicopters, ambulances, fire crews, engineers who build walls, and boats.
- Boats you command: police patrol boats, army gunboats, landing craft and a navy fast boat. They stay on the water, land troops on islands, rescue people from the shore and can stop a ferry.
- Trains you command: an armoured train with soldiers and guns, and evacuation trains that take a station's people to a safe city. A blown bridge stops them, and you can now blow railway bridges.
- Busier streets: taxis, delivery vans, lorries, motorbikes and tractors on the farm roads. You can ride a motorbike as the Survivor.
- Heavy army machines: a self-propelled gun, an armoured bulldozer that clears wrecks and rubble, an engineer vehicle, and attack jets you send on strafing runs.

## 1.3 (2026-11-26)

A country that makes sense.

- Small outbreaks end in a day; big ones become wars that last weeks.
- Things calm down again: alerts, curfews and quarantines are lifted when it's over.
- A new look: roofs, shadows, trees, lit windows at night, rain, fog and snow.
- Sound and music, captions, and a colour-blind option.

## 1.2 (2026-11-26)

Together.

- Pass and play: up to four players share one game, each with a role.
- Share your result on a challenge and compare with friends.
- Ships, cargo planes and freight trains; survivor camps that farm and trade.

## 1.1 (2026-11-26)

Play at any level.

- Eight roles, from God and the President down to one police officer or a lone survivor.
- Campaigns: hold the capital, evacuate the coast, take back a state.
- Replays, challenge codes, a story editor and map layers.

## 1.0 (2026-11-26)

The first release.

- A whole country to watch, with cities, towns, roads and railways.
- Zombies, hordes, police, the army, the government and the news.
- Weather, seasons and fast-forward through weeks.
