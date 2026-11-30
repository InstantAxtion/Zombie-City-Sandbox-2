# Changelog

Every release of Zombie City Sandbox 2, newest first. The version lives in one place, `Texts.VERSION` in
`src/core/com/instantaxtion/zcs2/v2/Texts.java`; `build.sh` makes the Android `versionName` from it and the
`versionCode` as major × 100 + minor × 10 + patch (2.0.0 is 200). The in-game "What's new" screen
(`Texts.WHATS_NEW`) says the same in a few lines.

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
