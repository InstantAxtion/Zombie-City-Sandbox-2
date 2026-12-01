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

* **Money** per stage: `money = 1000 + 6000 · C / (C + 15000)`, rounded to the dollar [R], where C is the **crowd**
  the stage's people stand for: civilians on the map × max(1, (side / 700 m)² × 1,500 / people asked for) [O, 3.0.1:
  our people are a sample capped for the phone, so a stage 5 square has 16 times stage 1's ground but under 5 times
  its people; each person counts for the crowd stage 1's density would put there: stage 1 × 1, 2 × 1.22, 3 × 1.71,
  4 × 2.45, 5 × 3.43, so $1,545, $2,017, $2,714, $3,697, $4,692]. No income in battle [R]. Money doesn't depend on
  earlier stages [R].
* **Skill points** (SP) per stage: `1 + 1·√(min(C, S)/10000) + 9·max(0, √(C/10000) − √(S/10000))`, rounded up,
  plus 1 per stage after the first [R formula, R iOS "SP rises every stage"; the shift point S = 4000 and the
  rounding are ours [O]]; C here is the people on the map, not the crowd (an ability's reach doesn't grow with the
  ground). SP buys ability levels in the **loadout**; it can be moved between abilities freely while
  planning [R]; unspent SP is wasted [R].
* **Refunds**: while planning anything placed can be removed for its full price [R].
* **Over budget**: READY is refused while the plan costs more than the stage's money or the loadout more than its
  skill points (the figure over shows red and flashes, a message says by how much), and a saved battle whose plan
  doesn't fit its stage isn't loaded [O, 3.1: Retry keeps the plan, and with the adaptive assist going down after a
  win the stage has less money, so the old plan started over budget].

## 5. Havens (safe zones), barricades and gates

* A **haven** is a closed outline drawn with a finger (a lasso). The lasso is made a clean outline [O, 3.0.2]: simplified
  (Douglas-Peucker, tolerance 7% of the square root of its area, 1 to 3.5 plots, so wobbles and one-plot bumps go),
  each side within 14° of the streets' direction (the road lines round it, modulo 90°) or of a 45° step from it (or
  from north) turned to it, sides that end up in line merged, corners put where the turned sides meet, spurs and
  in-line corners dropped, and always one closed loop that doesn't cross itself (else the plain simplified loop, else
  its convex hull). Its corners sit on plot centers; the plots its sides cross are its **barricades** ($2 a plot);
  the plots inside are its **interior** [R]. **Any number of havens**: money is the only limit [O, 3.0.2: 3.0 had at
  most 2, 5 with the Extra havens edge]; each haven after the first costs **$100** more [R?] (nothing with the Free
  havens edge). Havens may nest to any depth. A haven's walls keep **2 plots off the map's edge** (the lasso is
  clamped there; an outline on the edge plots is refused) [O, 3.1: a lasso round the whole map walled in every home and
  every road out, the outbreak found nowhere to start, and the battle was won with Legend on its first step].
* **Gates**: tap a barricade plot to make it a gate ($15) [R?]. Civilians and officers pass gates; zombies don't. A
  haven **with no gate is closed**: nobody outside can get in [R]. The game warns when a haven has no gate [R tutorial].
  A gate always leads through [O, 3.1]: on a straight side it is the plot tapped; on a corner or a side at 45° (or any
  slant), whose wall plots step like stairs and touch the inside and the outside only corner to corner, it opens the
  wall plot beside it too (one gate, one $15, drawn as two gate plots); a plot where no way through can be made
  (buildings or water on a side) is refused with a message. Tapping either plot of such a gate removes it. [3.0.2's
  lasso snapping to 45° made most diamond and octagon gates lead nowhere.]
* **Barricade HP**: level 1 has 500 HP a plot; each level doubles it, up to level 5 (8,000 HP) [O: the reference
  lets walls reach thousands of HP; 250 to 4,000 in 3.0]. Levelling up a plot from level L costs $2·L [O]. Plots under
  a building are part of the building: they can't be attacked [R]. **At most 10 zombies batter one plot at once**; the
  rest wait behind them [O, 3.0.1: zombies don't push each other aside, so in 3.0 a whole horde stacked on one plot
  and took 1,000 HP a second off it, which made wall levels and chokepoints worthless].
* **Breach**: when any barricade plot (or gate) of a haven falls, the whole haven is **breached** [R]: the hole
  opens, its people scatter in panic (only an intact haven inside it, or another intact haven, can save them [R]),
  units on its buildings lose their free reloads [R], and its class buildings stop working [R]. A breached haven
  stays breached.
* **Inner havens**: a haven drawn inside another is nested; when the outer one is breached, its people run to the
  inner one's gates [R].
* **Starting protection**: civilians whose home is inside a haven start inside it [R]. The top bar shows the
  protected population (%) and the coverage [R]. If under 4% start protected, READY warns [R].
* **Barriers**: a straight wall line (a drag), $2 a plot, same HP and levels, no gates [R]. Zombies attack them as
  they do havens' walls (10 at a plot at most, bloaters burst on them): their scent crosses a standing barrier at a
  price, 3 cells a cell for level 1 up to 22 for level 5 (a level-1 plot "costs" 24 m, a level-5 one 176 m), so they
  walk round a barrier when that is shorter and break through it when it isn't [O, 3.1: zombies' fields treated
  barriers as walls of nothing, so zombies never touched them and a ring of barriers made a haven untouchable].
  Barriers don't draw zombies on their own as a haven's walls do.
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
| Mortar crew | $270, +$30 for each one already placed [R price rises] | 160 + 15·h m, at most 630 [R?]; not within 40 m [O: a shell's own blast radius, so a crew never shells the crowd at its own door] | 10 dmg in 40 m with falloff [R?], 4 shells 2.5 s apart, 20 s reload [R?] | level up $150: 30 dmg and 3× faster [R?] |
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
* **No count limits** [O, 3.0.2]: lanes, rally points, havens, gates, barriers, units, hazards and wall levels are
  limited by money only (3.0.x had at most 8 lanes and 6 rally points, and in battle only 16 precincts and 8
  loudspeakers worked). What stays refused is geometry and legality: havens that overlap, a lasso too small, a unit
  on a building that has one or off a building, a hazard off a street or on something, a gate off a haven's wall or
  inside a building, and anything you can't pay for. The mortar crew's, long gun's and rocket rack's prices still
  rise with each one placed (a price, not a limit). A precinct still fields at most 30 officers at a time (a spawn
  limit of each building, `Rules.PRECINCT_CAP`), and an ability's level is still 5 at most, a unit's own top tier
  its last level. The reference's ~100 officers (per station or in all, players disagree) are kept at 30 a precinct
  [O, 3.1 looked at it again]: our towns hold a sample of a few thousand people, not the reference's tens of
  thousands, so 100 officers a precinct would outnumber most stages' whole outbreak for the first minutes, and with
  no count limit on precincts (3.0.2) several working precincts already field 100 and more between them.

### Building classes [R]

Some buildings have a **class**, picked from OpenStreetMap tags and size when the town is built (deterministic, so
every player gets the same). A class building works only when **wholly inside an intact haven** [R] (the planning
overlay shows which ones would). Colors are ours: civic blue-violet, economy amber, support pink.

| Class | From | Effect while working |
|---|---|---|
| Precinct (civic) | police; a town hall may be set to Precinct or Loudspeaker [R choose] | an officer every 2 s, up to 30 per precinct [R ~2 s; cap scaled to our towns]; 5 dmg, 120 m [R ~120 m; 70 m until 3.1], 1 s, unlimited ammo [R]; stance Guard or Pursue [R] |
| Loudspeaker (civic) | town hall, school | calm civilians within 400 m head for the nearest reachable gate, or else to the building [R]; ignores the panicked [R]; two may not overlap: the second doesn't work [R] |
| Armory (civic) | military, prison | when its haven is breached, 35% of the people inside come out armed as militia [R] (not counted as saved [R]) |
| Relay mast (civic) | power, tall towers (8+ levels) | units on buildings within 300 m get +50% range; a second mast +25% [R] |
| Airlift (civic) | station, hospital over 1,500 m² | 5 civilians a second within 200 m are taken out and count as saved (500 m on stage 5) [R]: people outside havens (making for one, or near it), never those already sheltered [O, 3.1: it took the sheltered first, who were saved already] |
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
| Gun chopper | 3 [O] | 1 chopper | flies to the densest crowd, 200 rounds, leaves 30 s to rearm and comes back; kills plated outright [R] | zombies only [R]; on Brutal also people within 3 m of its target (12 a burst) [R friendly-fire matrix] |
| Lift chopper | 3 [O] | 1 chopper | automatic: lands by the biggest group of civilians outside havens, takes up to 60, drops them in the nearest intact haven, repeats [R]; takes nobody while no haven is intact; if the haven it makes for falls, it makes for the nearest other intact one, and with none its people stay aboard; people aboard count as alive, and as saved if the battle ends while they are aboard [O, 3.1: they were flown out of town as saved with no haven at all, and counted neither alive nor saved while aboard] | — |
| Orbit gunship | 4 [O] | 1 gunship | tap a spot: circles it (150 m) and fires 12-missile barrages at the densest crowd; 60 s on, 30 s away [R] | zombies only; never walls or units [R] |

**Friendly fire** [R, v0.44 matrix]: self-aimed weapons (mortars, long gun, rocket rack, mines, oil, choppers,
gunship, Volatile officers) spare civilians, officers and barricades, **except on Brutal**, where everything but the
gunship hits them. Player-aimed weapons (bomb run, pinpoint, firebomb, demolish, charges) hit everything on every
difficulty. Riflemen, marksmen, autoguns and officers never hit people [R]. People have 20 HP: the harm of blasts,
fire and the gun chopper's bursts adds up, and they die at 20 [O, 3.1: until then a blast killed a person only with
one hit of 20 or more and did nothing otherwise, so a 10-damage mortar shell or rocket never hurt anyone, even on
Brutal; fire always added up].

## 8. Zombies and civilians

### Outbreak [R]
* Stage s has `1 + s` outbreak points (Hard and Brutal: one more) [D], each of 1 to 3 zombies [R], at random homes
  outside every haven, at least 60 m from barricades and out of reach of every planned gun but artillery [O: the
  reference doesn't say; players there ring outbreaks with paratroopers at the start, so they aren't covered; with
  nearly everything walled in, they come in where roads leave town]. When the guns reach every home and every road
  out, they start at the homes the guns reach least (within 50 m of the least-covered depth) [O, 3.0.1: 3.0 fell back
  to anywhere at random, so on small stages the 1-hp zombies were shot where they stood and the battle was over in
  seconds]. Points are drawn from the seed and the attempt number, so a retry moves them [R]. They're hidden while
  planning and revealed at Ready [D, uncertain in the reference]. After a breach, a retry shows up to 3 red flags
  where the havens fell [R]. There is **always at least one** outbreak point [O, 3.1]: if no home or road out will do,
  anywhere open outside every haven (havens keep off the map's edge, so there is such ground), and for a plan from
  before that rule the least-covered home, inside a haven or not.
* **Infection** is a bite: a zombie within 1.5 m bites every 1 s; the victim turns 1 to 2 s later [D] (frozen while
  turning). Officers turn too unless a Clinic saves them once [R]. Someone bitten on a gate turns there, and the new
  zombie steps off the gate (zombies can't stand on one) the way its scent leads [O, 3.1: it stood there for ever and
  its contact kept the straggler countdown from starting].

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
  drawn to crowds and perimeters, weak sections first]. People already running (wary or panicked) count 100 m
  farther, and everyone counts 16 m farther for each zombie within a bucket (48 m) of them, up to 240 m [O, 3.0.1: the
  reference's zombies "fan out and begin to infect the population"; ours all followed one field to the same
  nearest person, so they marched as one stacked horde behind a fleeing crowd and an undefended stage took 25 to 60
  minutes to fall; now the rest of the horde heads for the people nobody has reached yet]. At a barricade or gate they attack it: 2 HP a second each [O].
* **Bridges** are the only way over water [R]. Bridges have HP (2,000 for a bridge; 28% with the Brittle bridges edge
  [R]); blasts that can hurt structures (charges, mines, long gun, bomb run, pinpoint, demolish) damage the bridge
  cells they reach; a bridge at 0 HP falls: its cells become water and everyone on it drowns [R].
* **Landlocked**: a zombie that can reach no people and no haven doesn't keep the battle going (section 9) [R].

### Mutants (stage 2 on) [R, R? numbers]
Every 15 s, with a chance of 0% (stage 1), 5, 10, 15, 20% (stage 5) (+5% Hard and Brutal), a **swarm knot** forms
on the biggest group of zombies at least 80 m from any haven: a red ring with a 10 s countdown. If zombies are still
in it then, up to one in 400 of the stage's people (4 on stage 1, 6 on stage 2, 18 on stage 5; at least 4) within
30 m mutate: 40% bloaters, 20% plated, 40% divers [R? 150 in the reference's cities of tens of thousands; 3.0 used
30 on every stage, which on stages 2 to 3 turned a fifth of a small horde into bloaters and broke every haven]. Killing them first stops it [R].
* **Bloater** (orange): at a barricade it bursts: every barricade plot within 9 m loses 10% of its maximum HP, and it
  dies [R].
* **Plated** (pale gold ring): every hit does 3 less damage (riflemen 2, autogun 1), fire ignores it, the gun chopper
  kills it outright; 30% faster [R].
* **Diver** (cyan): crosses water at 60% speed when no dry way reaches its prey [R]. Its field (water passable) is
  first worked out when the first divers appear [O, 3.1: made at Ready, it led the first divers to where people had
  been at the start until its first rebuild].

### Civilians [R]
* **Calm**: milling near home; follow lanes, rally points, loudspeakers; walk into a haven through a gate within 60 m
  on their own [R].
* **Wary** (zombie within 70 m, or gunfire within 60 m): walk away from it [R v0.43.1]; one standing in a lane walks
  along it instead (and through a gate near its end), as the calm do [R; 3.0.x left the wary out].
* **Panicked** (sees a zombie within 40 m [D], or fire): run (2.4 m/s, zig-zagging) away from the nearest zombie for 10 s
  [R?] (fire still sets it off again); head for an intact haven's gate within 150 m unless that leads toward a zombie [R].
  After the run they are **winded** for 6 s: they walk away at 1 m/s and can't run again until it passes [O, 3.0.1:
  in 3.0 a zombie in sight renewed the panic every look, so people ran for ever just ahead of a zombie barely faster
  than them].
  Lanes and rally points don't steer the panicked [R].
* **Sheltered**: inside an intact haven they mill about inside. If the haven is breached they panic and look for an
  intact inner haven [R].
* Civilians are **saved** at the end if they are inside an intact haven, or were taken out by an Airlift building or
  a Lift chopper (or are aboard one when the battle ends) [R]. Militia and troopers are not saved [R].

### Officers
Troopers (Air drop, Sortie), officers (Precinct) and militia (Armory, Muster) walk the streets and shoot 5 dmg once a
second with unlimited rounds [R]; a precinct's officers see and shoot 120 m [R ~120 m, from 3.1], troopers and militia
70 m [O: the reference gives no figure for them; 70 m kept so the bots' air drops play as before]. **Guard**: stay within 30 m of their post. **Pursue**: walk toward the
nearest zombie (along a field from the zombies) and back off when one is within 12 m [R kiting]. No move orders [R].

## 9. Winning, losing and the score

* **Win** when every zombie is dead [R]. **Straggler countdown**: after 10 s with no kill, bite or barricade hit, a
  30 s countdown starts ("stragglers collapse in"); any of those resets it; at 0 the rest die and the battle is won
  [R]. A zombie chasing someone in sight, or within 148 m (by the streets) of people or a wall, is in contact too
  [O]; and when nobody is left outside a haven, so is any zombie on its way to one, however far [R: only zombies
  with no path to a safe zone stop resetting the timer; 3.0.1]. **Landlocked**: when no living zombie can reach any
  people or haven for 60 s, the battle is won [R].
* **A broken horde**: once at least 100 zombies have walked and those still up are a twentieth of them or fewer,
  kills, bites and blows no longer hold the countdown off, so the rest collapse 40 s later [O, 3.0.1: with a haven
  holding, a few dozen zombies hunting the people left outside, and dying at the walls, made a kill or a bite every
  few seconds, and late stages ran to the hour's safety cap; "any meaningful kill or contact" [R] reads as the horde's,
  not its last stragglers'].
* **Every haven fallen**: when the plan had havens and all of them are breached, nobody else can be saved (airlifts
  and lift choppers need an intact haven), so the battle ends there: won if enough were already taken out, else lost
  [O, 3.0.1: 3.0 played on, often to the cap, to a result already decided]. With no haven at all the battle plays on.
* **Lose** when the civilians still alive and unbitten fall under the stage's **minimum** (4% on stage 1, rising to 8%
  on stage 5) [D], or when the battle is won with fewer saved than the minimum [O]. The stage card says it as the
  share to save.
* A battle that somehow reaches an hour ends ("the outbreak burned out") as a safety net; no bot game reaches it.
* **Score** = saved ÷ the civilians the stage started with [R]. Kills are listed per unit and in total [R].
* **Badges** (our tiers): **Grit** over 0%, **Steel** 8%, **Honor** over 17%, **Valor** over 25% [D thresholds],
  **Laurel** 40%, **Legend** 60% [O, our higher tiers].

## 10. Difficulty, modes, unlocks

* Difficulty is two choices [R]: **Fixed** or **Adaptive** (each loss in a row on a stage raises an assist level, up
  to 3: +10% money each and zombie hp growth −10% each; a win lowers it [R behavior, numbers O]; losses in a row are
  counted up to 3 too, so a win after any run of losses lowers the assist [O, 3.1: they counted to 9, and a win after
  five losses left the assist at 3]) × **Normal**, **Hard**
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

  **Edges** (perks, one per game, picked in the loadout) open by clearing a campaign [R]: Free havens (no $100 for
  each haven after the first; it was Extra havens, +3 havens, until 3.0.2 took the limit away, and keeps its number,
  so plans and progress naming it load as they were [O]),
  Brittle bridges (bridges at 28% HP), Quick deploy (abilities arrive in half the time), Volatile officers (an officer
  who is bitten bursts: 40 dmg in 12 m, self-aimed) [R].
* **Free play rule changes** [R]: money ×0.5–3, SP +0–10, zombie hp growth, hp cap, zombie speed ×0.7–1.5, outbreak
  points, zombies walk in from the map's edge in waves, straggler timers. Any change makes the game unranked. Edge
  waves come **on top of** the outbreak (5 × stage zombies at the roads out every 60 s), not instead of it as the
  reference's mutator does [O: with no outbreak a battle would start with no zombies and be won on its first step,
  and between waves every zombie dead would win it; keeping the outbreak keeps one rule for the end].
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
white, panicked amber, sheltered bright green, zombies a saturated red and a size bigger, bloaters orange, plated
gold with a dark core, divers cyan, the turning pink, officers and troopers blue and militia violet in a white ring.
Every dot is a solid fill in a dark outline (the outline of a whole group is drawn first, so a crowd far out reads
as one outlined cluster), 3.6 m across on the map but never under 5 dp (a 2.5 dp radius) nor over 13 dp, drawn above
the havens and walls; the color-blind set (Okabe and Ito) keeps the same lightness steps, rings and sizes [O, 3.0.2].
Havens [O, 3.0.2]: the outline as drawn, filled with a light even tint (stronger for a haven inside another, red when
breached), its walls a continuous line along the outline with round joins on a light halo, thicker and darker by
level, a few posts along it close up; barriers the same on their straight line; a hurt stretch amber (two thirds)
then red (a third) with one or two cracks across it; a fallen stretch a dashed red gap with a warning sign; a gate a
gap between two posts with a dashed sill and the gate sign in a white disc; the selected haven's outline lit with a
handle on each corner. The pieces are worked out from the layout once when the plan changes, so a frame allocates
nothing. While a lasso is drawn, the clean outline it would make and its price (or why not) show under the finger.
Range rings and the marksman's cone when selected. Sound and vibration: the 2.3 synthesizer and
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
  and one per lane, rally point and loudspeaker (made at Ready). Those three are kept only in the box of cells within
  their reach (a lane twice its length and width plus 240 m, a rally point twice its radius plus 240 m, a loudspeaker
  1,040 m, all walked along the streets): built through one shared buffer, so any number fit on a phone (a
  whole-town field each was 2 MB on stage 5).
  Guides are numbered 2^20 apart (lanes from 1, rally points, loudspeakers, gates), a sheltered person's haven is a
  short, and officer groups are sized at Ready (precincts + ability charges + armories, 96 at least), so no count of
  anything overflows.
* **Saves** [kept]: magic, version 4, CRC-32, written to a temp file and renamed; 2.x saves are refused with a
  message. The battle state inside is version 3 from 3.1 (the gunfire people heard in the last second is saved and in
  `Sim.hash()`: a load used to forget it, so a battle read back could play on differently), version 2 from 3.0.2 (no
  count limits); versions 1 (3.0 and 3.0.1) and 2 still read, version 1 set up with 3.0.1's limits (a 3.0.1 save is a
  test fixture; it plays on under 3.1's rules, which fix 3.0.x's bugs, and still reaches 3.0.1's own numbers 300
  steps on). **Progress**: "ZCSP" version 2 (stage results, assist levels, settings of free play), CRC, backup copy;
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
over the campaign. From 3.0.1 the `balance.*` tests hold the pacing rules (every haven fallen, a broken horde, ten at
a wall, winded people, knots by the crowd, the crowd behind the money) and a fast subset of the balance run: on two
made-up towns, doing nothing loses stage 2 within 25 minutes, the basic bot wins stages 1 and 2, the good bot stage 3
with Honor or better, the excellent bot stage 3 with Laurel or better and more saved than the good one, and no game
runs past 45 minutes. From 3.0.2 the `nocap.*` tests place past every old limit (20 havens, 20 nested havens, 12
lanes and 9 rally points through the screen, 24 precincts and 12 loudspeakers), load a 3.0.1 save and play it on to
3.0.1's own numbers, time 20 havens with 300 units, hundreds of hazards, 20 lanes and 20 rally points on stage 5
(step, Ready, layout, frames, nothing allocated a step), and check the lasso makes clean outlines.

## 16. Balance and pacing (3.0.1)

The 3.0 bot runs (`./test.sh --balance 2`: five campaigns × five stages × two outbreaks) had doing nothing lose all
50, the basic bot win 24 and the good bot 32, mostly with the top badge on stages 1 and 2 and then losing from stage
3 or 4 of every campaign; Stone Cove 4 and 5 and Island Gate 4 and 5 were lost by every bot; and many late battles
ran to the 60-minute safety cap. The causes, found by playing the losing and the long battles step by step, and what
changed (each is also noted where the rule is above):

| Cause | What it did | Change |
|---|---|---|
| **Zombies didn't fan out.** Every zombie followed one scent field to the nearest person, so the whole outbreak marched as one stacked horde behind a crowd fleeing just ahead of it. | An undefended stage took 21 to 60 minutes to fall (Prairie Watch 1 never fell within the hour); with guns killing the horde's front, late stages ran to the cap. | People already running count 100 m farther on the scent, and each zombie within 48 m of someone counts 16 m more, so the rest of the horde heads for people nobody has reached [§8]. |
| **Panic never ended.** A zombie in sight renewed a person's 10 s panic every look, and a panicked person zig-zags at nearly a zombie's pace. | Chases lasted minutes; the spread crawled. | After a run people are winded for 6 s (walking at 1 m/s, unable to run again) [§8]. Doing nothing now loses in 9 to 20 minutes. |
| **Battles that were decided played on.** With every haven breached nobody more can be saved, but the battle ran on. | Long, already-lost (or, with an airlift, already-won) battles to the cap. | Every haven fallen ends the battle: won if enough were flown out, else lost [§9]. |
| **The straggler rule never fired late on.** Any kill, bite or zombie within 148 m of people or a wall held the countdown off, and a few dozen zombies hunting the people left outside a holding haven make one every few seconds. | 20 to 30-minute tails of a few dozen zombies; won battles at the cap. | A broken horde (a twentieth or less of all that walked still up) collapses 40 s later whatever it does [§9]. |
| **No limit on how many zombies hit one plot.** Zombies don't push each other aside, so a horde stacked on the weakest plot and took 1,000 HP a second off it. | Wall levels, gates on a bridge and every chokepoint were worthless against a horde: Island Gate's causeway gates fell in seconds. | At most 10 zombies batter one plot at once [§5]; walls 500 to 8,000 HP (from 250 to 4,000) so a level-1 plot lasts 25 s under a full crowd. |
| **Money didn't grow with the ground.** The money formula counts civilians, and our people are a sample: stage 5 has 16 times stage 1's ground but 4.7 times its people, so $2,909 against $1,545 had to wall in a town four times as wide. | Late havens were thin and small; most people were left outside. | Money counts the crowd the stage's ground holds at stage 1's density ($1,545 to $4,692) [§4]. Skill points still count the people on the map. |
| **Swarm knots weren't scaled to the stage.** 30 zombies mutated per knot on every stage. | On stages 2 and 3 a knot turned a fifth of a small horde into bloaters; ten bloaters bring down any wall, whatever its level. | Up to one in 400 of the stage's people (4 on stage 1 to 18 on stage 5) [§8]. |
| **Outbreaks under the guns.** When guns reached every home and road out, the outbreak fell back to anywhere at random. | Stage 1 battles over in seconds (0.0 minutes for the good bot), with nothing to play. | The outbreak starts where the guns reach least [§8]. |

Not changed, and why: zombie hp growth (3 a minute to 30 [R]) is fine once battles end in 8 to 20 minutes;
wall prices ($1 a cell [R], $2·L a level) were never the limit once the money followed the ground; water and
bridges (zombies isolated by water) end through the landlocked rule, and bridges brought down by mines are now part
of how the excellent bot plays Island Gate; zombies walking toward unreachable places don't hold a battle open
(their scent is infinite there, which counts neither as contact nor against the landlocked rule).

**The bots** (`desktop/.../Bot.java`): *nothing*; *basic* (a square haven sized to a fifth of the money, a gate a
side, riflemen on the biggest buildings, air drops); *good* (sized to the money, gates on streets, riflemen spread
along the walls zombies can reach, autoguns by the gates, a marksman a side, level-2 walls, air drops, bomb runs and
pinpoints on crowds away from people); *excellent*, new in 3.0.1: weighs square havens by people and class buildings
less a price for each wall plot zombies could stand at and for stretches too few buildings could cover, plans the best
three in full (gates on every street crossing, a civic hall as a Loudspeaker, rally points inside the gates, mines on
nearby bridges with Brittle bridges, mines and caltrops in the streets at the wall, mortar crews from stage 3,
riflemen chosen so every exposed plot is covered by three guns (six on a street), marksmen round the walls, walls to
level 3 then higher), plays each once on a practice outbreak (a different attempt's: it knows the town, not where it
starts) and keeps the one that saved the most without coming near to falling; in battle it drops troopers on
outbreaks within 150 m of its walls, strikes swarm knots and crowds clear of people, walls and fuel stores, and calls
the gunship over the horde at the walls.

**Before and after** (`./test.sh --balance 2`, 50 games a bot; wins, then the badges of the wins):

| Bot | Won, 3.0 | Won, 3.0.1 | 3.0.1 wins by stage (1 to 5, of 10 each) | 3.0.1 badges of the wins | Games at the 60-minute cap, 3.0 → 3.0.1 |
|---|---|---|---|---|---|
| nothing | 0 | 0 | 0, 0, 0, 0, 0 | | 6 → 0 |
| basic | 24 | 22 | 10, 7, 2, 2, 1 (3.0: 10, 6, 6, 2, 0) | Honor 3, Valor 9, Laurel 8, Legend 2 | 22 → 0 |
| good | 32 | 39 | 10, 10, 8, 8, 3 (3.0: 10, 9, 3, 5, 5) | Steel 2, Honor 5, Valor 6, Laurel 19, Legend 7 | 18 → 0 |
| excellent | (new) | 48 | 10, 10, 10, 10, 8 | Steel 3, Honor 1, Laurel 22, Legend 22 | 0 |

Battle length (all 200 games): 3.0 median 42 minutes, 31% at the cap; 3.0.1 median 14 minutes, 90% within 32,
longest 48. Every stage is won by the excellent bot at least once (Stone Cove 5 and Island Gate 5 one of two); the
good bot wins stage 5 of Prairie Watch, Island Gate and Twin Rivers once each, with Steel or Honor.


## 17. No count limits (3.0.2)

Money (and skill points) is the only limit on what the player places [O]: the haven limit (2, 5 with Extra havens),
8 lanes, 6 rally points, 16 working precincts, 8 working loudspeakers, 96 officer groups, 64 scheduled arrivals and
16 levels of nesting are gone (sections 5, 6, 10, 13 and 14 say what replaced them). The Extra havens edge became
Free havens (no $100 for havens after the first): of similar worth to a plan of several havens, and useless to none.

Balance: the quick run (`./test.sh balance`) is the same game for game before and after (the bots plan one haven,
and the excellent bot's rally points stop at its budget before the old limit of 6), so no price changed:

| Game | 3.0.1 | 3.0.2 |
|---|---|---|
| Prairie Watch 2, nothing | lost, 13.9 min | lost, 13.9 min |
| Prairie Watch 1 / 2, basic | won 35.7% Valor / 40.6% Laurel | the same |
| Prairie Watch 3, good / excellent | won 34.3% Valor / 55.0% Laurel | the same |
| Twin Rivers 2, nothing | lost, 11.4 min | lost, 11.4 min |
| Twin Rivers 1 / 2, basic | won 53.8% Laurel / 40.6% Laurel | the same |
| Twin Rivers 3, good / excellent | won 37.9% Valor / 60.1% Legend | the same |

The bots don't try many havens, so the run can't say what a player with many does. The reasoning [O]: each haven
costs its walls, gates and $100, and a haven's people are only as safe as its weakest plot, so money spread over many
small havens buys fewer guns and lower walls for each; if many-haven plans turn out too strong, the $100 is the price
to raise, not a limit to bring back.
