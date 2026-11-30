# Zombie City Sandbox 2, version 3.0: design

Version 3.0 rebuilds the game around a different way of playing: **plan a walled defense on a real town, press
Ready, then fight the outbreak in real time with what you planned and a few called-in abilities.** The aim is to
play like the PC horde-defense game described in `docs/research/PC_GAME_MECHANICS.md` (called "the reference" here)
as closely as possible *mechanically*: the same rules, numbers and formulas where they are known, the spec's section
13 defaults where they are not. Everything the player sees is ours: names, words, look, icons, layout, scenarios.
Nothing of the reference's name, art, text or campaign content is used.

Tags after a rule say where it comes from: **[R]** the reference (an [OFFICIAL] or [MULTI] fact in the spec),
**[R?]** a weaker fact in the spec ([SINGLE]/[WIKI?]), **[D]** the spec's section 13 default, **[O]** our own choice
(the reference doesn't say, or we changed it for a phone; each is explained).

## 1. The loop

```
 Campaigns / Free play ─▶ pick a town and stage ─▶ PLANNING (paused: walls, gates, units on buildings, traps,
       ▲                                           corridors, holds, loadout of skill points) ─▶ READY
       │                                                                                          │
       └── RESULT (saved %, badge, kills, unlocks) ◀── BATTLE (real time, pause, ½× 1× 2× 4×; abilities, stances,
                                                               marksman aim, detonations; no money) ◀┘
```

* A **campaign** is five **stages** on one town, each a larger square around the same place [R]. Each stage is a
  fresh battle: nothing carries over but what is unlocked [R]. Stages open in order; Retry replays a stage with new
  outbreak points [R].
* **Free play** is any town (bundled, downloaded from anywhere in the world but the United Kingdom, or made up) at any
  stage size, with optional **rule changes** (mutators) [R]; a game with rule changes is unranked [R].

## 2. Names (ours) for the reference's mechanics

| Reference mechanic | Ours | Notes |
|---|---|---|
| Safe zone | **Haven** | walled area drawn on the plot grid |
| Wall section / gate | **Barricade** / **Gate** | |
| Standalone wall | **Barrier** | a wall line not part of a haven |
| Garrison | **Riflemen** | |
| Sniper | **Marksman** | |
| Turret | **Autogun** | |
| Mortar | **Mortar crew** | |
| Howitzer | **Long gun** | unlockable |
| MLRS | **Rocket rack** | unlockable |
| Spikes / mines / oil / C4 | **Caltrops** / **Mine** / **Oil slick** / **Charge** | street hazards |
| Evac corridor / hold | **Lane** / **Rally point** | |
| Paratroopers | **Air drop** | ability |
| Call to Arms | **Muster** | ability |
| Seek & Destroy | **Sortie** | ability |
| Bomber airstrike | **Bomb run** | ability |
| Cruise missile | **Pinpoint strike** | ability |
| Fire bomb | **Firebomb** | ability |
| Gatling helicopter | **Gun chopper** | ability |
| Medevac helicopter | **Lift chopper** | ability |
| Gunship | **Orbit gunship** | ability |
| Controlled Demolition | **Demolish** | ability |
| Police station | **Precinct** | building class |
| Broadcast | **Loudspeaker** | building class |
| Militia | **Armory** | building class |
| Radio tower | **Relay mast** | building class |
| Budget / Reduced cost | **Market** / **Surplus** | building classes |
| Supply / Command post | **Depot** / **Command** | building classes |
| Repair / Medic | **Workshop** / **Clinic** | building classes |
| Airport / station evacuation | **Airlift** | building class |
| Fuel depot | **Fuel store** | building class (explodes) |
| Officers (police, paratroopers, militia) | **Officers**, **troopers**, **militia** | agents that walk and shoot |
| Mutants: explosive / shielded / swimmer | **Bloater** / **Plated** / **Diver** | |
| Mosh pit | **Swarm knot** | where mutants form |
| Badges | **Grit, Steel, Honor, Valor, Laurel, Legend** | our tiers (section 9) |
| Hardcore / Ultra Hardcore | **Hard** / **Brutal** | |
| Perks | **Edges** | |

## 3. Time and space

* **Battle time** is real time at 1× [R]: a fixed step of **0.1 s** of game time; 10 steps a second at 1×, 5 at ½×,
  20 at 2×, 40 at 4× [R speeds]. Planning is paused [R]. The battle can be paused, and abilities, stances and aims can
  be set while paused (a tactical pause) [R].
* The town is the 2.x **4 m cell grid** (`Town`): road, path, ground, park, building (solid), water (solid), plus
  **bridge** cells (a road or path over water) grouped into **bridges** [R].
* Barricades are drawn on an **8 m plot grid** (2 × 2 cells), priced **$1 a 4 m cell of wall, so $2 a plot** [R "$1 a
  cell"; the reference's cell size is unknown, our grid's cell is 4 m [O]].

## 4. Money and skill points

* **Money** per stage: `money = 1000 + 6000 · C / (C + 15000)`, C = civilians on the map, rounded to the dollar [R].
  No income in battle [R]. Money doesn't depend on earlier stages [R].
* **Skill points** (SP) per stage: `1 + 1·√(min(C, S)/10000) + 9·max(0, √(C/10000) − √(S/10000))`, rounded up,
  plus 1 per stage after the first [R formula, R iOS "SP rises every stage"; the shift point S = 4000 and the
  rounding are ours [O]]. SP buys ability levels in the **loadout**; it can be moved between abilities freely while
  planning [R]; unspent SP is wasted [R].
* **Refunds**: while planning anything placed can be removed for its full price [R].

## 5. Havens (safe zones), barricades and gates

* A **haven** is a closed outline drawn with a finger (a lasso), snapped to the plot grid. The plots it crosses are
  its **barricades** ($2 a plot); the plots inside are its **interior** [R]. At most **2 havens** (5 with the Extra havens edge)
  [D]; each haven after the first costs **$100** more [R?].
* **Gates**: tap a barricade plot to make it a gate ($15) [R?]. Civilians and officers pass gates; zombies don't. A
  haven **with no gate is closed**: nobody outside can get in [R]. The game warns when a haven has no gate [R tutorial].
* **Barricade HP**: level 1 has 250 HP a plot; each level doubles it, up to level 5 (4,000 HP) [O: the reference
  lets walls reach thousands of HP]. Levelling up a plot from level L costs $2·L [O]. Plots under a building are part
  of the building: they can't be attacked [R].
* **Breach**: when any barricade plot (or gate) of a haven falls, the whole haven is **breached** [R]: the hole
  opens, its people scatter in panic (only an intact haven inside it, or another intact haven, can save them [R]),
  units on its buildings lose their free reloads [R], and its class buildings stop working [R]. A breached haven
  stays breached.
* **Inner havens**: a haven drawn inside another is nested; when the outer one is breached, its people run to the
  inner one's gates [R].
* **Starting protection**: civilians whose home is inside a haven start inside it [R]. The top bar shows the
  protected population (%) and the coverage [R]. If under 4% start protected, READY warns [R].
* **Barriers**: a straight wall line (a drag), $2 a plot, same HP and levels, no gates [R].
* **Resupply**: a unit on a building at least half inside an intact haven has **unlimited reloads**; autoguns never
  reload anywhere [R]. A unit outside costs **20% more**, has **3 reloads** and fires its first shot **12 s** after
  Ready [R price, R? delay; 3 reloads [O]].

## 6. Buildings, units and hazards (planning, paid in $)

Units go **on real buildings** (tap a footprint); one unit per building; **units are never moved** [R]. Footprint
area A (m²) and height h (m, from levels × 3.2 m, at least 4 m) set range and some prices [R]. Buildings don't block
fire [R].

| Unit | Price | Range | Fire | Notes |
|---|---|---|---|---|
| Riflemen | $15 + A/100 [R "$15+, bigger costs more"] | 90 + 3.5·√A m, at most 360 [D formula; R? 262 m] | 5 dmg [R], 4 shots/s, magazine 180 [R?], reload 6 s | level up $20: magazine +90 [R bigger magazine] |
| Marksman | $36 [R] | 220 + 8·h m, at most 520 [R? 400 m, height matters] | 80 dmg [R?], every 0.4 s [R?], magazine 20 [R?], reload 4 s | fires only inside its **aim cone** (60°, set by dragging) [R]; Nearest / Farthest first [R?]; mutants first [R?] |
| Autogun | $90 + A/50 [R $90 base] | 70 + 2.5·√A m, at most 250, height doesn't matter [R] | 4 dmg, 20 shots/s (5× riflemen) [R?] | 1,000 rounds, never resupplied [R]; level up $60: +1,000 [R]; 3 s spin-up [R?] |
| Mortar crew | $270, +$30 for each one already placed [R price rises] | 160 + 15·h m, at most 630 [R?] | 10 dmg in 40 m with falloff [R?], 4 shells 2.5 s apart, 20 s reload [R?] | level up $150: 30 dmg and 3× faster [R?] |
| Long gun (unlock) | $2,000, +$400 each [R] | whole map, not within 200 m [R] | 120 dmg in 70 m, every 12 s [R?] | damages bridges [R]; level up $800: 200 dmg |
| Rocket rack (unlock) | $600, +$100 each [O] | 700 m, not within 100 m [O] | 12 rockets of 10 dmg in 20 m each, every 30 s [R?] | level up $300: 30 dmg [R] |

Hazards on streets (road, path or bridge cells):

| Hazard | Price | Effect |
|---|---|---|
| Caltrops | $1 a cell [R?] | 2 dmg every 0.5 s to a zombie on it and half speed; wears out after 60 hits [R damage and slow, durability] |
| Mine | $15 [R? one report] | a zombie within 3 m arms it; 3 s later it blows: 40 dmg in 15 m [R?], 150 to a bridge [R heavy mining breaks bridges] |
| Oil slick | $40 [O] | lit by a zombie or a blast: burns 25 s, 8 fire dmg/s in 14 m, ignores plating [R]; civilians flee fire [R] |
| Charge | $500 [R] | set off by Detonate (one) or Detonate all, not in the first 15 s [R]: 200 dmg in 25 m to **everything** [R], 1,500 to a bridge, 200 to barricades [R] |

Price modifiers [R]: outside a haven ×1.2; within a **Market**'s reach (250 m) ×0.8; on a **Surplus** building ×0.4.

### Lanes and rally points [R]

* **Lane**: drag from start to end; width 40 m by default (20 to 80 with the slider). $30 + $0.0025 a m² ($60 for
  300 m at 40 m wide, $130 for 1 km) [R]. Calm and wary civilians standing in it walk along the streets to its end,
  and through a gate if one is near the end [R]. Lanes chain: one ending inside another hands people on [R].
* **Rally point**: a circle (60 to 300 m); $20 + $0.80 a meter of radius [R?]. Calm civilians in it slowly walk along
  the streets to its middle third, and through gates on the way [R]. A lane crossing it takes only the people standing
  in the lane [R].

### Building classes [R]

Some buildings have a **class**, picked from OpenStreetMap tags and size when the town is built (deterministic, so
every player gets the same). A class building works only when **wholly inside an intact haven** [R] (the planning
overlay shows which ones would). Colors are ours: civic blue-violet, economy amber, support pink.

| Class | From | Effect while working |
|---|---|---|
| Precinct (civic) | police; a town hall may be set to Precinct or Loudspeaker [R choose] | an officer every 2 s, up to 30 per precinct [R ~2 s; cap scaled to our towns]; 5 dmg, 70 m, 1 s, unlimited ammo [R]; stance Guard or Pursue [R] |
| Loudspeaker (civic) | town hall, school | calm civilians within 400 m head for the nearest reachable gate, or else to the building [R]; ignores the panicked [R]; two may not overlap: the second doesn't work [R] |
| Armory (civic) | military, prison | when its haven is breached, 35% of the people inside come out armed as militia [R] (not counted as saved [R]) |
| Relay mast (civic) | power, tall towers (8+ levels) | units on buildings within 300 m get +50% range; a second mast +25% [R] |
| Airlift (civic) | station, hospital over 1,500 m² | 5 civilians a second within 200 m are taken out and count as saved (500 m on stage 5) [R] |
| Market (economy) | large retail and commercial | units placed within 250 m cost 20% less [R] |
| Surplus (economy) | 1 house in 40 (by a hash) | the unit on it costs 60% less [R] |
| Workshop (economy) | industrial | barricades within 275 m heal 40 HP/s [R] |
| Depot (support) | warehouse | guns within 250 m reload twice as fast [R faster] |
| Command (support) | large office | planning units within 250 m fire 25% faster [R] |
| Clinic (support) | hospital, clinic | officers within 250 m survive their first bite [R] |
| Fuel store (hazard) | fuel | blows up when an explosion reaches it: 55 m + 1.3·√A, at most 200 m, 300 dmg to everything [R? formula scaled] |

At most a few of each class per town (the biggest qualifying buildings first) so they stay special [O].

## 7. Abilities (skill points, used in battle)

Each ability has **levels** bought with SP; a level adds charges or units [R]. Called-in strikes and drops show an
arrival countdown [R]. The **Quick deploy** edge halves arrival times [R].

| Ability | SP a level | Per level | How | Hits |
|---|---|---|---|---|
| Air drop | 2 [R] | 20 troopers [R] | tap a spot: they land over 10 s [R] in a 40 m circle; Guard or Pursue [R] | zombies only |
| Muster | 2 [R] | 1 charge | tap: 25% of civilians within 120 m become militia [R]; locked 15 s, 30 s between [R] | — |
| Sortie | 2 [R] | 1 charge | tap a Riflemen building: it empties into 8 troopers on Pursue; the post is gone [R] | zombies only |
| Bomb run | 2 [O] | 1 charge | drag a strip (or tap): 6 bombs along it, 40 m blasts, 200 dmg, after 5 s [R? scaled] | **everything** [R] |
| Pinpoint strike | 2 [O] | 4 charges [R] | tap: 25 m blast, 300 dmg, after 3 s | **everything** [R] |
| Firebomb | 2 [O] | 1 charge | tap: 50 m of fire for 30 s, 10 fire dmg/s; civilians flee it [R] | **everything** [R] |
| Demolish | 2 [O] | 1 charge | tap a building: it falls; 1,500 dmg to bridge cells within 20 m; units on it are lost [R] | **everything** under it [R] |
| Gun chopper | 3 [O] | 1 chopper | flies to the densest crowd, 200 rounds, leaves 30 s to rearm and comes back; kills plated outright [R] | zombies only [R] |
| Lift chopper | 3 [O] | 1 chopper | automatic: lands by the biggest group of civilians outside havens, takes up to 60, drops them in the nearest intact haven, repeats [R] | — |
| Orbit gunship | 4 [O] | 1 gunship | tap a spot: circles it (150 m) and fires 12-missile barrages at the densest crowd; 60 s on, 30 s away [R] | zombies only; never walls or units [R] |

**Friendly fire** [R, v0.44 matrix]: self-aimed weapons (mortars, long gun, rocket rack, mines, oil, choppers,
gunship, Volatile officers) spare civilians, officers and barricades, **except on Brutal**, where everything but the
gunship hits them. Player-aimed weapons (bomb run, pinpoint, firebomb, demolish, charges) hit everything on every
difficulty. Riflemen, marksmen, autoguns and officers never hit people [R].

## 8. Zombies and civilians

### Outbreak [R]
* Stage s has `1 + s` outbreak points (Hard and Brutal: one more) [D], each of 1 to 3 zombies [R], at random homes
  outside every haven, at least 60 m from barricades and out of reach of every planned gun but artillery [O: the
  reference doesn't say; players there ring outbreaks with paratroopers at the start, so they aren't covered; with
  nearly everything walled in, they come in where roads leave town]. Points are drawn from the seed and the attempt number, so a retry moves them [R]. They're hidden while
  planning and revealed at Ready [D, uncertain in the reference]. After a breach, a retry shows up to 3 red flags
  where the havens fell [R].
* **Infection** is a bite: a zombie within 1.5 m bites every 1 s; the victim turns 1 to 2 s later [D] (frozen while
  turning). Officers turn too unless a Clinic saves them once [R].

### Zombie HP [R]
`hp(t) = min(cap, 1 + growth · minutes)`: Normal growth 3/min cap 30 [R]; Hard 4/min cap 40, Brutal 5/min cap 50 [O].
Every zombie has the current hp minus the damage it has taken. Mutants have 3× hp, at most 90 [R?].

### Movement [R]
* Zombies walk the street network: open cells (road, path, bridge, ground, park), never buildings or water [R]. Their path
  field runs over every open cell, and they keep to the streets because the streets are what connects [O]. Speed
  2.5 m/s, a touch faster than a panicked person (2.4 m/s, zig-zagging) and about twice a calm one (1.3 m/s) [O: the
  spec's default (zombies 1.1 × calm, panicked a little faster than zombies) left our smaller towns' outbreaks crawling;
  the reference's outbreaks are "quick-spreading" [R]; this is the main tuning deviation].
* They see people within 50 m [D] and chase the nearest; otherwise they follow a **scent field** to the nearest
  people outside havens or to haven barricades, the weaker barricades first (a plot's HP adds to its distance) [R:
  drawn to crowds and perimeters, weak sections first]. At a barricade or gate they attack it: 2 HP a second each [O].
* **Bridges** are the only way over water [R]. Bridges have HP (2,000 for a bridge; 28% with the Brittle bridges edge
  [R]); blasts that can hurt structures (charges, mines, long gun, bomb run, pinpoint, demolish) damage the bridge
  cells they reach; a bridge at 0 HP falls: its cells become water and everyone on it drowns [R].
* **Landlocked**: a zombie that can reach no people and no haven doesn't keep the battle going (section 9) [R].

### Mutants (stage 2 on) [R, R? numbers]
Every 15 s, with a chance of 0% (stage 1), 5, 10, 15, 20% (stage 5) (+5% Hard and Brutal), a **swarm knot** forms
on the biggest group of zombies at least 80 m from any haven: a red ring with a 10 s countdown. If zombies are still
in it then, up to 30 of them within 30 m mutate (scaled from 150 for our towns): 40% bloaters, 20% plated, 40%
divers. Killing them first stops it [R].
* **Bloater** (orange): at a barricade it bursts: every barricade plot within 9 m loses 10% of its maximum HP, and it
  dies [R].
* **Plated** (pale gold ring): every hit does 3 less damage (riflemen 2, autogun 1), fire ignores it, the gun chopper
  kills it outright; 30% faster [R].
* **Diver** (cyan): crosses water at 60% speed when no dry way reaches its prey [R].

### Civilians [R]
* **Calm**: milling near home; follow lanes, rally points, loudspeakers; walk into a haven through a gate within 60 m
  on their own [R].
* **Wary** (zombie within 70 m, or gunfire within 60 m): walk away from it [R v0.43.1].
* **Panicked** (sees a zombie within 40 m [D], or fire): run (2.4 m/s, zig-zagging) away from the nearest zombie for 10 s,
  renewed by new threats [R?]; head for an intact haven's gate within 150 m unless that leads toward a zombie [R].
  Lanes and rally points don't steer the panicked [R].
* **Sheltered**: inside an intact haven they mill about inside. If the haven is breached they panic and look for an
  intact inner haven [R].
* Civilians are **saved** at the end if they are inside an intact haven, or were taken out by an Airlift building or
  a Lift chopper [R]. Militia and troopers are not saved [R].

### Officers
Troopers (Air drop, Sortie), officers (Precinct) and militia (Armory, Muster) walk the streets, see 70 m, shoot 5 dmg
once a second with unlimited rounds [R]. **Guard**: stay within 30 m of their post. **Pursue**: walk toward the
nearest zombie (along a field from the zombies) and back off when one is within 12 m [R kiting]. No move orders [R].

## 9. Winning, losing and the score

* **Win** when every zombie is dead [R]. **Straggler countdown**: after 10 s with no kill, bite or barricade hit, a
  30 s countdown starts ("stragglers collapse in"); any of those resets it; at 0 the rest die and the battle is won
  [R]. **Landlocked**: when no living zombie can reach any people or haven for 60 s, the battle is won [R].
* **Lose** when the civilians still alive and unbitten fall under the stage's **minimum** (4% on stage 1, rising to 8%
  on stage 5) [D], or when the battle is won with fewer saved than the minimum [O].
* **Score** = saved ÷ the civilians the stage started with [R]. Kills are listed per unit and in total [R].
* **Badges** (our tiers): **Grit** over 0%, **Steel** 8%, **Honor** over 17%, **Valor** over 25% [D thresholds],
  **Laurel** 40%, **Legend** 60% [O, our higher tiers].

## 10. Difficulty, modes, unlocks

* Difficulty is two choices [R]: **Fixed** or **Adaptive** (each loss in a row on a stage raises an assist level, up
  to 3: +10% money each and zombie hp growth −10% each; a win lowers it [R behavior, numbers O]) × **Normal**, **Hard**
  (unlocked once any campaign is cleared [R iOS]) or **Brutal** (also friendly fire for self-aimed weapons [R]).
* **Unlocks** come from clearing stages (any mode but rule-changed free play) [R]:

  | Stages cleared | Unlocks |
  |---|---|
  | 0 | Riflemen, Marksman, Autogun, Caltrops, Mine, Lane, Rally point; Air drop, Bomb run |
  | 1 | Mortar crew, Muster |
  | 2 | Oil slick, Pinpoint strike |
  | 3 | Charge, Sortie |
  | 5 | Rocket rack, Gun chopper |
  | 7 | Lift chopper, Firebomb |
  | 9 | Long gun, Orbit gunship |
  | 12 | Demolish |

  **Edges** (perks, one per game, picked in the loadout) open by clearing a campaign [R]: Extra havens (+3 havens),
  Brittle bridges (bridges at 28% HP), Quick deploy (abilities arrive in half the time), Volatile officers (an officer
  who is bitten bursts: 40 dmg in 12 m, self-aimed) [R].
* **Free play rule changes** [R]: money ×0.5–3, SP +0–10, zombie hp growth, hp cap, zombie speed ×0.7–1.5, outbreak
  points, zombies walk in from the map's edge in waves, straggler timers. Any change makes the game unranked.
* Not in 3.0 [O]: co-op, the daily challenge, a map editor and workshop, deploy-slot limits (the phone's tool tray
  scrolls instead), Rally (speed-up), tank/APC/bus, the nuke, battleships and railguns.

## 11. Towns and the world map

* Bundled: **Mystic** (Connecticut, USA), **Kinsale** (Ireland), **Lindau** (Germany) and generated US towns, all
  playable offline. No British towns.
* **Any place**: the world map (Natural Earth land, drawn in code) takes a tap anywhere; the United Kingdom (Great
  Britain, Northern Ireland and the islands around them, and the Crown dependencies) is refused with a message. The
  game asks the **Overpass API** once (one request, 60 s timeout, a box about 1.6 km across, `User-Agent:
  ZombieCitySandbox2`, nothing about the player), converts the answer on the phone with the same code as the desktop
  `OsmImport` (now in core), and keeps the result as a `.zcm` in its files: it plays offline from then on. The box is
  the stage 1 to 3 size; stages 4 and 5 use the whole download. "© OpenStreetMap contributors (ODbL)" shows on the
  picker, the map and in Help.

## 12. Screens (portrait, 360 dp and up)

* **Main**: Continue, Campaigns, Free play, Unlocks, Settings, Help.
* **Campaigns**: the world map with a pin per campaign town (salvaged 2.3 picker); a card lists the five stages with
  badges and locks. **Free play**: the world map in "pick any place" mode plus the town list; then a setup card (stage
  size, difficulty, rule changes).
* **Planning**: top bar: money, SP, protected %, coverage. Map. Overlay chips (Height, Classes). A scrolling tool
  tray: Haven, Gate, Barrier, Level up, units, hazards, Lane, Rally point, Remove; Loadout; READY.
* **Battle**: top bar: clock, alive %, saved %, zombies, zombie hp. Bottom: pause and ½× 1× 2× 4×, ability chips with
  charges and countdowns, Detonate all; a selection card for a unit (kills, ammo, reloads, marksman aim and target
  mode, precinct stance), a trooper group (stance) or a haven (HP, gates, people).
* **Result**: saved %, badge, kills by unit, unlocks; Next stage, Retry, Back to planning (same outbreak), Menu.
* **Unlocks** (adapted Progress screen): stages cleared, the unlock track, edges, every campaign's badges.
* **Settings**: master, effects, ambience volumes; sound on/off; crowd noise; vibration; larger text; color-blind
  colors; frame rate; take the tour again; reset progress (asks first).
* **Tutorial**: a guided first stage (draw a haven, add a gate, place riflemen, set a loadout, Ready, pause and speed,
  use an ability), skippable.

## 13. Look and sound

Top-down data map from the cached tile renderer: real building footprints, streets, water, parks, in our own palette
(warm paper ground, slate buildings, cool water). Overlays: **Height** (buildings shaded light to deep teal by
height) and **Classes** (class buildings in their group color with a small glyph). People are dots: civilians
off-white with a dark rim, panicked lilac, zombies crimson, bloaters orange, plated gold-ringed, divers cyan,
officers and troopers blue, militia indigo. Havens: a filled tint with a barricade line colored by HP, gates as
gaps with posts. Range rings and the marksman's cone when selected. Sound and vibration: the 2.3 synthesizer and
mixer (shots by weapon, blasts, groans, screams, breach buzzer, aircraft), patterns for breach, loss and win.

## 14. Engineering

* **Determinism** [kept]: one seeded `Rng` in the simulation; fixed step; agents in index order; only + − × ÷ and
  sqrt; field jobs with fixed budgets. Battle commands (ability use, stance, aim, target mode, detonate) are stamped
  with their step and logged: plan + seed + command log = the whole battle. `Sim.hash()` covers the state.
* **No allocation per step**: structure-of-arrays agents; preallocated fields, queues, buckets and effects rings;
  measured with the JVM's per-thread allocation counter in tests.
* **Fields** (distance maps on the 4 m grid, worked in jobs of a fixed number of cells a step, the old one used until
  the new one is ready): the **scent** field (zombies; streets cheaper), the **diver** field (water passable), the
  **gate** field (civilians to intact havens' interiors through gates), the **hunt** field (officers to zombies),
  and one per lane, rally point and loudspeaker (made at Ready).
* **Saves** [kept]: magic, version 4, CRC-32, written to a temp file and renamed; 2.x saves are refused with a
  message. **Progress**: "ZCSP" version 2 (stage results, assist levels, settings of free play), CRC, backup copy;
  2.x progress doesn't carry over (the game it measured is gone).
* **Performance target**: 5,000+ agents at 60 fps; measured in `perf.*` tests (sim step and frame cost) and reported in
  the changelog.

## 15. Tests

Every rule above has a test (`./test.sh`): money and SP formulas; plot grid, lasso snapping, barricade costs and HP;
gates and closed havens; breach of one plot breaching the haven, scattering and lost resupply; nested havens; class
buildings working only when wholly inside; resupply ≥ 50% inside; autogun ammo; prices and modifiers; outbreak
points; infection and turning; zombie hp growth and cap; water and bridges, a fallen bridge drowning and
landlocking; win timers (quiet, countdown, landlocked) and loss; scoring and badges; friendly fire by weapon group and
difficulty; abilities; mutants; determinism and save/load mid-battle; OSM conversion of a fixture through the
on-device path; the United Kingdom block; every button on every screen; every label fits at 360 dp; the balance bot
over the campaign.
