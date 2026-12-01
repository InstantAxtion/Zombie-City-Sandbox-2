# Changelog

Every release of Zombie City Sandbox 2, newest first. The version lives in one place, `Texts.VERSION` in
`src/core/com/instantaxtion/zcs2/v2/Texts.java`; `build.sh` makes the Android `versionName` from it and the
`versionCode` as major × 100 + minor × 10 + patch (2.0.0 is 200). The in-game "What's new" screen
(`Texts.WHATS_NEW`) says the same in a few lines. 2.3 was never released: its polish is part of 3.0.

## 3.1.0 (in progress)

### Fixes

Each has a regression test in `desktop/.../FixTests.java` (`./test.sh fix`); docs/V3_DESIGN.md says each new rule
where it belongs, tagged [O, 3.1].

- **A haven round the whole map won at once.** The lasso was clamped to the map, so a haven could wall in every
  home and every road out; the outbreak found nowhere to start and the battle ended on its first step with Legend.
  Havens now keep 2 plots off the map's edge (the lasso is clamped there, `Layout.canAddHaven` refuses an outline on
  the edge plots), and the outbreak always has at least one point: anywhere open outside every haven, else (a plan
  from before) the least-covered home. (`fix.haven-whole-map`)
- **Zombies never attacked barriers.** Their scent field treated barriers as nothing to reach, so a ring of barriers
  made a haven untouchable. The zombies' fields now cross a standing barrier at a price by its level (3 to 22 cells a
  cell), so zombies go round a barrier when that's shorter and batter through it when not; bloaters burst on
  barriers too. (`fix.barriers-attacked`)
- **Gates on 45° and slanted sides led nowhere.** A slanted side's wall plots step like stairs and touch the inside
  and outside only corner to corner, so a one-plot gate there connected nothing (none of a diamond haven's gates
  worked, and 3.0.2's lasso snaps to 45°). A gate now opens the wall plot beside it when it needs to (one gate, one
  $15), worked out on the 4 m cells as the battle moves people; a plot where no way through can be made is refused
  with a message, and tapping either plot of a two-plot gate removes it. Tested on a diamond, a square, real lassos
  (45° and 30° streets) and a free shape: every accepted gate leads people in and out and zombies can reach it.
  (`fix.gates-every-side`)
- **Lift choppers saved people with no haven.** With no intact haven they flew people out of town as saved. Now they
  take nobody while no haven is intact, make for another intact haven if theirs falls on the way, and keep people
  aboard if none is left. (`fix.lift-chopper`)
- **Guns shot zombies already killed that step** (the step's spatial hash still listed them, and their slots could be
  reused): units, marksmen, officers, the gun chopper, mines and oil, and zombies choosing whom to chase (the bitten)
  now skip whoever isn't what they look for. (`fix.no-shooting-the-dead`)
- **Gunfire was lost in a save.** What people had heard in the last second wasn't saved or hashed, so a battle read
  back could play on differently. It is now (battle state version 3; versions 1 and 2 still read, their hashes
  unchanged). (`fix.gunfire-saved`)
- **Airlift buildings took the sheltered first.** They now take people outside havens only. (`fix.airlift-outside-only`)
- **The adaptive assist stuck high, and plans over budget started.** Losses counted to 9 but the assist only to 3, so
  a win after five losses didn't lower it; they now count to 3 (and free play's assist is read from the record its
  results go to, which it wasn't). Retry kept the plan with less money: READY is refused while the plan costs more
  than the stage's money or the loadout more than its skill points (a message, and the figure over turns red and
  flashes), and a saved battle whose plan doesn't fit its stage isn't loaded. (`fix.adaptive-and-budget`,
  `fix.ready-over-budget`)
- **People aboard a lift chopper counted as neither alive nor saved.** They count as alive, and as saved if the
  battle ends while they're aboard. (`fix.lift-chopper`)
- **A zombie turned on a gate stood there for ever** (zombies can't stand on a gate) and kept the straggler countdown
  from starting. It now steps off the way its scent leads. (`fix.gate-zombie-steps-off`)
- **Smaller** (`fix.small`): wary people standing in a lane follow it, as the design says (calm and wary); on Brutal
  the gun chopper's bursts hit people within 3 m of its target (the design's "everything but the gunship hits people
  on Brutal"; the ability table now says so); the harm blasts do to people adds up as fire's did (a 10-damage mortar
  shell or rocket never hurt anyone before, even on Brutal); precinct officers reach 120 m (the reference's ~120 m;
  troopers and militia stay at 70 m). Documented, not changed: the mortar's 40 m dead zone, edge waves coming on top
  of the outbreak rather than instead of it, and the precinct cap of 30 (with why).
- **Divers followed a stale field.** The divers' field was made at Ready and read lower than the dry way, so the
  first divers headed for where people had been at the start until it was rebuilt; it now waits for the first divers.
  (Found by `sim.stragglers`, which also now moves the turning with the zombies it sets aside.)

Balance (`./test.sh balance`, the quick run): every game has the same result as in 3.0.2; the shares saved move by
under a point and the battle lengths shift (the bites and chases now go to people actually there, and one dead
zombie's slot is no longer shot at):

| Game | 3.0.2 | 3.1.0 |
|---|---|---|
| Prairie Watch 2, nothing | lost, 13.9 min | lost, 11.8 min |
| Prairie Watch 1 / 2, basic | won 35.7% Valor, 2.5 min / 40.6% Laurel, 2.1 min | won 36.2% Valor, 4.9 min / 41.6% Laurel, 15.9 min |
| Prairie Watch 3, good / excellent | won 34.3% Valor, 22.8 min / 55.0% Laurel, 17.3 min | won 34.3% Valor, 19.3 min / 55.1% Laurel, 18.4 min |
| Twin Rivers 2, nothing | lost, 11.4 min | lost, 10.7 min |
| Twin Rivers 1 / 2, basic | won 53.8% Laurel, 2.9 min / 40.6% Laurel, 10.4 min | won 54.6% Laurel, 6.1 min / 40.7% Laurel, 14.3 min |
| Twin Rivers 3, good / excellent | won 37.9% Valor, 19.8 min / 60.1% Legend, 20.1 min | won 38.0% Valor, 23.2 min / 60.2% Legend, 21.0 min |

- **No British towns, accurately.** The United Kingdom's outline is OpenStreetMap's boundaries (GB, Northern
  Ireland, Man, Jersey with the Écréhous and Minquiers, Guernsey, Gibraltar, the territories and the Cyprus bases),
  buffered at sea and exact on land borders (`tools/uk-outline.py`, `UkOutline.java`); a box is refused if it overlaps
  it anywhere, not only at its corners; Overpass's `is_in` is a second check. Rosslea and Newtownbutler are refused;
  Lifford, Blacklion, Pettigo, Carlingford and La Línea are not. Picks that wrap the date line or a pole are refused.
- **Pinch over a drawing tool**: a second finger gives up the lasso (or caltrops) and the gesture only pans and
  zooms until every finger is up, whichever lifts first; nothing stays stuck on screen.
- **Downloads**: Cancel drops the connection and leaves at once; a 200 answer with a runtime error says the service
  is busy; ways missing nodes are left out (many: the answer is refused); a building multipolygon's inner rings are
  courtyards, not buildings; unplayable places (no people, no streets, one building or a lake over the box) aren't
  kept; friendly messages instead of raw errors; Retry-After honoured; a second Overpass server; progress from the
  bytes on the wire; 35 MB cap, compact node storage, only the tags used, no huge relations; out of memory says so.
- **Saves survive a power cut**: synced before the rename, nothing deleted first, a .bak of the game, the places list
  and each place, read when the file is damaged or missing. Places live in `places/` and are backed up with the game
  (3.0's are moved there), so a restored save finds its town.
- **Android**: one audio thread at a time, the sounds made once, audio focus, quiet when headphones come out or the
  app is away; system-bar and gesture insets (Android 15 edge to edge); 60 fps cap on 120 Hz screens; the screen kept
  on only in planning and battles; no static reference to the activity; a 3:4 column on landscape tablets; a cheap
  map scan at start. `RELEASE=1 ./build.sh` refuses a platform older than android-34.

## 3.0.2 (2026-12-01)

No limit on what you place, havens that look like walled safe zones, and people you can see.

- **No count limits.** Money (and skill points for abilities) is the only limit on what the player places, in
  planning and in battle. Gone: the haven limit (2, or 5 with the Extra havens edge, and its "No more havens"
  refusal), 8 lanes and 6 rally points (and their "No more ..." refusals), only 16 precincts and 8 loudspeakers
  working in a battle, 96 officer groups (more spilled into the last one), 64 scheduled ability arrivals (a full
  loadout has 65 charges), havens nested deeper than 16 (shelter, free reloads and class buildings looked no further), and the plan file's own bounds (64 havens, 4,096 barriers,
  lanes or rally points). Still refused: overlapping havens, a lasso too small, a unit on an occupied building or off
  a building, hazards off the street or on something, gates off a wall or under a building, anything unaffordable,
  levelling past a unit's top tier or an ability past level 5. Kept as they were: a precinct's 30 officers at a time
  (a spawn limit, `Rules.PRECINCT_CAP`) and the mortar, long gun and rocket rack prices rising with each one placed.
- **Free havens** replaces the Extra havens edge (same number, so plans and progress naming it load as before): no
  $100 for each haven after the first. A five-haven plan saves $400, about what three extra havens were worth to a
  plan that used them.
- **Nothing breaks with large counts.** Lanes', rally points' and loudspeakers' fields are kept only in the box they
  are followed in, built through one shared buffer (a whole-town field each was 2 MB on stage 5); guides are numbered
  far apart (lanes from 99 on read as rally points before); a sheltered person's haven is a short (a byte overflowed
  at 128 havens); officer groups and agent slots are sized from the plan at Ready. Still nothing allocated a step. The
  battle state in a save is version 2; 3.0 and 3.0.1 saves still load and play on exactly as they would have.
  Stage 5 with 20 havens, 300 units, hundreds of hazards, 20 lanes and 20 rally points: a step 1.2 ms on average
  (worst 6 ms), Ready 0.16 s, a layout 7 ms, a frame's own work under 1 ms, a 917 KB save.
- **Havens look like walled safe zones.** The lasso becomes a clean outline: simplified, sides turned to the streets'
  direction (or 45 degree steps) when near it, corners where the straightened sides meet, no spurs or one-plot bumps,
  always one loop that doesn't cross itself. It's drawn as that outline, not as plot squares: a light even tint
  inside, a continuous wall line with round joins on a light halo, thicker and darker by level, posts along it close
  up; barriers as clean straight lines; gates as gaps between posts with the gate sign; hurt walls amber then red
  with cracks; a fallen stretch a dashed red gap with a warning sign; the selected haven lit with corner handles;
  havens inside havens a deeper tint. While you draw, the clean shape and its price (or why it can't go there) show
  under your finger.
- **People and zombies are easy to see.** Solid dots in a dark outline at every zoom: at least 5 dp across (2.5 dp
  radius) far out, where crowds read as outlined clusters, up to 13 dp close in. Calm white, panicked amber, safe
  green, zombies a saturated red and a size bigger, bloaters orange, plated gold, divers cyan, the turning pink,
  officers blue and militia violet in a white ring; the color-blind set matches by lightness, rings and size. The
  planning view shows each home's people the same way, green once a haven holds them.
- **Balance**: the bots plan one haven and never reached the old rally limit, so the quick balance run is unchanged
  (basic wins stages 1 and 2 with Valor or Laurel, good wins stage 3 with Valor, excellent with Laurel and Legend);
  no prices changed.
- **Tests**: `nocap.*` places past every old limit (20 havens, 20 nested, 12 lanes and 9 rally points through the
  screen, 24 precincts and 12 loudspeakers), loads a 3.0.1 save (`desktop/testdata/save-3.0.1.zcs`) and plays it on
  to 3.0.1's own numbers, times the big stage 5 plan above, and checks the lasso's outlines.

## 3.0.1 (2026-11-30)

Balance and pacing. The 3.0 balance run (`./test.sh --balance 2`) had the bots lose from stage 3 or 4 of every
campaign, every bot lose Stone Cove 4 and 5 and Island Gate 4 and 5, and many late battles run to the hour's safety
cap. The causes and the changes, each explained in `docs/V3_DESIGN.md` section 16:

- **The outbreak fans out.** People already running from zombies count 100 m farther on the zombies' scent, and
  everyone 16 m farther for each zombie near them, so the horde spreads to the people nobody has reached instead of
  marching as one stack behind a fleeing crowd. People who ran are winded for 6 s (they walk, and can't run again).
  Doing nothing now loses a stage in 9 to 20 minutes (21 to 60 in 3.0).
- **Battles end.** Once every haven has fallen the stage is decided at once (won only if enough were flown out). A
  broken horde (a twentieth or less of all the zombies still up) collapses 40 s later whatever its last ones do. With
  nobody left outside, zombies on their way to a haven keep the battle going however far they are. No bot game
  reaches the hour's cap (46 of 150 did in 3.0); the median battle is 14 minutes (42 in 3.0).
- **Walls matter.** At most 10 zombies batter one plot at once (in 3.0 a whole horde stacked on one plot); walls are
  500 to 8,000 HP (from 250 to 4,000).
- **Money follows the ground.** The money formula counts the crowd each stage's ground holds at stage 1's density
  (our people are a sample): $1,545, $2,017, $2,714, $3,697 and $4,692 for stages 1 to 5 (stage 5 was $2,909).
  Skill points still count the people on the map.
- **Swarm knots sized to the crowd**: one in 400 of the stage's people (4 on stage 1 to 18 on stage 5; 30 on every
  stage in 3.0).
- **Outbreaks under the guns**: when the guns reach every home, the outbreak starts where they reach least (3.0 picked
  anywhere, so stage 1 could be over in seconds).
- **An excellent bot** for the balance run: it weighs havens by people, class buildings and how many wall plots
  zombies could reach, plans the best few in full (gates on every street, rally points, a loudspeaker, mines on the
  bridges and in the streets at the wall, caltrops, mortars, riflemen covering every exposed plot, marksmen, walls
  raised) and keeps the one that did best on a practice outbreak; in battle it drops troopers on nearby outbreaks,
  strikes swarm knots and crowds clear of people and walls, and calls the gunship over the horde. The good bot now
  spreads its riflemen along the walls zombies can reach. The balance run uses every core and reports minutes and caps.
- **Balance tests** (`./test.sh balance`): the rules above, and a quick run of the four bots on the two made-up towns
  with the result each must reach and no battle past 45 minutes.
- **Screens**: the stage card says the share to save ("To clear it: save 4% or more") instead of "Lost under 4%
  alive"; the loadout's ability lines fit a 360 dp phone ("2 SP: Six bombs in a strip: hits everyone"); the
  countdown says when the horde is broken; Help explains the new endings and gives walls' price as $2 a plot (it
  said $1).

The balance run, 50 games a bot (wins; badges of the wins):

| Bot | Won, 3.0 | Won, 3.0.1 | 3.0.1 wins by stage (1 to 5, of 10 each) | 3.0.1 badges of the wins | Games at the 60-minute cap, 3.0 → 3.0.1 |
|---|---|---|---|---|---|
| nothing | 0 | 0 | 0, 0, 0, 0, 0 | | 6 → 0 |
| basic | 24 | 22 | 10, 7, 2, 2, 1 (3.0: 10, 6, 6, 2, 0) | Honor 3, Valor 9, Laurel 8, Legend 2 | 22 → 0 |
| good | 32 | 39 | 10, 10, 8, 8, 3 (3.0: 10, 9, 3, 5, 5) | Steel 2, Honor 5, Valor 6, Laurel 19, Legend 7 | 18 → 0 |
| excellent | (new) | 48 | 10, 10, 10, 10, 8 | Steel 3, Honor 1, Laurel 22, Legend 22 | 0 |

Battle length (all 200 games): 3.0 median 42 minutes, 31% at the cap; 3.0.1 median 14 minutes, 90% within 32,
longest 48. Every stage is won by the excellent bot at least once (Stone Cove 5 and Island Gate 5 one of two); the
good bot wins stage 5 of Prairie Watch, Island Gate and Twin Rivers once each, with Steel or Honor.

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
