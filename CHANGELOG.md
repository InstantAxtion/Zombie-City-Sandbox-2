# Changelog

Every release of Zombie City Sandbox 2, newest first. The version lives in one place, `Texts.VERSION` in
`src/core/com/instantaxtion/zcs2/v2/Texts.java`; `build.sh` makes the Android `versionName` from it and the
`versionCode` as major × 100 + minor × 10 + patch (2.0.0 is 200). The in-game "What's new" screen
(`Texts.WHATS_NEW`) says the same in a few lines.

## 2.3 (2026-11-30)

Polish: sound, feel and a finished look.

- Sound, all synthesised by the game when it starts (no sound files): gunfire for police, soldiers and snipers,
  zombie groans (from the zombies on screen, quieter farther from the middle and zoomed out, three at most), screams
  where bites land, the breach buzzer, the alarm siren, engines for buses and supply trucks, a thud and the sound of
  money when something is placed, button taps, warning chimes, win and lose stingers, star chimes in the debrief, and
  an ambience bed that turns tense as the outbreak grows. A small software mixer (24 voices, capped per kind) feeds
  Android's AudioTrack. Sound only reads the game: a test plays a game with sound, heat and a moving camera, and
  silent, and from its command log alone, and gets the same game.
- Settings: sound on or off, and volume for everything, the effects and the ambience; vibration; larger text;
  color-blind colors (the infected orange with a heavy dark ring, the healthy gray and sky blue); infection heat;
  frame rate. Settings scroll; Reset progress stays at the bottom and asks first, in the same dialog style as the
  pause menu.
- Vibration patterns when you place something, lose a unit, on a breach, a warning, a win and a loss.
- The world map: Missions opens a map of the world (Natural Earth's land outline, simplified, about 10 KB, drawn in
  code) with a pin for each town at its place: Mystic, Kinsale and Lindau from their maps' coordinates, the made-up
  US towns at made-up places. Pins show the stars won there, or a padlock and what opens them; a tap opens a card with
  the town's missions and a quick game there. Towns out of sight get a chip at the edge. It pans, pinches, glides and
  zooms like the town map. The list is still one tap away ("List"), and remembered.
- The map: warmer, clearer colors, buildings with soft shadows, a shaded shoreline, shadows under markers and people
  when zoomed in, icons drawn in code for every tool and marker, muzzle flashes, blood where zombies fall and rings
  where bites land (both fading), pulsing rings where the infected get out (an arrow at the edge if it's off screen),
  and the infection heat: a smooth red fog where zombies gather (the hidden bitten don't show).
- Motion: a flick keeps the map gliding; double tap and the mouse wheel zoom smoothly. Screens slide and fade in;
  buttons sink when pressed; dialogs rise into place; toasts slide in.
- The debrief reveals the stars one by one with a chime and counts the score up (a tap shows it all at once).
- Mission cards show a picture of their town (made in the background); the brief opens with one.
- A loading screen with the town's picture, a spinner and tips, while the town is built on a background thread.
- A short tour on the first mission (the tools, placing a squad, Start, the clock, orders): it waits for you at each
  step, can be skipped, and can be taken again from Help or Settings.
- The safe area: the map is drawn under a notch or camera hole, the bars and buttons kept clear of it.
- Every label fits a 360 dp phone, at the usual and the larger text size (a test draws every screen and checks every
  label against the screen, its button and the labels around it).
- Faster frames: labels and arrays kept between frames; a crowded frame (5,000 people, heat on) is 0.7 ms of the
  game's own work on the desktop and allocates under 400 bytes.
- Saves and progress from 2.2 carry on unchanged; the game plays exactly as 2.2 did.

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
