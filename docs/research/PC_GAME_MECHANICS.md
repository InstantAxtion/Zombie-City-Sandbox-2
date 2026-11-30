# Reference game mechanics spec: "Zombies Aren't Real" (Jogamedev, Steam 5185890)

Research date: 2026-11-30. Game state: Steam Early Access, launched 2026-11-13. Latest PC build is v0.44.0 (Update #2, 2026-11-23). The iOS port is v1.45.1.

**Purpose.** This file records how the reference game *plays*, so our Android game can match its mechanics. We do **not** copy its name, art, UI layout, text or level content. Wherever this spec names a unit, building or ability, treat the name as a description of a mechanic, not a label to reuse.

## Confidence tags

- **[OFFICIAL]**: comes from the Steam store text, the developer's patch notes, or a developer reply on Steam (users JoGameDev / "Spellmasons", "bradbuildsgames", "Jo").
- **[MULTI]**: two or more independent community sources agree (Steam guides, Steam discussions, fan wikis).
- **[SINGLE]**: only one community source states it.
- **[WIKI?]**: only on fan wikis that look auto-generated. These sites contradict each other and sometimes contradict the official notes, so use them as a weak hint only.
- **[GUESS]**: my inference from the evidence.

## Primary sources

- Steam store page and app details API: https://store.steampowered.com/app/5185890
- Patch notes, Update #1 (v0.43.1, 2026-11-16) and Update #2 (v0.44.0, 2026-11-23), read from the Steam news API (`ISteamNews/GetNewsForApp`, appid 5185890): https://store.steampowered.com/news/app/5185890
- Official roadmap thread: https://steamcommunity.com/app/5185890/discussions/0/568177480254568009/
- Developer reply giving the economy formula: https://steamcommunity.com/app/5185890/discussions/0/571554831822766872/
- iOS App Store listing: https://apps.apple.com/us/app/zombies-arent-real/id6833548041

Secondary sources are listed in each section.

---

## 1. Core loop and session structure

### 1.1 Pitch (official)

The store page describes the game this way: "a horde-defense, strategy game where you attempt to control a quick-spreading zombie infection in real-world cities by commanding military forces. You're given a bird's eye view of a city and time to prepare for the outbreak. With limited resources … establish a plan to save as many civilians as possible. Once you're ready the chaos begins. The zombies will fan out and begin to infect the population. You are able to adapt your plan on the fly. If the zombies break through your perimeter you can call in air support … If you're able to eliminate all the zombies you win and your score is determined by how many civilians you saved." **[OFFICIAL]**

It also says the game is "not an incremental game" and that "losing is fun": players are expected to retry often. **[OFFICIAL]**

### 1.2 Modes

| Mode | What it is | Confidence |
|---|---|---|
| **Campaign** | A series of hand-authored real cities. Each city is a campaign of several stages. | [OFFICIAL] |
| **Free Play** | Play any map. Includes "Add New Map", which generates a playable map from public geodata by searching a town, city, country or postal code anywhere in the world. Mutators (rule files) apply only here. | [OFFICIAL] (patch notes) |
| **Hardcore / Ultra Hardcore** | Run modes with their own leaderboards. In Ultra Hardcore, self-targeting area weapons can kill civilians and officers. Hardcore's exact differences are not documented. Custom maps offer both modes from the start. The 1.45.1 iOS notes say both unlock on every map once any campaign is cleared. | [OFFICIAL] |
| **Daily Challenge** | Exists and grants unlocks. It comes with a preset set of units. | [OFFICIAL] |
| **Sandbox** | Exists, but grants no unlocks. Settings are not documented. | [OFFICIAL] |
| **Co-op** | 2-player online co-op. Each player has their own budget and owns their own buildings, walls and gates. | [OFFICIAL] |
| **Map editor + Workshop** | Supports building classes, roof heights, colour presets and stage settings. | [OFFICIAL] |

### 1.3 Map selection and real-world location

- Maps are generated from OpenStreetMap, Overture, Microsoft and Google building footprints, and GeoNames postal codes. **[OFFICIAL]** (store credits)
- Players can search by city or town name, including older English names such as Bombay. They can also type a country name. **[OFFICIAL]**
- The data includes building footprints with heights, roads, rails, water and bridges.
- Campaign cities seen by players: Boston, Miami, Chicago, Venice, San Francisco, Detroit, Washington (Capitol Hill), Seattle, Amsterdam, Nuremberg, Barcelona, Paris and New York. Moscow and Berlin are also mentioned. **[SINGLE]** (player thread). At launch, the Early Access campaign start offered Boston and Miami. **[SINGLE]**
- Each campaign appears to have 5 stages. Several sources mention "Detroit 5" and "fresh 5-stage campaign". **[MULTI]**
- **Stage structure:**
  - Each completed stage enlarges the playable area about 2–4× around the same location. **[SINGLE]**, though it matches the developer's "per-rung" wording.
  - Each stage is a fresh battle. Units, money and damage do **not** carry over. A player summed it up: "No time passes between each stage. It's just resetting and expanding how it starts." **[MULTI]**
  - A custom map with no explicit boundary uses a boundary drawn around the map's buildings. **[OFFICIAL]**
- **Map size:** NYC is the largest. Its first load takes about 8 s. Custom maps that are too big are refused. Larger stages use longer ranges, for example airport evacuation radius 500 m instead of 200 m. There is no explicit km² figure. **[OFFICIAL]**
- **Population:** civilian count scales with building footprint and volume, so one big building holds hundreds of people. Stages hold thousands to tens of thousands of civilians. One official screenshot shows 59,727 zombies, and players report 20,000+ militia on a map. **[MULTI]**

### 1.4 Phases

**1. Planning (pre-outbreak) phase**

- The game is paused. You can move the camera freely.
- You spend money ($) on:
  - safe-zone walls and gates
  - standalone walls
  - units placed on buildings
  - street hazards (spikes, mines, oil, C4)
  - special-building assignments
  - evacuation corridors and holds
- You spend Skill Points (SP) in the Loadout (Tab) on battle abilities.
- Outbreak start markers are reportedly visible in this phase. **[SINGLE / WIKI?]**
- If fewer than 4% of civilians start inside a safe zone, the game warns you. **[MULTI]**
- On a retry, up to 3 red flags mark where your zone was breached last time. **[SINGLE]** (player-marked answer)
- Press **READY** (Space) to start. **[OFFICIAL]** (READY is named in the patch notes)

**2. Battle (live) phase**

- The simulation runs in real time. Outbreak points release zombies and the infection spreads organically.
- Battle abilities are paid for with SP.
- You **can still change some things**: the patch notes speak of "deployments", and the map editor's "battle replay" repeats deployments made in battle. Exactly what can be placed during battle is unclear. Planning-phase placement is mostly locked. **[GUESS]**
- Some abilities are locked for the first 15 s (Call to Arms, Detonate). **[OFFICIAL]**
- There is no money income during battle. **[MULTI]**

### 1.5 Win, lose and ending

- **Win:** eliminate all zombies. **[OFFICIAL]**
- **Clean-up timer:**
  - After 10 quiet seconds (`battle.cleanup_quiet_seconds = 10`), a 30-second countdown starts (`battle.cleanup_seconds = 30`). The UI shows it as "zombies die in…".
  - When it reaches zero, the remaining zombies die and the battle ends.
  - Any meaningful kill or contact resets the countdown.
  - **[OFFICIAL]** (developer mutator values, per gamehandbooks citing a developer post)
- **Landlocked rule (v0.43.1):** zombies with no path to any safe zone, for example because bridges were destroyed, no longer reset the soft-lock timer. After 60 s the game ends in victory. **[OFFICIAL]**
- **Lose:** there is no clear official definition.
  - Evidence points to a per-scenario minimum survival requirement. One early Boston scenario required 4% of the population to survive. **[SINGLE]**
  - "Flawless" is defined as beating a campaign "without losing a scenario", and the menus have RETRY and START OVER buttons. A loss state therefore exists. **[OFFICIAL]**
  - **[GUESS]**: you lose if the civilians-alive percentage drops below the stage minimum, or if no civilians are left. A breach does not lose the game outright (see "Back from the Brink").
- **Score:** percentage of civilians saved. **[OFFICIAL]**
  - Civilians converted into militia or officers do **not** count as saved. **[MULTI]**
  - The end screen lists kills per unit and in total. **[MULTI]**
  - There are leaderboards per map, with Normal / Hardcore / Ultra Hardcore boards. **[OFFICIAL]**
- **Badges:**
  - Tiers seen: Bronze, Silver, Gold, Sapphire, Diamond, Emerald and Ruby. Exact order and thresholds are not officially published.
  - Achievements set Gold at more than 17% saved and Diamond at more than 25% saved. **[MULTI]** (Russian achievement guide + wiki)
  - Ruby appears to be the top tier, reached with very high save rates. **[MULTI]**
  - A developer said a "lower bound" capped small maps at Diamond. In v0.44.0, Sapphire, Emerald and Ruby can be earned on every scenario. **[OFFICIAL]**
  - Players report that a higher percentage sometimes earns a lower badge, which suggests thresholds depend on the stage. **[SINGLE]**

### 1.6 Achievements

There are 14 achievements, and they reveal design intent. **[OFFICIAL]** (Steam achievements)

| Achievement | Condition |
|---|---|
| Beginner's Luck | Clear on the first try |
| Choke Point | Destroy a bridge |
| Where's the Air Support!? | Call a bomber |
| GET TO THE CHOPPA | Call a helicopter |
| Daring | Win without a safe zone or walls |
| Back from the Brink | Win after a safe zone was breached |
| Golden | Gold badge |
| Glittery | Gold on every stage of a campaign |
| Freshly Cut | Diamond badge |
| Sparkly | Diamond on every stage of a campaign |
| No Friendly Fire | Campaign without killing civilians |
| Flawless | Campaign with no lost scenario; RETRY rules it out |
| Masterful | Campaign without battle-phase abilities |
| Completionist | Every campaign |

Sources:
- https://www.whisperofthehouse.com/zombies-arent-real
- https://gamehandbooks.com/zombies-arent-real/guides/battle-will-not-end-softlock-timer/
- https://gamehandbooks.com/zombies-arent-real/guides/achievements-and-badges/
- https://steamcommunity.com/sharedfiles/filedetails/?id=3839873714
- https://steamcommunity.com/app/5185890/discussions/0/568177480254587697/
- https://steamcommunity.com/app/5185890/discussions/0/568178113995954245/

---

## 2. Economy

### 2.1 Money per stage

**[OFFICIAL]**: the developer replied on 2026-11-16 with the config values below, noting that the numbers "may change".

```
money_base           = 1000.0   # flat part of every stage's grant
money_grant_max      = 6000.0   # most the crowd adds on top of money_base
money_half_civilians = 15000    # crowd at which a stage gets half of money_grant_max
# stage money = money_base + money_grant_max * C / (C + money_half_civilians),  C = civilians on stage
```

Worked examples:

| Civilians on stage (C) | Stage money |
|---|---|
| 5,000 | $2,500 |
| 15,000 | $4,000 |
| 60,000 | $5,800 |
| Limit | $7,000 |

Small towns therefore get a small budget. Money does not depend on how well you did in earlier stages. There is **no income during battle**. **[MULTI]**

### 2.2 Skill Points per stage

**[OFFICIAL]**, same developer post.

```
base                   = 1   # flat SP per stage
per_root_10k           = 1   # SP per sqrt(crowd/10,000) up to shift_start_civilians
per_root_10k_commander = 9   # SP per sqrt(crowd/10,000) past shift_start_civilians
```

- `shift_start_civilians` is not given.
- The iOS 1.45.1 notes say "Skill points rise every campaign stage".
- SP is **reallocatable between runs**: you can take points out of one ability and put them in another. **[MULTI]**
- Unspent SP is wasted. **[MULTI]**
- Spending SP buys **levels** of an ability, for example "2 SP per level". Each level adds charges or uses (cruise missile: 4 charges per level) or more units (paratroopers: about 20 per 2 SP). **[OFFICIAL]**

### 2.3 Unit prices

All units are placed in planning and paid in $. The prices below come from an older official store screenshot and from player reports. The numbers may have drifted between builds.

| Item | Price | Confidence |
|---|---|---|
| Safe-zone wall | $1.00 per cell (grid cell along the perimeter) | [MULTI] (store screenshot + wiki) |
| Gate | ~$15 | [WIKI?] |
| Garrison (infantry in a building) | "$15+", scaling with building size; a bigger footprint gives more range and a higher price | [MULTI] |
| Sniper | $35–38 | [MULTI] |
| Turret | $90 base | [MULTI] |
| Mortar | $270; each additional mortar costs more (+$1 each per one wiki); level-up $150 | [MULTI] for $270, [SINGLE] for the escalation |
| Spikes | $1.00 | [SINGLE] (store screenshot) |
| Mine field | $200 | [SINGLE] (store screenshot); one player reports 15 |
| C4 | $500 (≈200 damage) | [MULTI] |
| Howitzer | "$2000+"; price rises with each one bought; upgrades $800 / $1,200 reported | [MULTI] |
| Battleship | price rises with each one bought; 3–4 is the practical limit | [MULTI] |
| Evac corridor | $30 start fee + area. 300 m at default width ≈ $60; 1 km ≈ $135 (before v0.43.1: $120 / $400) | [OFFICIAL] |
| Evac hold | about $0.80 per radius unit; made more expensive in v0.43.1 | [SINGLE] + [OFFICIAL] for "more expensive" |
| Extra safe zone | about +$100 initial cost per additional zone | [SINGLE] |

Price modifiers:
- **Outside a safe zone:** units cost **20% more** ($90 turret → $108). These units also get limited reloads and a 12 s delay before their first shot. **[MULTI]** (price) / [WIKI?] (12 s delay)
- **Special-building discounts:** a **Budget** building gives −20% to units placed in its area. A **Reduced Cost** building gives −60% to the unit on that building. **[MULTI]**
- **Refund:** select a unit and press X (Shift+click for spikes). You get the most recent price back. Refund All exists. **[MULTI]**
- **Upgrades:**
  - Each unit and each wall can be levelled up with "Level Up". Drag-select levels up or refunds all units of a type.
  - Wall sections can be upgraded to very high HP. One player reached 14.4k HP on a bridge wall.
  - Upgrading only the attacked sections of a zone of about 10 buildings costs about $500–800. Upgrading a 30-building zone costs several thousand.
  - **[MULTI]**

### 2.4 Unlocks and progression

- Clearing scenarios unlocks new units, abilities and perks/modifiers. Unlocks are earned in every mode except Sandbox. **[OFFICIAL]**
- Paratroopers are available from the start. Mortars, howitzers and others must be unlocked. **[MULTI]**
- A newly unlocked unit takes a free number key, or the game tells you to equip it in the Loadout. In other words, there is a **limited set of deploy slots** bound to number keys 1–9. **[OFFICIAL]**
- **Perks / modifiers** are chosen in the Tab menu. Known ones:

  | Perk | Effect |
  |---|---|
  | Extra safe zones | 3 extra zones; this implies the number of safe zones is limited by default |
  | Weak Bridges | Bridges start at about 28% HP |
  | Faster fire spread | Fire spreads faster |
  | Gas explosions | Gas clouds can explode |
  | Better fire | Stronger fire |
  | Early / quick deploy | Faster arrival of battle abilities |
  | Exploding Officers | Officers explode |

  Each city's completion unlocks a modifier. **[MULTI]**

Sources:
- https://steamcommunity.com/app/5185890/discussions/0/571554831822766872/
- https://steamcommunity.com/app/5185890/discussions/0/568177767008488270/
- https://gamehandbooks.com/zombies-arent-real/guides/turrets-mortars-and-deploy-costs/
- https://steamcommunity.com/app/5185890/discussions/0/568178113995873972/
- https://zombiesarentreal.site/units/zombies-arent-real-units
- https://zombiesarentrealgame.wiki/units-and-loadouts
- https://steamcommunity.com/sharedfiles/filedetails/?id=3842828233
- https://steamcommunity.com/sharedfiles/filedetails/?id=3842452604
- https://steamcommunity.com/app/5185890/discussions/search/?q=perk&gidforum=0

---

## 3. Safe zones, walls, gates and civilian routing (the heart of the game)

### 3.1 Safe zone

- A safe zone is a **player-drawn walled polygon** on a grid of cells. It is built with B and priced per wall cell. **[MULTI]**
- **Civilian capacity is unlimited.** **[WIKI?]**; players report 10k–200k civilians in one zone. **[MULTI]**
- **Gates** (G) are openings that civilians use to get in. A zone with **no gate is closed**: outside civilians cannot enter, even if zombies are chasing them. **[MULTI]** + [OFFICIAL] (tutorial patch note)
  - Each co-op player can gate only their own walls.
  - Players recommend 2–4 gates.
- **Breach:**
  - Walls have HP per section. Hovering shows the weakest section. Zombies attack walls, especially corners and weak points. **[MULTI]**
  - When any section breaks, the zone is "breached" and stops working:
    - its people scatter or flee, and are effectively lost unless an inner zone exists
    - units inside lose unlimited reloads
    - artillery bases inside go silent
  - **[MULTI]**
  - Nested zones: if an inner zone still holds, civilians run to its nearest gate. **[OFFICIAL]** (v0.44.0)
  - Connected zones count as one zone, so a thin gated wall can join two zones. **[SINGLE]**
- **Ammo supply:**
  - A building at least about 50% inside an intact safe zone gives its unit **unlimited reloads**. Turrets are the exception and never reload.
  - Units outside a zone have limited reloads.
  - A special building must be 100% inside the zone to be active.
  - **[MULTI]**
- Buildings themselves are walls: a wall running through a building cannot be attacked through it. Buildings can't be breached by zombies, but they can be damaged by explosives, explosive zombies and howitzers. **[MULTI]**
- Calm civilians close to a gate walk in on their own. Blocked fleeing civilians turn toward the nearest gate. **[OFFICIAL]**
- **Starting protection:** civilians living in buildings inside the drawn zone count as protected from the start. The UI shows "protected population" and "safe zone coverage". **[MULTI]**

### 3.2 Standalone walls

Walls can be placed without a zone, for example across a bridge, and can be upgraded. **[OFFICIAL]** (patch notes mention "standalone walls")

### 3.3 Evac corridor

- You drag out a rectangle with a direction (an arrow). Mouse wheel changes the width while dragging. **[OFFICIAL]**
- Civilians inside it are led along the streets, around buildings, to the corridor's end, and through a gate if one is there. Corridors can be chained. **[OFFICIAL]**
- Cost: $30 plus area. **[OFFICIAL]**
- A bitten civilian inside a corridor can cause chaos. **[SINGLE]**

### 3.4 Evac hold (hold circle)

- An outer ring that slowly draws civilians to an inner ring. They follow streets and go through gates. **[OFFICIAL]** (v0.44.0)
- A big hold behaves like a broadcast; a small hold behaves like a gathering point. **[SINGLE]**
- A corridor that crosses a hold redirects only the civilians standing in the corridor. **[OFFICIAL]**

Sources:
- v0.43.1 and v0.44.0 notes
- https://steamcommunity.com/sharedfiles/filedetails/?id=3842452604
- https://steamcommunity.com/app/5185890/discussions/0/568178383063843007/
- https://gamehandbooks.com/zombies-arent-real/guides/civilians-corridors-holds-and-safe-zones/

---

## 4. Units, buildings and abilities

### 4.1 Placement model

- Most combat units are **assigned to a real building**: you click a building footprint. They are not free-moving.
- **Building footprint** sets range, and for garrisons and turrets also cost.
- **Building height** (V overlay, darker blue = taller) sets range for mortars, snipers and howitzers. Height does not affect turrets. **[MULTI]**
- A building holds one unit. Placing a unit on a building outside a safe zone costs +20%.
- Units cannot be moved after placement. You refund and re-place them instead. **[MULTI]** [GUESS for "cannot move"]
- "Paint mode": drag across blocks to place one unit type on many buildings. **[WIKI?]**
- The only player-directed movers are battle abilities, and only partially (see 4.6).

### 4.2 Planning-phase units ($)

Stats marked [WIKI?] come from zombies-arent-real.wiki, which gives suspiciously precise values. Use them only as plausible defaults.

**Garrison** (infantry in a building)

| Property | Value | Confidence |
|---|---|---|
| Damage | 5 per shot | [MULTI] |
| Range | Scales with building footprint, about 262 m base | [WIKI?] |
| Firepower | Same magazine and DPS whatever the building size | [MULTI] |
| Ammo | 180-round magazine | [WIKI?] |
| Reloads | Unlimited inside an intact zone, limited outside | [MULTI] |
| Level-up | Bigger magazine | [MULTI] |
| Friendly fire | None | — |

- Players measured about 3.2 kills/s at 30 HP. **[SINGLE]**
- Recommended use: cheap small buildings along the wall with overlapping fields of fire. **[MULTI]**
- **Seek & Destroy** (2 SP ability) turns a garrison into roaming officers, and the garrison is consumed. **[MULTI]**

**Sniper**

| Property | Value | Confidence |
|---|---|---|
| Damage | 80 | [SINGLE] |
| Range | Very long, ~400 m (600 m with Radio Tower) | [WIKI?] |
| Firing arc | Limited cone, aimed by holding left mouse and dragging on the roof | [MULTI] |
| Target modes | Nearest First / Farthest First | [SINGLE] |
| Priority | Mutated zombies first | [SINGLE] |
| Ammo | 20 rounds | [WIKI?] |
| Fire cooldown | 0.4 s | [WIKI?] |
| Measured kill rate | ~2.5 kills/s | [SINGLE] |
| Friendly fire | None | — |

Range is better on tall buildings.

**Turret** (automated)

| Property | Value | Confidence |
|---|---|---|
| Fire rate | Very high, ~5× a garrison | [WIKI?] |
| Ammo | 1,000 rounds, never resupplied, even inside a zone | [MULTI] |
| Level-up | Increases ammo | [MULTI] |
| Range | Grows with building footprint; height does not matter | [MULTI] |
| Spin-up | Short delay after READY | [WIKI?] |
| Damage vs shielded zombies | 1 | [SINGLE] (developer) |

- Turrets can be used without a safe zone, as a temporary chokepoint holder. **[MULTI]**
- Placing a turret at an outbreak spawn point can suppress spawning there. **[SINGLE]**

**Mortar**

| Property | Value | Confidence |
|---|---|---|
| Fire mode | Indirect area fire | [MULTI] |
| Damage | 10, rising to 30 after one level (Level 2 also gives 3× fire rate/reload per one source) | [MULTI] |
| Fire rate | 5 per minute | [SINGLE] (store screenshot) |
| Range | 160–630 m; rises with building height | [SINGLE] (store screenshot) |
| Blast | 40 m | [SINGLE] (store screenshot) |
| Magazine | 4 shots, 20 s reload | [SINGLE] (store screenshot) |
| HP | 1000 | [SINGLE] (store screenshot) |
| Falloff | Damage drops away from the impact centre | [SINGLE] |
| Price | Rises with each mortar bought | — |

- Variants: **Gas Mortar** (stun gas cloud) and **Fire Mortar** (incendiary).
- Mortars do not harm civilians or walls outside Ultra Hardcore (since v0.43.1). **[OFFICIAL]**
- In the iOS 1.45.1 notes, mortars no longer aim ahead of zombies standing at a wall. **[OFFICIAL]**

**Howitzer**
- A heavy mortar variant that must be unlocked. Its range covers most of the map, but it **can't hit near itself**. **[MULTI]**
- Big blast, long reload (~11–15 s). **[SINGLE / WIKI?]**
- Damages unheld buildings and can topple buildings onto bridges. **[MULTI]**
- Price rises with each one bought.
- Best on clustered yellow (discount) buildings. **[MULTI]**

**MLRS**
- Rocket salvo, about 12 rockets. **[WIKI?]**
- Damage 10 → 30 when upgraded, so an upgraded MLRS one-shots zombies at the 30 HP cap. **[MULTI]**
- Use it on maps without water. **[SINGLE]**

**Railgun**
- Mounted on a building. Fires automatic piercing shots along a fixed straight line, so it suits long boulevards and bridges.
- Players call it underpowered. It cannot be restocked.
- **[MULTI]**

**Battleship**
- Placed on water: lakes, rivers or coast.
- Behaves like several long-range mortars with a central dead zone. Gun damage is 10 and cannot be upgraded.
- Benefits from Radio Tower (+range) and Supply (+reload) since v0.44.0.
- Price escalates with each one bought.
- Disappeared when a bridge sank nearby; this was a bug, fixed in v0.44.0.
- **[OFFICIAL] + [MULTI]**

**Street hazards** (placed on roads, mostly outside zones and on bridge approaches)

| Hazard | Behaviour | Confidence |
|---|---|---|
| **Spikes** | Cheap; damage and slow zombies; durability-based. Shift+click to refund | [MULTI] |
| **Mines / Mine field** | Explode shortly after being triggered (~3 s fuse); ~40 damage. Heavy mining of a bridge can collapse it. **Chemical mine** variant releases a gas cloud | [MULTI] |
| **Burning oil / oil slick** | Fire area denial. Hard-counters shielded zombies because fire ignores shields | [MULTI] |
| **Napalm drum** | Fire burst when detonated | [OFFICIAL] |
| **C4** | Manual detonation with Detonate or Detonate All. Detonate is locked for the first 15 s of battle. Charges stack instead of destroying each other (v0.44.0). Destroys bridges and buildings. Hurts civilians and walls | [OFFICIAL] |

### 4.3 Special ("civic") building classes

- Some real buildings on the map are pre-tagged with a **class**, shown with the C overlay.
- Colour groups:
  - **blue** = civic: police, broadcast, militia, radio, airport/station
  - **yellow** = economy / budget / repair
  - **pink** = supply / command
  - **[MULTI]**
- A class building is active only if it is fully enclosed in an intact safe zone. Some blue buildings let you **choose** the function, for example broadcast or police. **[MULTI]**
- The editor shows which special buildings will be active. **[OFFICIAL]**

| Building class | Effect | Confidence |
|---|---|---|
| **Police station** | Spawns an officer about every 2 s, up to about 100 officers (whether the cap is per station or shared is disputed). Officers do 5 damage per shot, ~120 m range, ~1 s cooldown, unlimited ammo. Modes: **Guard** or **Pursue**. Pursue units kite backwards while firing and hunt outbreaks. Officers spread across the zone (v0.43.1). Low kill counts overall | [MULTI] |
| **Broadcast** | Large radius (one player measured 713 m). Calm civilians inside the radius head to the nearest reachable gate, or else to the broadcast building. Broadcasts must not overlap. Ignores panic. Also draws zombies along the civilian stream. Described as "the best way to save civilians" | [MULTI] + quoted in-game tooltip |
| **Militia** | If the zone is breached, about 35% of the civilians inside come out armed as militia officers. Militia also feeds Call to Arms. Converted civilians are not counted as saved | [MULTI] |
| **Radio tower** | Units on buildings within range get +50% range. An overlapping second tower adds +25% | [MULTI] |
| **Budget** | −20% cost for units placed in its area | [MULTI] |
| **Reduced Cost** | −60% cost for the unit on that building | [MULTI] |
| **Supply** | Faster reload for guns in range | [MULTI] |
| **Command Post** | Faster fire for guns in range. Since v0.44.0 it affects only planning-placed units | [OFFICIAL] |
| **Repair** | Walls in range heal 40 HP/s; one report gives a 275 m radius | [MULTI] |
| **Medic** | Officers in range survive their first bite | [MULTI] |
| **Evacuation (airport / station / hospital)** | Removes civilians from the map as saved: 5 civilians per second within 200 m (500 m on big stages). Changed in v0.44.0 from 5 every 6 s within 150 m | [OFFICIAL] |
| **Fuel depot / refinery (hazard)** | Explodes when damaged; radius grows with footprint, ≈55 m + 4 m per metre, capped at 350 m. Damages everything | [WIKI?] |

### 4.4 Battle abilities (paid with SP in the Loadout, used live)

General rules:
- Abilities have **levels, charges, cooldowns and arrival countdowns**. Incoming strikes and drops show their arrival countdown. **[OFFICIAL]**
- **Rally** speeds up battle abilities: officers, APC, tank, helicopter. **[OFFICIAL]**
- Using any of these abilities forfeits the Masterful achievement.

**Units and vehicles**

| Ability | How it works | Confidence |
|---|---|---|
| **Paratroopers** | About 20 per 2 SP (one store screenshot shows "Paratroopers x20"). You drag to paint a drop zone. Landing is staggered, so a big drop takes 10+ s. Orders: **Guard** (hold the area) or **Seek & Destroy** (hunt). AI rule: walk to and kill the nearest zombie; they clump and don't form cordons. Common tactic: pause at the start and ring each outbreak with paratroopers | [MULTI] |
| **Call to Arms** | Drag a circle; a fraction of the civilians inside become armed officers. Can yield hundreds to 1,000+ from a packed safe zone. Cost: 2 SP/level, was 1 in v0.43.1, back to 2 in v0.44.0. Locked for the first 15 s, then a cooldown. Converted civilians are not counted as saved | [OFFICIAL] |
| **Seek & Destroy** | 2 SP. Converts a garrison into roaming hunters | [MULTI] |
| **Gatling helicopter** | Patrols and shoots big crowds, 200-round magazine. Leaves the map to rearm and returns. It is not directly steerable: "can't be directed". Instantly kills shielded zombies | [MULTI] |
| **Gunship** (formerly AC-130) | Click a spot; it circles it and fires 12-missile barrages at the densest crowds inside the circle. After 1 min it leaves for 30 s, then returns to the same circle. Never hits walls or placed units, and outside Ultra Hardcore spares civilians and officers. Click it to see status and kills | [OFFICIAL] |
| **APC** | Drives and shoots (~160 m range). Rearms by driving back to the nearest safe-zone gate. Sits idle if no zombies are near. iOS 1.45.1: APCs and tanks drive out to distant hordes | [MULTI] + [OFFICIAL] |
| **Tank** | Air-dropped; fires explosive shells. Since v0.44.0: 2 SP/level (was 4), reloads in place in 15 s, stays all battle, fires 25% faster | [OFFICIAL] |
| **Bulldozer** | Armoured; rams zombies. 3 SP | [WIKI?] |
| **Security Bus** | Drives to civilians, who walk or run to it. Carries them by road to a safe zone, routing around rivers. Capacity ~400 | [OFFICIAL] for behaviour, [WIKI?] for capacity |
| **Medevac helicopter** | Fully automatic since v0.43.1. Flies to the nearest group of civilians outside zones, lifts off when full or after a few seconds with no boarders, drops riders at the nearest safe zone, and repeats until nobody is outside. Capacity ~200 | [OFFICIAL] for behaviour, [WIKI?] for capacity |
| **Rally** | Speeds up battle-ability units | [OFFICIAL] |
| **Cure** | Unknown effect | [SINGLE] |

**Player-aimed strikes** (can kill civilians and damage walls in every mode)

| Ability | How it works | Confidence |
|---|---|---|
| **Bomber airstrike** | Click a single point or drag a strip. About 6 bombs, each with a large blast (~140 m) | [WIKI?] for numbers |
| **Fire bomb** | Napalm; burns for a long time. Fire spreads, including over grass, and civilians flee fire | [OFFICIAL] for panic |
| **Gas bomb** | Big stun or toxic cloud | — |
| **Cluster bomb** | Wide dispersal of bomblets | — |
| **Cruise missile** | Precise; 4 charges per level | [OFFICIAL] |
| **Controlled Demolition** | Collapses a chosen building. Rubble that lands on a bridge damages it; if the bridge breaks, everyone on it drowns | [OFFICIAL] |
| **Nuke** | Deletes everything in its radius. The supporter DLC adds "Toy Nukes" | — |

### 4.5 Friendly-fire matrix (v0.44.0)

**[OFFICIAL]**

| Weapon group | Civilians / officers | Safe-zone walls | Buildings your units hold |
|---|---|---|---|
| Self-targeting area weapons: mortars (all kinds), battleship, tank, helicopter, gunship, mines, burning oil, Exploding Officers | Spared, except in Ultra Hardcore | Spared | Spared |
| Player-aimed weapons: airstrike, fire bomb, cluster bomb, cruise missile, AC-130, nuke, Controlled Demolition, C4 | Hit | Hit | — |

- The gunship never hits walls or placed units in any mode.
- Garrisons, snipers, turrets and police never cause friendly fire. [MULTI]

### 4.6 What the player can control directly

| What | Player control |
|---|---|
| Planning units | Placed and refunded, never moved |
| Snipers | Firing arc set by dragging; target mode toggle |
| Police / paratroopers | Stance toggle: Guard / Pursue (Seek & Destroy) |
| Gunship | Target circle |
| Strikes | Target point or strip |
| C4 and napalm drums | Detonate / Detonate All |
| Helicopter, APC, tank, bus, medevac | Autonomous |

There is **no RTS-style move order**. Players actively request one, which confirms it is missing. **[MULTI]**

Sources:
- https://zombiesarentreal.site/units/zombies-arent-real-units
- https://zombies-arent-real.wiki/defenses-and-units/
- https://zombies-arent-real.wiki/tactical-support/
- https://gamehandbooks.com/zombies-arent-real/guides/paratroopers-and-outbreak-control/
- https://gamehandbooks.com/zombies-arent-real/guides/militia-broadcast-and-call-to-arms/
- https://steamcommunity.com/app/5185890/discussions/0/568178113995986816/
- https://steamcommunity.com/app/5185890/discussions/0/568178038214266703/
- https://steamcommunity.com/app/5185890/discussions/0/568177767008601617/
- https://steamcommunity.com/sharedfiles/filedetails/?id=3843708909
- https://steamcommunity.com/sharedfiles/filedetails/?id=3843996173
- https://zombies-arent-real-wiki.wiki/en/guide/zombies-arent-real-guide

---

## 5. Controls

### 5.1 PC keybinds

All are rebindable. Mouse 4 and Mouse 5 can be bound. **[MULTI]**

| Input | Action |
|---|---|
| Space | Pause / unpause in battle; READY in planning |
| F1–F4 | Speed ½× / 1× / 2× / 4×; F5 = 8×, dev mode only |
| 1–9 | Deploy slots (Garrison, Mortar, Sniper, …) |
| B | Safe zone |
| G | Gate |
| X | Refund |
| Shift+click | Remove spikes / demolish with refund |
| C | Special-building class overlay |
| V | Height overlay |
| Shift+V | Co-op ownership overlay |
| Tab | Loadout (SP and perks) |
| Alt+middle mouse | Extra map info |
| Left-drag | Corridor, paratrooper drop zone, sniper aim |
| Mouse wheel while dragging | Corridor width |
| Rotate left/right | Unbound by default (v0.43.1) |

- **Tactical pause:** you can issue orders and place abilities while paused. **[MULTI]**
- Auto-pause at level start is planned. **[OFFICIAL]**
- Box-select (drag) a group of units to level them up or refund them all at once. **[MULTI]**
- Clicking a unit shows its stats panel: range ring, kills, ammo. **[MULTI]**

### 5.2 Camera

- Bird's-eye view with zoom, pan and rotate. **[OFFICIAL]**
- Tilt is limited. **[SINGLE]**

Sources:
- https://steamcommunity.com/app/5185890/discussions/0/568177767008462933/
- https://steamcommunity.com/app/5185890/discussions/0/568177480254517184/
- https://www.whisperofthehouse.com/zombies-arent-real
- v0.43.1 notes

---

## 6. Zombies

### 6.1 Outbreaks

- Each stage has several outbreak points, about 5 on later stages. **[MULTI]**
- Each starts from **very few zombies (1–3)**, then grows by infecting civilians. **[MULTI]**
- Points are randomised per attempt: even a small layout change plus RETRY can shift them. **[MULTI]**
- Players say there is a purple marker for the outbreak origin before battle. **[WIKI?]** Other players say they restart to see where outbreaks appear. **[MULTI]** Visibility is therefore uncertain.
- The game "detonates" the outbreak markers at battle start. **[WIKI?]**
- A Free Play mutator can make zombies enter from map edges in waves instead. **[MULTI]**
- Default spread is **organic**, not waves. **[OFFICIAL]**: "The zombies will fan out and begin to infect the population."

### 6.2 Infection

- A zombie touching or biting a civilian turns that civilian into a zombie. Turning is effectively instant; players describe "infection is instant". **[MULTI]**
- Exact turning delay: unknown. **[GUESS]** 0–2 s.
- Officers can be bitten too. A Medic building gives them one free bite, which implies officers turn or die on a bite.

### 6.3 Movement and targeting

- Zombies follow road networks toward live civilians and safe-zone perimeters. **[MULTI]**
- They bunch up at walls and attack the weakest sections, especially corners. **[MULTI]**
- They can damage bridges and buildings (explosive type). **[MULTI]**
- Water blocks normal zombies, so bridges are chokepoints. Destroying bridges reroutes them. **[OFFICIAL]**
- Zombie speed is a **global setting** per a player, editable via mutators. **[SINGLE]**
- Zombies are drawn by crowds: broadcasts pull zombies along the civilian streams. **[SINGLE]**
- There is no documented sound mechanic.
- **[GUESS]**: zombies seek the nearest visible human within a sight radius, otherwise drift toward population or safe zones.

### 6.4 Health scaling

- Zombie HP starts at 1 and grows over time during a battle: `hp = 1.0`, `hp_growth_per_minute = 3.0` (developer's example mutator). **[SINGLE]**, citing the developer.
- HP is **capped at 30** on Normal. **[MULTI]**
- The current zombie HP is shown in the top-right of the UI. **[MULTI]**
- Implication: a 5-damage garrison one-shots only for the first ~1.3 min, and a 10-damage mortar for ~3 min. This makes the opening minutes critical and late-battle persistent DPS important.

### 6.5 Mutants

- Mutants appear from stage 2 onward. Per the developer, there are three types. **[OFFICIAL]** (developer reply, "Zombie Mutations" thread, via gamehandbooks)

| Type | Colour | Behaviour |
|---|---|---|
| **Explosive** | Purple | Explodes when it reaches a wall, dealing 10% of each affected wall cell's max HP (gates included) and 200 damage to buildings within 9 m |
| **Shielded** | Yellow | Every hit deals 3 less damage: turret 1, garrison 2. Fire ignores the shield, and the helicopter kills it outright. Players say it is faster too |
| **Swimmer** | Pink | Enters water when prey is unreachable or when swimming saves more than 20 m. Moves at 60% speed in water |

- **Formation ("mosh pit")** **[WIKI?]**, consistent across 3 fan sites that cite a YouTube video:
  - a spawn check every 15 s
  - a red ring with a 10 s countdown that gathers up to 150 zombies, which fuse or mutate
  - type split: 40% explosive, 20% shielded, 40% swimmer
  - never within 80 m of walls or inside zones
  - pit chance 0% at stage 1, rising to ~20% at the final stage
  - mutants have 3× HP, capped at 90
- A red mutation pop-up exists; the developer acknowledged it. **[OFFICIAL]**
- Killing the cluster before the countdown ends prevents the mutation. **[MULTI]**

Sources:
- https://gamehandbooks.com/zombies-arent-real/guides/zombie-types-explosive-shielded-swimmer/
- https://www.zombies-arent-real-wiki.wiki/en/mechanics/zombies-arent-real-zombie-types
- https://zombiesarentrealgame.wiki/guides/civilian-and-zombie-ai-guide
- https://steamcommunity.com/app/5185890/discussions/0/568178113996048007/
- https://steamcommunity.com/app/5185890/discussions/0/568178113995940587/
- https://steamcommunity.com/app/5185890/discussions/0/571554831822697435/

---

## 7. Civilians

Civilians are shown as white dots; zombies as green dots, and yellow, purple or pink for mutants. **[MULTI]**

### 7.1 States

- **Calm:** idle or milling. Calm civilians respond to broadcast, corridor, hold, bus and medevac.
- **Wary:** since v0.43.1, a civilian who senses danger first *walks away* from it.
- **Panicked:** runs from the nearest zombie and ignores corridors and holds.
  - Lasts ~10 s and is re-triggered by more threats. **[SINGLE]**
  - Since v0.44.0, panic starts as soon as a civilian *sees* even a single nearby zombie, or fire.
  - Panicked civilians head for a safe-zone gate from farther away, won't run back toward zombies to reach one, and zig-zag less.
  - **[OFFICIAL]**
- There is no word-of-mouth warning: refugees passing through calm areas don't alert anyone, and players have asked for it. **[SINGLE]**

### 7.2 How civilians are saved

- They count as saved at the end if they are inside an intact safe zone, or evacuated by an airport/station building, the medevac or the bus.
- Militia and officers do not count.
- Saved % = saved / initial population.
- **[MULTI]**, exact formula [GUESS]

### 7.3 Performance scale

- Tens of thousands of agents. The developer updates the far crowd less often for performance. **[OFFICIAL]**
- For our build: we need a cheap crowd simulation, either level-of-detail ticking or flow fields.

Sources: v0.43.1 and v0.44.0 notes; https://gamehandbooks.com/zombies-arent-real/guides/civilians-corridors-holds-and-safe-zones/

---

## 8. Map and terrain

- **Buildings** are real footprints with heights, and they block movement.
  - **Line of sight:** buildings do **not** block fire. "Buildings can shoot over any wall", and a player suggested a mutator for buildings breaking LOS, which implies they currently don't. **[MULTI]**
  - Range is a circle from the building, except snipers (cone) and railguns (line).
- **Roads and streets** are the walkable network for zombies, civilians and vehicles. Open ground such as parks and grass is walkable; zombies once walked a strip of empty ground past the map edge, which was fixed. **[OFFICIAL]**
- **Water** blocks everyone except swimmers, battleships and aircraft. **[OFFICIAL]**
- **Bridges:**
  - have HP
  - can be destroyed by C4, mines, strikes, howitzer, or a toppled building (Controlled Demolition, or a building collapsing onto it)
  - everyone on a bridge drowns when it collapses
  - the "Weak Bridges" perk lowers their max HP
  - **[OFFICIAL] / [MULTI]**
- **Fire** spreads over grass or brush, including inside walls. Civilians flee it. **[OFFICIAL] / [MULTI]**
- **Building heights** affect artillery and sniper range. **[MULTI]**
- **Map boundary:** zombies and vehicles exit via the nearest road. Outside the boundary the map is faded. **[OFFICIAL]**

---

## 9. Difficulty, options, modes

### 9.1 Difficulty settings

- **Difficulty axis 1: Fixed vs Adaptive.**
  - In Adaptive, the game "takes some time to adapt to your skill level" and gets easier if you keep losing. It has an internal "assist level". **[OFFICIAL]** (developer Jo) + [SINGLE] (config post)
  - Fixed does not change. Players regard Adaptive as much easier.
- **Difficulty axis 2: Normal / Hardcore / Ultra Hardcore** run modes. Ultra Hardcore turns on friendly fire for auto weapons. **[OFFICIAL]**
- **Mutators** (Free Play only):
  - Workshop-shareable rule files with dozens of values: money, SP, zombie HP and growth, clean-up timers, vehicle speed and acceleration, and spawns from the map edge.
  - Runs with mutators are unranked.
  - **[OFFICIAL]**
- The store lists "Adjustable Difficulty" and "Playable without Timed Input". **[OFFICIAL]**

### 9.2 Settings

| Area | Options |
|---|---|
| Language | 17+ languages |
| Display | Font size up to 200%; colour alternatives; camera comfort |
| Audio | Civilian crowd-noise toggle |
| Controls | Keybinds |
| Gameplay | Restore Default Settings, Reset Tutorial, Clear Badges, Erase All Progress |
| Files | Game Files integrity tab; `performance.ini` |
| Dev mode (config.ini) | 8× speed, FPS meter, cinematic mode, battle replay |

### 9.3 Tutorial

- The tutorial teaches gates when you have a safe zone without one. **[OFFICIAL]**

---

## 10. Mobile (iOS) version

- **Listing:**
  - App Store id 6833548041, $4.99 (half the $9.99 PC price)
  - seller Jordan O'Leary, © Octavia Blue LLC (same as the Steam copyright holder)
  - iOS / iPadOS 17.4+, 862.9 MB, rated 13+
  - no in-app purchases or ads
  - **[OFFICIAL]**
- **Version 1.45.1 notes:**
  - Hardcore and Ultra Hardcore unlock on every map once any campaign is cleared
  - SP rises every campaign stage
  - mortars no longer lead targets that stand at a wall
  - APCs and tanks drive out to distant hordes
  - the on-screen keyboard opens for text fields
  - **[OFFICIAL]**
  - These notes are ahead of the PC changelog, so the mobile version seems to track the "Update 3" branch.
- **Content:** described as a full port with all PC content, including importing any city. **[SINGLE]** (review)
  - **No co-op** on mobile: a reviewer requests it. **[SINGLE]**
  - Runs best on iPhone 12+; the largest late stages slow down older phones. **[OFFICIAL]**
- **Touch controls:** not documented. Reviewers call them "intuitive" but say the UI is cluttered or oversized. **[SINGLE]**
- **Android:** no Android version was found.

Sources:
- https://apps.apple.com/us/app/zombies-arent-real/id6833548041
- https://gamehandbooks.com/zombies-arent-real/guides/release-date-price-platforms/

---

## 11. Visual style

For reference only, so that ours can be **distinct**.

- **Camera:** a top-down, bird's-eye view of a real city with zoom and rotate. It has a slight tilt toward a 3D look; the store tags it both "2D" and "3D". **[OFFICIAL]**
- **Rendering:** flat extruded building blocks in map colours. Ground presets include asphalt, sand and snow; building presets include tan, white and brick; there is a night preset.
- **Agents:** civilians and zombies are tiny coloured dots in crowds of thousands.
  - civilians: white
  - zombies: green
  - mutants: yellow, purple or pink glow
- **Overlays:** blue height overlay; class colours (blue, yellow, pink) for special buildings; range rings; a red ring for mutation pits; red breach flags.
- **UI:**
  - top bar shows protected-population %, zone coverage %, zombie HP and money
  - a command bar holds numbered deploy slots
  - a stats panel opens on selection
- **Fonts:** pixel-art UI font by default, with a non-pixel "Carlito" font option.
- **Mood:** a minimal, data-map aesthetic, like a GIS or OpenStreetMap render. It is not a detailed sprite art style.

**Our differentiation idea** [GUESS / design note]: pick a different palette, agent glyphs (not dots, or different colours), our own HUD layout, our own names, and a different camera feel.

---

## 12. Patch history highlights

| Date | Version | Highlights |
|---|---|---|
| 2026-11-13 | EA launch (v0.43.0?) | Windows; campaign, Free Play, co-op, editor, Workshop |
| 2026-11-16 | v0.43.1 (Update #1) | Smarter civilians: corridors follow streets, pre-panic walk-away, gates. Medevac automatic. Security Bus attracts civilians. Toppled buildings break bridges. Camera rotation. Separate Hardcore / Ultra Hardcore leaderboards. **Self-targeting area weapons no longer harm civilians or walls.** Call to Arms 2→1 SP. Corridor price by area ($30 + area). Holds more expensive. Mutators Free-Play-only. **Landlocked zombies → victory after 60 s.** RETRY voids Flawless |
| 2026-11-23 | v0.44.0 (Update #2) | Mac support. Gunship rework (circle, 12-missile barrages, 1 min on / 30 s off). Co-op ownership view. **Civilians panic on sight of a single zombie and on fire.** Nested-zone retreat. Holds follow streets. Airports 5/s within 200 m (500 m big). Battleship gets radio/supply buffs. Command Post planning-only, Rally for abilities. Tank 2 SP, stays, 15 s reload, +25% fire rate. Cruise missile 4 charges/level. **Call to Arms back to 2 SP + 15 s lock**; Detonate 15 s lock. C4 stacking. Sapphire/Emerald/Ruby badges on all scenarios. Unlocks in all modes except Sandbox. Ultra Hardcore friendly fire for auto weapons. Medevac stays until nobody is outside. Bus routes across the map |
| Planned | Update 3 | Editor: per-stage money and SP, outbreak and wave control, 3D view. Auto-pause at level start. Leaderboard resets per version. Hardcore unlocked broadly |
| Planned | Update 4 | Mod features |
| Planned | Update 5 | "Secret experimental feature" |
| Planned | 1.0 (Q1 2027) | More troops, vehicles, aircraft, upgrades |
| ~2026-11-26 | iOS 1.45.1 | See section 10 |

---

## 13. Biggest unknowns and suggested defaults for our implementation

| Unknown | Suggested default for our game |
|---|---|
| Exact lose condition | Lose if alive-and-protected civilians < stage minimum (e.g. 4%), or all zones breached and no civilians outside |
| Badge thresholds | Bronze >0%, Silver ≥8%, Gold >17%, Diamond >25%, plus higher tiers we define ourselves |
| Zombie base speed vs civilian speed | Zombie ≈ calm civilian walking speed × 1.1; panicked civilian slightly faster than a zombie; shielded zombie +30% |
| Turning delay | ~1–2 s |
| Zombie detection radius | ~40–60 m sight |
| Outbreak count per stage | Stage 1: 1–2 points; stage 5: 5–6 points; each with 1–3 zombies |
| Wall HP per cell and upgrade cost curve | Invent our own (unknown) |
| Gate HP | Invent our own (unknown) |
| Garrison / turret range vs footprint formula | Range = base + k·sqrt(footprint area); cost scales likewise |
| Whether planning units can be placed mid-battle | Treat planning units as planning-only; battle uses SP abilities only (this matches evidence) |
| Safe-zone count limit | Small base limit (e.g. 2–3), raised by a perk |
| Fan-wiki stats (sniper 400 m, mortar 600 m, etc.) | Plausible, but treat as defaults to tune, not truth |
