# Plan: Zombie City Sandbox 2 at real national scale

## 0. What I read and measured

I read Region, RegionGen, RoadGraph, Tile, Flow, NavPath, Spatial, Sectors, World, SaveIO, MapPainter, Vehicles, Fires, Director, Replay, Camera, Noise and Rng. I also grepped every module for how it indexes tiles, sectors, buildings and settlements: Strategic, Forces, Logistics, Society, Ecology, Navy, Infrastructure, Engineers, Roles, Setup, Dispatch, Command, Media, Stats, WorldView and Game.

I ran the probes from the existing compiled classes in `build/test` and wrote no files.

**`Mem` (seed 7, Coast; heap in use after GC):**

| Map | World memory | Build time | Buildings | People |
|---|---|---|---|---|
| 1536 | 33 MB | 0.88 s | 2,173 | 1.25M |
| 2304 | 61 MB | 1.17 s | 3,662 | 2.26M |
| 3072 | 103 MB | 1.90 s | 6,005 | 3.31M |

**Where the memory goes**, worked out from the array sizes in the code (they add up to the measurements):

| Map | `Region.tile` | `bldAt` (char per tile) | `nav` | `Flow` (3 shorts per nav cell) | `NavPath` (12 B per nav cell) | `Spatial` | Sum |
|---|---|---|---|---|---|---|---|
| 2304 | 5.3 | 10.6 | 1.3 | 8.0 | 15.9 | 5.3 | 46 of 61 MB |
| 3072 | 9.4 | 18.9 | 2.4 | 14.2 | 28.3 | 9.4 | 83 of 103 MB |

- At 2304, `RegionGen.height` (a float per tile) adds another 21 MB of garbage while the map is being built.
- If the same dense layout were used for a 28,672-tile map, it would need about 6.7 GB:
  - tiles 822 MB
  - `bldAt` 1.6 GB
  - `NavPath` 2.5 GB
  - `Flow` 617 MB
  - `Spatial` cells 822 MB, plus `lBlk`/`zBlk` 26 MB
  - the `Vehicles` 128 px grid 103 MB
  - `RoadGraph` node buckets 13 MB
- So every per-tile and per-cell array has to become chunked or active-area-only.

**Speed (`Probe`, 2304 map, 20,000 dead):**
- 3.28 ms per street step.
- Strategic fast-forward: 3 game days (432 ten-second steps) in 1.0 s. That is about 2.3 ms per step for 5,184 sectors with every module running, an upper bound of roughly 450 ns per sector per update on this 4-core desktop. Assume a phone is 3-4 times slower.

### Code facts that drive the design
1. `Region` holds dense `tile[W*H]`, `bldAt` (char per tile, 65,534-building limit), and `nav[]` (32 px cells).
   - `Flow` and `NavPath` index `r.nav` linearly.
   - `SaveIO` writes the whole `tile[]` and the whole flow field.
2. `RoadGraph.addEdge` scans every edge to avoid duplicates, so building it costs O(E²). At about 300k edges that is impossible.
   - The node bucket grid is 256 px, which is 3.2M buckets at 28,672 tiles.
   - `Region.closeBarricadedRoads()` with no bounds samples tiles along every edge.
3. About 70 loops run over every sector (`for s < sec.n`), and 26 loops of the form "settlement[s] == st" make the cost O(settlements × sectors). They are in Strategic (evacuation, homecoming, hordes), Society, Logistics, Infrastructure, Media, Roles, Setup, Dispatch, Forces and Stats.
   - The horde target search is O(sectors) for each horde that rethinks.
   - `Sectors.update` recomputes `cam[]` and runs `drift()` (8 neighbours × `attraction()`) for every sector every second.
   - `Spatial.build` does `Arrays.fill` on four per-sector arrays and on `lBlk`/`zBlk` every step. At national size that is about 25 MB cleared per step.
4. `Director` stores 2 × n bytes per game hour for the timelapse. At 200k sectors that is 400 KB per hour, or 288 MB over 30 days.
5. Init-time scans read every 4th tile of every sector (Ecology terrain costs, Navy coast, Infrastructure farms, the Game land mask), and the New Game preview paints every tile of a freshly generated region.
6. Every per-building array is sized by `r.bCount`: Fires (6 arrays), `World.doorX/doorY`, `secBuildings`, `WorldView.scorched` and its bucket index. Society picks a random building from the whole country for looting.
7. Two clocks:
   - Street level: one simulated second is one game minute at 1x, and people walk 20 px/s (about 0.3 km per game hour).
   - National level: the speeds look the same in px/s but were tuned to a 9 km country:

| Mover | Now (px/s) | Now (per game hour) | Crossing today's 9.2 km |
|---|---|---|---|
| Horde (literal 11 in `Strategic:400`) | 11 | 165 m | 56 h |
| Refugees (literal 28 in `Strategic:835`) | 28 | 420 m | – |
| Convoy | 35 | 525 m | 17.5 h |
| Train | 90 | 1.35 km | – |
| Formations | 26-45 | 0.4-0.7 km | about 19 h |

8. Things that already work in our favour:
   - `Noise` and `Rng.hash/unit` are pure functions of (seed, x, y), so any chunk can be generated on its own.
   - The camera is already a recorded input.
   - `Ents` positions are floats; at 590k px the precision is about 1/16 px, which is fine.

## 1. Target numbers

- **Tile size:** stays 16 px = 4 m.
- **Map sizes:**

| Map | Side | Width | Sectors (64 tiles) | Districts | Coarse cells (16 tiles) |
|---|---|---|---|---|---|
| State | 20,480 | 82 km | 102,400 | 1,600 | 1.64M |
| Country | 28,672 | 115 km | 200,704 | 3,136 | 3.2M |
| Large | 36,864 | 147 km | 331,776 | 5,184 | 5.3M |

- **Settlements (Country map):**

| Kind | Count | Population | Size |
|---|---|---|---|
| Capital | 1 | 1.2M | 16-19 km across, about 225 km², about 5,300/km² on average (20k/km² in the core); about 200k buildings, about 6 residents per building |
| Cities | 5 | 150k-450k | 7-13 km across |
| Towns | ~50 | 5k-40k | 1.6-4 km across |
| Villages | ~250 | 300-2,500 | – |
| Countryside | – | 20-50/km² (about 300k in all) | – |

  The Country map holds about 3.5M people and about 550k buildings, none of them stored nationally.
- **Street lattice:** one global lattice. Streets every 16 tiles (64 m), avenues every 64 tiles (256 m), which fall exactly on chunk and sector borders. Arterials every 192 tiles. Superblocks merge lattice cells inside a chunk by dropping minor streets according to a hash, so blocks come out 13, 29, 45 or 61 tiles wide. Blocks never cross a chunk border, so each building belongs to exactly one chunk.
- **Chunk:** 64×64 tiles, the same square as a sector (one to one).
  - Holds tiles (4 KB), a local building index (short[4096], 8 KB), 32×32 nav (1 KB), buildings stored as structure-of-arrays with doors (about 60 on average, up to about 300; 2-10 KB) and the residents worked out for each building.
  - About 16-24 KB resident.
  - A chunk is 4 MapPainter paint chunks (32 tiles each).
- **Sectors:** 64 tiles (256 m), up from 32.
  - Above 50k sectors, the per-sector arrays must be slimmed to 80 B or less in total. Today all modules together use about 110 B: `driftX`/`driftY` become bytes, `hot`/`panic` become shorts.
  - At 80 B: about 16 MB on the Country map, 26 MB on the Large map.
- **Districts:** 8×8 sectors (2 km). Each keeps sums (dead, living, infected), a flag for whether anything is happening, an "awake" list and a name.
- **Coarse national grid:** 16-tile cells (64 m). One byte of land cover plus one byte of height. 6.4 MB on the Country map, 10.6 MB on the Large map.
- **Road graph (Country):** every street stored, about 155k junctions and 300k roads, about 16 MB. The highway and arterial level is about 20k junctions.
- **Memory budget, phone (Country map, 256 MB `largeHeap`):**

| Item | MB |
|---|---|
| Coarse grid | 6.4 |
| Nation data (rivers, roads as lines, lattice settings, facilities, settlements) | 2 |
| Road graph | 16 |
| Sectors (slimmed) | 16-22 |
| Chunk cache, 768 × 20 KB | 15 |
| Active-area sim pages, up to 512 chunks × 22 KB (`Flow` 6 KB, `NavPath` 12 KB, `Spatial` 4 KB) | 11 |
| Individuals (60k, as today) | 9 |
| Overlay | ≤ 1 |
| Painter: country picture (896² on a phone, 1,792² on desktop) | 3.2 |
| Painter: district pictures | 16 |
| Painter: street chunk pictures | 40 |
| Timelapse at district resolution (6 KB per hour × 720 h) | 4.3 |
| **Total** | **about 145-150** |

  That leaves about 100 MB of headroom for generation (the coarse height grid needs about 13 MB while it is being built).
- **Memory budget, desktop:** chunk cache 4,096 (80 MB), paint cache 80 MB, country picture 12.8 MB; about 260 MB in all.
- **Cache sizes** come from a new `Platform.maxMemory()`: about 3 KB of chunk cache per MB of heap.
- **Generation time:**
  - A new game (coarse layer only): 3 s or less on desktop, 8 s or less on a phone.
  - One chunk: 1.5 ms or less on desktop, 5 ms or less on a phone. Tiles take bilinear coarse height plus 2 octaves of detail noise, about 3 noise evaluations per tile instead of today's about 13.

## 2. Architecture

### 2.1 Coarse national layer (`Nation`, built by `NationGen`)
- **Land cover and height** on the 16-tile grid.
  - Land cover values: deep, water, sand, grass, forest, farm, rock, urban, park, base, airfield.
  - Terrain noise frequencies are set in km, not as `size/1024` as in `terrainRow` today. Tile-level terrain is the bilinear coarse height plus detail noise, so the country picture and the streets agree.
- **Rivers and coast.**
  - Rivers are polylines with a width (descending the coarse height), and the river bias carries over from the presets.
  - Lakes and the coast come from the height thresholds.
- **Settlements.** Placed on the coarse grid using today's `landFrac`/`waterNear` scoring, but with the realistic radii above.
  - Each has a centre and sub-centres; the capital has 3-5 nuclei.
  - Each has a district raster at sector resolution: one byte for the district type (CORE, DENSE, MIXED, SUBURB, INDUSTRIAL, PARK, CAMPUS, RURAL) and one byte for density class, from the distance to the nuclei plus noise, dropped on water.
  - **Residents per sector are worked out once here and are authoritative.** Population becomes `Sectors.home`. Chunks only share each sector's count out among its buildings, so the count never depends on what has been generated.
- **Sector summaries** (one byte each): water, deep water, forest, rock, road, farm and built-up shares. These replace the init-time tile scans in Ecology, Navy, Infrastructure and Game.
- **Facilities.**
  - Counts follow population: police stations 1 per about 40k (about 30 in the capital), hospitals 1 per 100k, fire stations 1 per 30k, plus the existing single facilities.
  - Each reserves a lattice block (a superblock if needed). Its building rectangle and yard are worked out from the block with the existing `facility()` layout and stored in the existing `Region` building arrays. These "national buildings" have small ids, so `Facility.building`, `f.x/f.y` and `f.node` stay valid. No `snapToOpenGround` is needed: the template puts the yard on LOT.
- **Large sites** (army bases, prisons, airfields, naval base, port): a list of rectangle-painting operations plus national buildings plus graph edges. This is today's `layoutBase`/`layoutAirfield` code turned into data.
- **Highways and railways.**
  - A* on a 64-tile cost grid (448² cells on the Country map; today's `cellCost`), smoothed, stored as HIGHWAY edges in `roads` and as `rails`.
  - Bridges are flagged where an edge crosses water.
  - Entry points stay as they are.
- **Street lattice graph** for every settlement, built directly from the lattice formula (no tiles):
  - Streets across water only on avenues, as bridges (the existing rule in `street()`).
  - Superblock merges by hash.
  - Duplicate edges avoided through canonical lattice ids, plus a `HashMap<Long,Integer>` fallback.
- **States, grids and networks:** today's `states()` and `network()`, unchanged.

### 2.2 Chunks on demand
- **`ChunkGen.generate(nation, cx, cy)` is a pure function.** All randomness comes from `Rng.hash(seed, chunk, salt)` or a block's own stream `Rng(hash(seed, settlement, k, j))`, never from a shared Rng. Use `StrictMath` for trigonometry in generation, so desktop and Android build the same chunk.
- **Steps:**
  1. Terrain tiles.
  2. Rivers and lakes.
  3. Draw every road edge from the per-chunk edge bucket (width from `ehalf`, bridge tiles over water) and rails.
  4. Site rectangle operations and national buildings that touch the chunk.
  5. Each lattice block in the chunk:
     - facility-reserved blocks: LOT/PLAZA ground under the national building;
     - otherwise `fillBlock` (existing logic, district type from the sector raster);
     - lots under a highway corridor are dropped.
  6. Farmhouses in FARM cover, by hash.
  7. Doors (today's `World.doors` per building).
  8. Nav.
  9. Share the sector's residents among residential buildings by floor space, with the largest remainders rounded up.
- **Building ids:**
  - National buildings: 0..N-1 in `Region`'s arrays.
  - Chunk buildings: `0x40000000 | chunk << 12 | local`.
  - Accessors replace direct `r.bx[b]`: `bx(id)`, `bkind(id)`, `bres(id)`, `doorX(id)`.
- **`ChunkCache`:**
  - LRU with pinning.
  - A background thread prefetches around the camera and along vehicles' routes. It only fills the cache.
  - Overlays are applied on the game thread when a chunk is first used (the overlay version is checked).
  - If two threads generate the same chunk, the results are identical; a per-chunk in-progress state with a wait avoids the waste.
- **Determinism rule:** the simulation reads only "sim-active" chunks, and that set is a deterministic function of simulation state.
  - The set is recomputed once a second at the start of `secondly`, single-threaded. It contains the chunks of hot or camera sectors plus a 1-chunk ring, the chunk of every free individual and ground vehicle in an active area plus a ring, chunks with building fires, and chunks spawned into.
  - A chunk entering the set is fetched or generated synchronously at that moment. That only costs time, never changes the result.
  - The parallel think and move phases never generate. `Audit` checks that every free individual stands in an active chunk.
  - A deterministic priority applies the cap (individuals first, then hot sectors, then the camera).
  - Chunks leave the set after 10 quiet seconds.
  - Rendering reads the cache directly and never affects the simulation.
- **Overlay** (saved): per chunk, sparse tile edits (packed local index plus tile) for barricades, craters and blown bridges, and a bitset of destroyed buildings. Rubble is redrawn from the bitset, about 4 B per destroyed building, not one entry per tile. Blown bridges stay as `ealive` on the graph.

### 2.3 Routing on two levels
I recommend one road store with two-level search, rather than separate per-chunk street graphs.

Why one store: 155k junctions is 16 MB, every road edit (`ealive`, the barricade penalty) has one home, and vehicles' `int[] route` and `roads.nx[n]` stay as they are.

- **Level 1:** highways, arterials and avenues, with their own compact adjacency (about 20k junctions).
- **Level 2:** minor streets.
- **Search:**
  - Trips under about 3 km: plain A* with a node budget.
  - Longer trips: a bounded Dijkstra over level 2 from each end to collect up to 8 level-1 entry points with their costs, then a multi-source, multi-target A* on level 1, then stitch the route together.
- **Fixes:**
  - Duplicate check through a hash.
  - Node buckets at 2,048 px.
  - Edge buckets per chunk (about 2.4 MB) for drawing roads into chunks and for bounded `closeBarricadedRoads` (barricades read from the overlay, not from tiles).
- **Fallback:** if the Large map's graph goes over 25 MB, minor-street adjacency can be worked out from the lattice formula without storing it. Keep that as a hook only.

### 2.4 Scent field and foot paths only in active areas
- **Paging:** `Region.nav`, `Flow` (dist/stamp/step), `NavPath` (g/prev/stamp), `Spatial` (16×16 cells of 64 px per chunk, plus blocks) and the `Vehicles` grid are all paged per active chunk through a page table the size of the chunk grid (`int[200,704]`, 0.8 MB).
- **Flow:** the BFS crosses page borders through the table, and inactive pages count as blocked (deterministic, because the active set is deterministic). Distances from a BFS are unique, so `Flow` gives the same answers as today wherever every chunk is active.
- **`Spatial`:** clears only the pages and sectors it touched; no `Arrays.fill` over the whole map.
- **`NavPath`:** paths are searched only through active pages. If the goal lies beyond, the squad heads for the nearest frontier cell and plans again as pages activate.
- **Vehicles:** a vehicle with no active chunk near it goes into "transit". It advances along its route at a national road speed with no collisions, and turns back into a normally driven car when it enters an active chunk. This also fixes response times (see 2.8).

### 2.5 Sectors at the new size
- **Count:** Country map 200,704 sectors, of which about 45-60k have anyone living in them.
- **Districts:** about 3,136 (8×8 sectors), each with sums and an awake flag. A district is awake if any sector in it has dead indoors, infected, a hot timer, panic, fires, a horde arriving, the camera, or a neighbour that is awake.
- **The once-a-second work runs over awake districts' sectors only.**
  - On today's maps, "awake" can be made exactly conservative, so outcomes don't change.
  - `drift`, `cam`, `migrate`, `spill`, Ecology hunger and nests, Society holdouts, Director peaks, Navy coastal, Dispatch, Recovery and Engineers all switch to awake lists.
- **Per-settlement sector lists** (`int[][]`) with running totals replace every O(settlements × sectors) loop.
- **`Sectors.townDir`** becomes a multi-source BFS on the sector grid instead of a 25×25 scan per sector.
- **Hordes** pick targets from district sums: the nearest awake or populated district, then the best sector inside it.
- **Timelapse and heatmaps** sample at district resolution on national maps (6 KB per game hour; every 3 hours after day 3).
- **Estimated cost per update (desktop; phone about ×3.5):**

| Situation | Cost per update | Fast-forward, one game day (144 steps) |
|---|---|---|
| Quiet country (district scan 3,136 × 20 ns, plus settlements) | about 0.3 ms | 45 ms |
| War in the capital (about 5k sectors awake) | about 2.5 ms | 0.36 s desktop, about 1.2 s phone |
| Whole country collapsing (60k awake) | 27 ms flat; 8 ms with staggering | 1.2 s desktop, about 4 s phone |

  Staggering: in fast-forward, quiet-but-awake districts update every 4th step with 4× dt, in a phase fixed by district id. This is deterministic.
- At 1x the update runs once a second, within the 28 ms frame budget.

### 2.6 Drawing
- **Country view** (zoom below about 0.012, with `minZoom` derived from the map size: Country about 0.0023):
  - Coarse land cover picture, 1 pixel per cell (896² on phones, 1,792² on desktop).
  - District density tint from a sector-resolution picture.
  - Rivers, highways and rails as vector lines.
  - Settlement and facility symbols and labels.
- **District view** (0.012-0.2), new in `MapPainter`:
  - 512-tile (2 km) pictures at 1 pixel per 2 tiles (256 KB each; budget 16 MB).
  - Painted from coarse cover plus graph edges by kind plus lattice blocks filled with roof shades by district type and density.
  - Needs no chunk generation.
- **Street view** (from 0.2): today's 32-tile pictures at 4 levels of detail, painted from cached chunks.
  - A missing chunk shows the district picture and is queued for the background thread.
  - The camera-detail threshold stays at 0.3, so at most about 60 sim-active chunks come from the camera.
- **New Game preview:** painted from the coarse layer only.

### 2.7 Things you can tap
- **Settlements:** sheet as today, plus districts and population.
- **Districts:** new; name, people, dead.
- **Facilities:** nearest symbol at country and district zoom; at street level, a national building opens its facility sheet.
- **Buildings:** new `inspBuilding`, an encoded id, for a building in a loaded chunk. Shows kind, floors, residents, and how many are sheltering, estimated as `popIn[s] × bres/home[s]`.
- **Lookup:** O(1) through `sec.settlement[]`, plus a bucket list for about 1,000 facilities.

### 2.8 Timing and the rules in content.ini
National movers get speeds in km per game hour (1 km/h = 66.7 px per game second at 4 m tiles), stored as content.ini rules with a `@national` override, so today's maps and the balance test keep today's values until the switch.

| Mover | Proposed | px/s | Crossing the 115 km Country map |
|---|---|---|---|
| Horde | 2 km/h | 133 | 58 h, the same pacing as today |
| Refugees on foot | 3 km/h | 200 | – |
| Refugees by car (jammed roads) | 8 km/h | 533 | – |
| Convoy | 30 km/h | 2,000 | 3.8 h |
| Train | 60 km/h | 4,000 | – |
| Formation, road march | 20 km/h | 1,333 | – |
| Formation, tactical | 4 km/h | 267 | – |
| Ship | 25 km/h | 1,667 | – |
| Plane | 400 km/h | 26,700 | – |
| Vehicle in transit inside a city | 25 km/h | 1,667 | – |

- The literal 11 and 28 in Strategic become rules.
- Police response times stay about what they are now, because station density becomes realistic (stations 1-1.5 km apart, about 40 game minutes as today) and long drives go through transit.
- **Distances become km rules:**

| Rule | Today | Today in metres | Proposed |
|---|---|---|---|
| `trainOver` | 2,500 px | 625 m | 20 km |
| `troopTrainOver` | 4,000 px | 1 km | 30 km |
| `airliftDistance` | 7,000 px | 1.75 km | 60 km |
| Horde sensing (code) | 24 sectors | – | 6 km |
| Horde merge (code) | 200 px | – | 500 m |

  The `nearestNode` search radii in code also scale with the map.
- **Per-sector rules × 4 for the larger area:** `indoorDensity`, `sectorSpill`, `hordeSize`, `nestMin`, the emergence caps (40/12/28) and the bite floor. The migration rate is halved so the mass moves as fast as it does today.
- **Evacuation:** capacity per highway exit (`evacPerHourPerExit` ≈ 4,000), so a capital with about 8 exits moves about 32k people an hour.
- **Unchanged:** time-based rules, and street-level walking and driving speeds.

### 2.9 Saves, replays, determinism
- **Save version 5.** Version 4 still loads, as today's maps.
- **Contents:**
  - Settings of the nation (size, preset, seed).
  - The overlay.
  - Floors of national buildings.
  - Road `ealive`.
  - Sectors sparse: the fields that differ from their starting values, with runs of zeros compressed.
  - Only the active `Flow` pages.
  - Everything else as now.
- **Expected size:** 0.5-2 MB typically, about 5 MB at worst with 60k individuals.
- **Replays** stay events-only, a few KB, and rebuild through the coarse generator.
- **Exactness rests on:**
  1. chunk generation being pure;
  2. the active set depending only on simulation state;
  3. the background thread filling the cache only;
  4. no logic iterating a HashMap.
- **New tests:** a replay and a save on a national map; chunks generated in a scrambled order on 1 and 4 threads give the same bytes; after the cache is evicted and refilled, the state hash is identical.

## 3. Phases
Every phase merges with `./test.sh` green and a working APK. National maps stay off the New Game menu (Probe and tests only) until P10, so the game ships after every phase.

**P0. Probes and baselines** (low risk)
- Files: `desktop/src/Mem.java` (memory by component), `Probe.java` (cost of the once-a-second update, steps of fast-forward per second), new `desktop/src/ScaleProbe.java`, and a guard test in `Tests.java` for the once-a-second cost.
- Verify: numbers match section 0.

**P1. Chunked storage of tiles** (low-medium risk; `t()` is on hot paths, so watch the 20k-dead perf test)
- Done: `Region.tile` and `bldAt` become pages in a `ChunkStore` (new `Chunk.java`, `ChunkStore.java`), all chunks resident for today's maps.
- Done: add `Region.sect` (still 32) and building accessors.
- Files: `Region.java`, `RegionGen.java` (its 15 direct `r.tile` writes go through a raw writer), `SaveIO.java` (writes the same bytes in the same order), and `Game.java` line 1016 (the land mask).
- Verify: `checksum()` identical, every test green, perf test within 5%.
- As built: `ChunkStore` holds per-page `byte[]` tiles and `short[]` buildings in exactly `Chunk.tile`/`Chunk.bld`'s layout and encoding (Region's own buildings stored as `-(id + 1)`, as Chunk stores national buildings; so Region now allows 32,768 of them). Page index is `cy * pw + cx`, which equals `Chunk.index` on a national map, and `store.attach(chunk)` makes a generated Chunk a page as it is (no copy). There is no separate `Chunk` page class: today's maps hold plain arrays, with no Chunk objects. `Region(w, h, seed, preset, sect, allPages)` with `allPages = false` leaves pages unresident and, until P2 pages it, gives no `nav`. `building(tx, ty)` returns Region ids or encoded chunk ids, and `bx(id)`...`bset(id)`, `doorX/doorY(id)` (px; World hands Region its door arrays) and `chunkOf(id)` read either kind.

**P2. Active-area paging** (medium risk)
- Done: `ActiveSet`; paged `nav`, `Flow`, `NavPath`, `Spatial` and the `Vehicles` grid, with clearing of touched cells only.
- Files: new `ActiveSet.java`, `Region.java` (nav, `lineOfSight`), `Flow.java`, `NavPath.java`, `Spatial.java`, `Vehicles.java` (grid), `World.java` (step order), `SaveIO.java` (flow pages), `Audit.java`.
- On today's maps the set is "everything"; a test forces sparse mode on a 1024 map.
- Verify: the 1-vs-4-threads, save, replay and "everyone accounted for" tests in both modes.
- As built:
  - **`ActiveSet`** (`World.act`) owns a slot per active page: `slotOf[page]` (-1 inactive) and `pageOf[slot]`. Dense (today's maps): every page active, page p is slot p, never recomputed. Sparse (`ActiveSet.sparseDefault`, read by `new World`; tests set it, P7 should make national maps sparse by construction): recomputed by `update()` at the start of `secondly` (not in strategic fast-forward; also on a new game's first step). Wanted, in priority order until `limit` (512): every free individual's chunk, then a ring round each; chunks with a building fire (`Fires.burningAt`); hot sectors' chunks plus a ring; the camera's chunks plus a ring; then a ring round each ground vehicle that is moving or crewed and stands in a chunk already wanted this update. Chunks leave after `QUIET` = 10 game seconds unwanted (page order); entering ones get a slot (free stack, else a new one; users' arrays grow by doubling). `touchPx(x, y)` makes a chunk active at once; `Ents.spawn`, `alight` and `rise` call it, and so does a vehicle in transit arriving or replanning. `Source.fetch/release` is the hook for P7's ChunkCache (null today: every page is resident).
  - **Paging:** `Flow`, `NavPath`, `Spatial` and `Vehicles` implement `ActiveSet.Paged` (`slotsGrown`, `slotAssigned`) and keep flat arrays indexed by slot. Flow/NavPath cells are `slot << 10 | y << 5 | x` (32x32 a page; in dense mode slot = page, so no table load), with an interior fast path and page-table lookups only on a page's edge; an inactive page is blocked. In dense mode `Spatial` and the vehicle grid keep the old row-major layout (`1 + cy * cw + cx`, never paged: paging them cost about 7% in the 20k test). In sparse mode `Spatial` cells are `cellOff + (slot << 8 | ...)` (16x16 a page) and blocks `blkOff + (slot << 4 | ...)`; the extra row and column past the map (positions were always clamped into `px/64 + 1` cells) are fixed "edge" cells at the front of the arrays, and index 0 is the shared empty cell of every inactive page. Callers find cells only through `sp.cell(cx, cy)`, `cellOf`, `cellX/cellY` (ArmedAI, CivAI, Combat, Dispatch, Undead, Vehicles, WorldView were changed from `cy * cw + cx`). `Spatial.build` clears only the cells, their blocks and the sectors it touched. The Vehicles 128 px grid is paged the same way (`gcell`, 8x8 a page).
  - **Navigation cells** live in `ChunkStore.nav` (32x32 per page, `Chunk.nav` on an attached chunk), so they follow residency, not activity. `Region.nav` is gone: use `navAt`, `navOpen`, `navPage`, `navCopy` (tests). `lineOfSight` returns false across a page that isn't resident.
  - **NavPath:** a goal on an inactive page sends the search towards it and stops at the first frontier cell popped (one with an inactive neighbour); the path then ends there, without the goal point. `straightWalkable` treats inactive pages as blocked. Squads replan on their timer, by when the pages round them are active.
  - **Transit:** a `V_DRIVE` vehicle whose chunk isn't active moves junction to junction along its route at `Vehicles.TRANSIT_SPEED` (1,667 px/s = 25 km/h; becomes a rule in P9) with no collisions or barricade checks, replans if a road on its route is dead, and drives normally again on the first step it stands on an active page. Transit vehicles are in no grid cell. `transitSteps` counts it.
  - **Saves:** a dense game still writes version 6, byte for byte as before (the flow field is written row by row from `atCell`). A sparse game writes version 7: the set (`limit`, `fresh`, then each active page with its last-wanted second) right after the header, and the flow field as 1,024 shorts per active page in page order. `SaveIO.load` makes the World sparse from the version and restores the set before anything else. Versions 3-6 load as before.
  - **Audit:** every free individual stands in an active chunk.
  - **Evidence:** `Audit.hash` at every 10 s and the compressed save's SHA-256 identical to before on four scenarios (768 sandbox and lab_leak with a reload, 1024 with 20k dead, 1024 with 2,500 dead over 120 s). Sparse mode on the last of these gives the same hashes as dense for the first 100 s, then differs (the set starts to matter), with about 80-100 of 256 chunks active. Tests: the four tests above run again in sparse mode at 1024, plus "sparse: chunks follow everyone, leave when quiet, and cars cross the rest in transit".
  - **Perf and memory:** the 20k-dead test on one thread, both builds alternating in one JVM (separate class loaders, 12 measured rounds each, two runs with the order swapped): 1.011 and 1.009 of before. `Mem` (dense): 56 MB at 2304 and 93 MB at 3072, as before (the navigation grid now counts under `r.store`). Sparse, the same new game after 40 steps with no camera: 20 MB at 2304, 34 MB at 3072 (Flow, NavPath, Spatial and the vehicle grid hold only the active pages; tiles stay fully resident on RegionGen maps).
  - **For P7:** Sectors.connectivity reads `navOpen` over the whole map (needs the coarse layer); `Vehicles.arrive/findSlot` reads tiles up to about 400 px round the arrival point, but only the arrival chunk is touched; `Spatial` and the vehicle grid assume a square map; replay files don't record the mode (they follow `sparseDefault`); P4's next save version has to carry both the version-7 set and its own overlay.

**P3. Sector scalability**, split three ways:
- **P3.0:** new `SectorIndex.java` (per-settlement lists, districts, awake lists) plus hooks in `Sectors.java`.
- **P3a:** `Sectors.java`, `Ecology.java`, `Navy.java`, `Fires.java` (the `secFires` loop), `Director.java`, `DirectorScreens.java`, `Recovery.java`, `Engineers.java`, `Command.java`; also `Region.SECT` → `r.sect` in these files.
- **P3b:** `Strategic.java`, `Society.java`, `Logistics.java`, `Infrastructure.java`, `Media.java`, `Roles.java`, `Setup.java`, `Dispatch.java`, `Forces.java`, `Stats.java`, `Military.java`, `Vehicles.java` (`secCars` only, after P2), `WorldView.java` (SECT only).
- Risk: medium, though outcomes can be identical.
- Verify: `Audit.hash` identical to before on fixed seeds (add a golden-hash test at the start of P3), balance band unchanged, fast-forward time at 2304 no worse.
- As built:
  - **`SectorIndex`** (`Sectors.idx`): `bySettlement[st]` (ascending sector lists; `settlementSectors(-1)` gives the sectors outside every settlement; `sectorsOf(boolean[])` merges several lists in map order), `homeBySettlement`, districts of 8x8 sectors (`dw`, `dh`, `dn`, `district(s)`) with `dead`, `living`, `infected` sums, and the awake set. `reindex()` rebuilds it after Sectors' `settlement`/`home` are filled in (P7: from the nation's residents); `reset()` (a new game, `SaveIO` after the sectors load) wakes every district.
  - **Awake** is exactly conservative: a sector is quiet when `zIn`, `inf`, `hot`, `panic`, `firstZ` (-1), Ecology's hunger, nest timer, nest and strain, and fires in it are all at rest; every once-a-second loop leaves such a sector exactly as it is. A district is active if a sector in it isn't quiet, or anyone is free or a body in it, or a vehicle with people aboard, or the camera; the set is the active districts plus the ring of 8 round each (the ring covers everything a sector's update writes next door, and an individual can't cross it in a second), plus the hospital district of any town with the infected or the dead indoors. It is worked out in `begin()` at the start of `Sectors.update`, scanning only the districts awake the second before (sums computed there). `cam[]` is set and cleared from a list, exact everywhere.
  - **Hooks:** every write that raises `zIn`, `inf`, `hot` or `panic`, and every write to `popIn` (decrements too), goes through `sec.touch(s)` (`zIn[sec.touch(s)] += n`, about 90 sites in 20 files, tests included), which wakes the district at once, so loops later in the same second see it (`first()/next(s)` read the flags live, in ascending sector order, the order of a plain loop). Because sleeping districts' `popIn` never changes unseen, `totalPop()` and `popBySettlement()` are running totals of the sleeping districts plus a pass over the awake sectors.
  - **Loops moved:** Sectors (update, drift; `migrate`/`spill` run inside it; drift is skipped in fast-forward, where nobody reads it), Ecology (update, nests drawn, `splitHordes`), Strategic (horde targets, evacuation, homecoming, `home`, `settleHome`, `settle`, safe points, `cityAlive`), Society (holdouts over awake sectors merged with a holdout list, families town by town, militias, camps, colonies), Navy (ship targets; the coast guard over the evacuating towns' merged lists), Fires (`untended` over the dark towns' lists merged with the awake sectors; `secFires` cleared from a list), Director, Recovery, Command, Dispatch (calls, perimeters, cordons), Forces (nests, `frontFor`, `infectionCentre`), Military, Roles (precinct district as a list, `noInfected`, `deadInState`, `infestedShare`), Media, Logistics, Infrastructure, Setup (`clearance` and the settlement loops), Stats (`recount`), Weather (heat rot). Horde targets and splits search the 49x49-sector box round the horde in map order, skipping districts with `!mayLive(s)` (asleep and nobody in them when last awake): the same answer as the old full scan. `Sectors.townDir` is worked out per sector on first use with an outward ring search (nearest by straight-line distance, lowest index on ties: exactly the old 25x25 answer) instead of a BFS, which would not have kept the old result. `Sectors.connectivity(tx0, ty0, tx1, ty1)` redoes only the sectors round a wall or a blown bridge (Engineers, Strategic); the full version remains for construction, loading and Undead.
  - **National-only:** staggering (`stagger = w.national`, in fast-forward): districts awake but not busy (no dead among the living, no infected, no hot sector, no camera, nobody out) are due every 4th step in a phase fixed by `(step + district) % 4`, with 4x dt (Sectors.update and Ecology). Director's heatmaps and timelapse are by district on national maps (`coarse`, `cell(s)`, `lapseW x lapseH`), sampled every 3 game hours after day 3; WorldView still reads `director.peak/deaths` by sector (fine on today's maps; P8 should read `peak[director.cell(s)]`).
  - **Saves:** Ecology, Society and Director write their per-sector arrays as P4's runs (marked by a negative count where the old format had the count first; older saves still load).
  - **`Region.SECT` → `r.sect`** in Sectors, Ecology, Society, Navy, Infrastructure, Forces, Dispatch, DirectorScreens. Left (not P3's files): AudioDirector, Game, Vehicles, WorldView.
  - **Evidence:** test "golden: fixed seeds play out exactly as recorded": five games (1024 sandbox with 2,500 dead; 1536 lab leak; 2304 sandbox with 4,000 dead; 2304 "evacuate" with its hordes, to the game's end; 1536 "random" with 20,000 dead, put down so districts sleep and wake), 3 street checkpoints then one per fast-forward day (4-8 days), each hashing the state (`Audit.hash`, every sector's counts, timers and ecology, hordes, statistics) and the whole save (drift left out). Both were recorded on the code before P3 (91fecad: P2, P4, P8, P9a in) and are identical with P3, with `SectorIndex.paranoid` on (every start checks that every sleeping sector is quiet and the frozen totals are right). The save hashes were then recorded again when the three modules' saves became sparse (state hashes unchanged). All 96 tests pass, balance band included.
  - **Speed, today's maps** (2304, seed 7, 2 cores, the code before P3 and after, alternating): quiet fast-forward 2.1-2.6 → 0.31-0.35 ms an update (a game day 0.30-0.37 → 0.05 s); with 8,000 dead after a minute, 2.6-3.0 → 0.9-2.0 ms (a day 0.38-0.43 → 0.14-0.28 s; 3 days 0.9-1.0 → 0.4-0.5 s). The once-a-second update at 1x with that outbreak in view is unchanged (about 7.5 ms): there everything is awake.
  - **Speed, national** (`ScaleProbe sectors`: a World on a 28,672-tile Region with 200,704 sectors filled from `NationGen` (3.98M people), its pages one shared grass or water page, no facilities, roads or buildings; 2 cores; dt 10 in fast-forward):

| Case | Awake sectors | 1x once a second | Fast-forward update | Game day | Staggered update / day |
|---|---|---|---|---|---|
| Quiet country | 0 | 1.3 ms | 0.5-0.9 ms | 0.07-0.13 s | – |
| War in the capital (dead in its 3,380 lived-in sectors) | 7,936 | 6.5 ms | 2.9 ms | 0.41 s | 1.7 ms / 0.24 s |
| Every town falls (14,405 sectors) | 137,344 | 40 ms | 19.8 ms | 2.85 s | 11.4 ms / 1.65 s |
| The whole country, fields too (165,901 sectors) | 189,440 | 65 ms | 28.8 ms | 4.15 s | 23.8 ms / 3.4 s |

    Against the plan's estimates (0.3 ms quiet; 2.5 ms and 0.36 s a day for the capital; 27 ms flat and 8 ms staggered for 60k awake): the capital is close (the ring of districts makes it 7.9k awake, not 5k); quiet is about 3x the estimate, the fixed part of the step (begin's district passes, the modules' per-settlement work, about 300 settlements) rather than sectors. The collapse cases are bigger than the plan assumed: NationGen puts people in 166k of the 200k sectors (countryside everywhere), and the ring of whole districts round every fallen village wakes most of the map, so "every town falls" is 137k awake, not 60k; per awake sector it costs about 145 ns (estimate 450). Staggering helps less than estimated because most awake districts in a collapse are busy (the dead among the living). The 1x numbers include the street systems' once-a-second work (dispatch, squads, the active set), which fast-forward skips. (The staggered pass runs after the plain one on the same world, so its later state differs.)
  - **Left:** a district ring smaller than 8 sectors on national maps (or a per-sector ring) would cut the collapse cases most; `Spatial.build` still clears per sector what it touched (P2) and `Vehicles.secCars` (not touched here); Undead's save and `Sectors.connectivity()` at construction/load read the whole map (P7: from the coarse layer); Society's looting still picks from every building (P7); Dispatch's cordons scan every road junction per town (fine until the graph is national); the Director heatmaps in WorldView (P8).

**P4. Overlay saves (version 8 as built)** (medium risk)
- Files: new `Overlay.java`, `Region.java` (`set`, `destroyBuilding`, `rebuildNav` record edits), `SaveIO.java`.
- Verify: save tests, version-4 load test, and an assertion that the save is smaller.
- As built:
  - **`Overlay`** (`Region.overlay`, implements `ChunkCache.Overlay`) holds per page (= chunk index on a national map) a `Page`, made on the first edit: tile edits sorted by local index (`short` index, the tile now, and the tile it replaced, which is never saved); `gone`, a bitset of the chunk's own buildings brought down; `national`, the Region (national) buildings brought down that stood on the page, in the order they fell; and a `version`, raised by every change. An edit put back to the tile it replaced is dropped. A tile edited and later rubbled by its building coming down loses its edit at that moment, so applying a page in a fixed order (national rubble, chunk-building rubble, tile edits, then the page's navigation cells from its tiles by the `rebuildNav` rule) always gives the tiles as they were left. Rubble isn't stored per tile: it is drawn again on the tiles the building still holds (`bld`). Methods are synchronized (edits come from the game thread; `version`/`apply` also from `ChunkCache` callers).
  - **Recording:** `Region.set` (now a no-op when the tile doesn't change) and `Region.destroyBuilding` record; `World`'s constructor calls `r.recordEdits()` (one line), so generation writes freely. Every map-changing path already went through those two: Engineers walls, Undead smashing (rubble), `Strategic.blowBridge` (water; `ealive` stays on the graph and is saved as before), Society camps, Combat big bombs and air strikes (`destroyBuilding`), Fires collapse (`destroyBuilding`). No module file needed a change. `rebuildNav` records nothing (navigation follows from tiles) and now skips non-resident pages. `destroyBuilding` also takes an encoded chunk building id (rubble in its chunk, `bfloors` 0, the `gone` bit), and for a national building over a page that isn't resident it records the id there (`nationalOn`), so the page gets the rubble when it comes in. An edit to a resident Chunk page sets that chunk's `overlayVersion` to the new version (it already holds the edit), so `ChunkCache.get` doesn't regenerate it.
  - **Version 8** (`SaveIO.VERSION`; every save, dense or sparse, is written in it): after the header a `sparse` flag, then the v7 active set when sparse; the overlay instead of every tile (pages with anything on them: varint page gap, edits as varint index gaps plus a tile byte, national ids, `gone` words); `bfloors` (floors of Region's buildings) and `ealive` as before; sectors sparse (`popIn` against `home`, `firstZ` against -1, the rest against 0, floats as XOR of bits; each field as runs of zeros and values, varints; `SaveIO.runs/readRuns` are package-visible for modules to use), and Dispatch's `secIncident` the same way against -1; the scent field as pages (each active page in page order: a flag, and its 1,024 cells only if scent reaches it). Load regenerates the region, builds the World on it, then `Overlay.applyTo` (taking each edit's replaced tile from the fresh map) and rebuilds navigation as before. Versions 3-7 still read every tile; the overlay of such a game is worked out by `Overlay.diff` against a copy of the generated tiles taken before they are read, so it saves again as version 8 exactly.
  - **Fixtures:** `desktop/testdata/save-v6-dense.zcs` and `save-v7-sparse.zcs`, written by the code before this phase (768, seed 21, lab_leak, 400 dead painted, an air strike, a blown bridge, 30 s), join the v3 one. No v4 or v5 save exists to make a fixture from.
  - **Evidence:** existing tests (save round trips dense and sparse, autosave, damaged barricades, v3 load, replay at 768 and sparse 1024, 1 vs 4 threads dense and sparse) pass unchanged (95 of 95 green after merging P8 and P9a; the v6/v7 fixtures load with the "different rules" notice since P9a changed content.ini, and still carry on exactly). New: "save: the overlay holds every change to the map..." (1024 with barricades the dead break, a big bomb and a blown bridge: after a round trip every page's tiles and buildings, the navigation grid, the checksum, `Audit.hash`, and the overlay's own bytes are identical, it plays on identically, the raw save is smaller than the tile dump alone, and a barricade put back leaves no edit); "save: version 6 and 7 saves still load, play on, and save again smaller" (91 -> 66 KB and 90 -> 65 KB); "chunks: an edited chunk evicted, regenerated and the overlay applied comes back the same" (28,672 nation, a capital chunk: 12 barricades, an edit put back, a house's corner edited then the house destroyed, two chunk buildings and a national building destroyed; same `Chunk.checksum` after eviction; a national building destroyed while its chunks weren't in memory comes in as rubble).
  - **Sizes** (`ScaleProbe save`: lab_leak, seed 7, 2,000 dead painted at the origin, 40 s, an air strike, 20 s; KB raw / compressed):

| Map | Before, dense (v6) | After, dense (v8) | Before, sparse (v7) | After, sparse (v8) |
|---|---|---|---|---|
| 1024 | 2,073 / 216 | 693 / 180 | 1,693 / 217 | 629 / 181 |
| 2304 | 8,822 / 402 | 1,127 / 244 | 6,525 / 399 | 1,071 / 243 |
| 3072 | 15,216 / 509 | 1,285 / 253 | 10,805 / 500 | 1,224 / 251 |

  - **What's left in a save:** at 3072 (9,216 sectors) about 470 KB of the raw ~1,250 KB is modules writing dense per-sector arrays: undead 129 KB, director 93 KB, ecology 92 KB, society 48 KB, recovery 38 KB, logistics 28 KB (2,000 individuals, the rest). At 200k sectors these grow about 22 times (about 10 MB raw): P3/P7 should move them to `SaveIO.runs`.
  - **For P7:** give `Region` the national buildings (its `bx`... arrays) so `destroyBuilding(id < bCount)` works, as the chunk test does by sharing the Nation's arrays; call `cache.setOverlay(r.overlay)` and attach the chunk `get` returns (the cache must not hand out a regenerated copy of a chunk that is attached: `edited()` keeps the attached chunk's `overlayVersion` current so it doesn't). Overlay page = `ChunkStore` page = chunk index. Barricades are tile edits, so a bounded `closeBarricadedRoads` can read them from `Overlay.edits(p, ...)` instead of sampling tiles. Undead's damage map is keyed by map tile index (fits an int at 28,672; a chunk evicted with damage on it keeps the damage, which is fine as long as it is read only on active chunks). Sectors' `home` must stay the starting `popIn` (the sparse sectors depend on it). Combat's blast still reads `w.r.bres[b]` and `w.doorX[b]` directly.

**P5. NationGen coarse layer** (medium risk; new code)
- Files: new `Nation.java`, `NationGen.java`, plus `RoadGraph.java` (hash duplicate check, edge and node buckets, level-1 adjacency, two-level route).
- Tests:
  - same seed gives the same checksum;
  - capital 1.0-1.4M; cities 150-450k;
  - every settlement reachable;
  - facility counts in their bands;
  - built in under 3 s at 28,672 on desktop;
  - nation memory under 40 MB;
  - two-level route cost within 10% of plain A* on samples.

**P6. Chunk generation and cache** (medium-high risk)
- Files: new `ChunkGen.java`, `ChunkCache.java`.
- Tests:
  - bytes identical in any order or thread;
  - road seams line up across chunk borders;
  - residents per chunk sum exactly to the sector's;
  - no building on water;
  - p95 under 1.5 ms per chunk on desktop;
  - evict, regenerate and apply the overlay, and get the same result.

**P7. National maps wired into the world** (high risk; the critical path)
- Done: `Region` backed by `ChunkCache`; sectors start from the nation's residents; doors and building lists per chunk; connectivity from the coarse layer plus roads.
- Done: Fires on two tiers (counted fires per sector, building fires in active chunks) with a sparse map in a fixed order; Society looting picks a sector, then a building.
- Done: air strikes generate the chunk synchronously; init scans replaced by sector summaries; `Setup.newGame` picks the generator by map size.
- Files: `World.java`, `Region.java`, `Sectors.java` (constructor), `Fires.java`, `Society.java`, `Combat.java`, `Engineers.java`, `Strategic.java` (bridges), `Navy.java`, `Ecology.java`, `Infrastructure.java` (init), `Setup.java`, `SaveIO.java`.
- Verify: on a small national map (e.g. 8192) the national versions of the sim, save, replay and audit tests pass; Probe at 28,672 holds memory under 160 MB.
- As built:
  - **Making a game:** `Setup.region(size, preset, seed, threads)` builds `NationGen` for sizes from `Setup.NATIONAL_FROM` (4,096: `Nation.SIZES` and the 8,192 test nation) and `RegionGen` below; `Setup.newGame` and `SaveIO.load` both go through it. `Region.national(nation, cache)` makes a Region with no page resident (`allPages = false`), `sect = Chunk.SIZE`, the nation's own road and rail graphs (`Region.roads/rails` are now set by the constructor), its settlements, facilities (the same objects), states, entry points and network counts, and copies of the national buildings into Region's building arrays (ids 0..bCount-1, as chunks store them; `destroyBuilding` works on them). `Region.nation` and `Region.cache` say it is national; `World.national` is unchanged (`sect != SECT`).
  - **World over the cache:** `new World` on a region with a nation is sparse by construction (`ActiveSet.sparseDefault` is only for tests on today's maps), makes the cache if none (`World.cacheFor`: three chunks a MB of heap, at most 1,024, about 20 MB), calls `cache.setOverlay(r.overlay)`, and plugs `World.Pages` in as both `ActiveSet.source` and `Region.pager`. `fetch(p)`: `cache.get` (the overlay applied), `pin`, `store.attach` (the cache's own chunk, never a copy: `Region.edited` keeps its `overlayVersion` current, so `get` never regenerates an attached chunk), and the sector's building list. `release(p)`: `detach`, `unpin`, the list back to the national buildings alone. Resident pages are exactly the active set, so navigation (`navAt`, `lineOfSight`, `Flow`) follows them.
  - **Reads off the set:** `Region.t()` gains one null check: a page that isn't resident goes to `miss()`, which throws if `Region.strictPages` is on (the debug assertion) and otherwise reads the chunk through the pager (`cache.get`, never attached), counted in `Region.misses`. Chunks are pure and the overlay is applied, so such a read gives the same answer on any thread and whatever is cached: it costs time, never a result. `building(tx, ty)` and `chunkOf(id)` (so `bx(id)`, `bres(id)`, `doorX(id)`...) do the same; `chunkAt(p)` hands out a page's chunk either way. An edit to a page that isn't resident (`set`, a chunk building destroyed) first takes the page in with `pager.need` → `ActiveSet.touchPage` (serial code only: `World.inParallel` is set round the think and move phases, and `need` throws inside them). `World.strictParallel` (tests) turns `strictPages` on during those phases: the 1-vs-2-threads and residents tests run so, and no parallel read left the active set. `Audit` adds: on a national map the resident pages are exactly the active ones, each the cache's own pinned chunk with the overlay's version.
  - **Buildings by encoded id:** `World.doorX/doorY` keep Region's buildings only; every reader goes through `r.doorX(id)` (ArmedAI, CivAI, Sectors.spot, Combat's blast, Society). `secBuildings[s]` on a national map is the sector's national buildings, plus, while its chunk is attached, the chunk's own buildings with doors (their doors are always inside the chunk); built by counting, not 200k lists. Combat's blast reads `bres(b)`/`doorX(b)` and touches the four corners of a big blast first (air strikes and bombs take their chunks in synchronously). Doors of national buildings are worked out at construction like today's, reading tiles through the cache (this and the stations' parking spots make about 720 chunks at 28,672, about 1 s of the 2 s build).
  - **Fires, two tiers:** the six per-building arrays became a `HashMap<Integer, Fire>` looked up by key only; everything that walks fires walks the `burning` list in the order they caught (duplicates included, as before), so today's games are identical (golden test). On a national map a building fire in a chunk that isn't active, and the untended fires of sectors that aren't active, become counted fires (`cSec/cN/cBurn`, a list in first-caught order): they spread, are put out by rain or a crew from a station in reach, or burn out (a building lost, `home/400` people per fire); when the chunk becomes active they catch real buildings of the sector. `secFires` counts both, so `burning(s)`, light and attraction work. Saved after the building fires on national maps only. `heat(b)` replaces the array (AudioDirector, WorldView, tests).
  - **Society looting** (national): a lived-in sector of the town, then a shop, mall or warehouse in its chunk (read through the cache if it isn't resident).
  - **Sectors from the nation:** `popIn = home = Nation.residents`, `settlement = Nation.secSettlement`, grids from the settlements; no building scan. Test: every sector's `home` equals the nation's, and everyone counted at the start equals `totalResidents()`.
  - **Connectivity** (national): a side is open where dry coarse cells face each other across it, or a live road (`ealive`) crosses it (bridges), from the edge buckets of the box's chunks; tiles and residency are never read, so construction, loading and play agree. `connectivity(box)` does the same for walls and blown bridges, and Undead's step uses the box on national maps (the full pass stays on today's maps).
  - **Init scans → sector summaries:** Ecology's crossing costs (water, rock, forest, built shares, road share as a corridor), Navy's coastal and wet sectors (`SUM_WATER`, `SUM_DEEP`), Infrastructure's farms (`SUM_FARM`), Roles' coastal towns and the Game's land mask (`Nation.coverAt`), Setup's "countryside" start and WorldView's state labels (`coverAt`). No chunk is made for any of them.
  - **Road graph:** `RoadGraph.route()` takes long trips (over `shortTrip`, 3 km) through `route2` when levels are built (national graphs only; today's maps keep plain A*, now also `astar()`). Junctions by chunk (`nodeChunks`, lazily) and by settlement (`nodesOfCount/nodeOf`). Dispatch's cordons look only at junctions in sectors next to an infected one, ascending (the old answer's order); Roles' precinct cordon at the district's own chunks; patrol cars pick a junction of their own town. `closeBarricadedRoads` on a national map looks only at the edges bucketed in the box's chunks, samples only pages that are resident or edited (generated ground has no barricades), and the full version only at pages the overlay has edits on.
  - **Saves:** the same version 8. Load regenerates the nation, builds the World (the active set fetches its pages), reads the overlay, works out each edit's replaced tile from a freshly generated chunk (`Overlay.takeOriginals`) and swaps the pages taken in for the cache's chunks with the edits on (`World.refreshPages`); no whole-map nav rebuild and no clearing of national rubble by tiles. National: Fires writes its counted fires. Undead's save was already per individual and its damage map sparse.
  - **Squares:** Spatial and Vehicles throw if the map isn't square. `Vehicles.near` and WorldView's sector maps used `Region.SECT` (32) for the sector size: now `r.sect` (identical on today's maps).
  - **Hordes on national maps** (code default, `hordeArrivePeople`, 0 on today's maps): a horde walks through sectors with fewer than 400 people (taking some as it passes) instead of breaking up in the first field, ignores such sectors as targets, and with nobody in numbers within reach heads for the nearest town. Measured 1.5-2 km/h on the move.
  - **Facilities and forces:** the national facility list is Region's, so `Setup.forces` and `Fires` give every police station, fire station, base, airfield, port and prison its pools, and formations are stationed at the national bases (28,672, seed 7: 118 police stations with 8,380 officers; 6 formations at Fort Fair, Fort Stone, Fort Mead and the naval station).
  - **Drawing a national World:** `new WorldView(world)` on a national map uses `NationPainter` and `MapPainter(source)` with `worldSource(w)`: an attached chunk as it stands (rubble and barricades show), else the cache's copy, else asked for in the background. `MapPainter.watch(region)` makes `refresh()` drop the street pictures a map change touched. Night: window lights from the drawn buildings (`nationLights`), street lamps from the junctions of the chunks in view, from high up a glow per lit, lived-in sector, and from the whole country a glow per town its own size. Scorched roofs by id (`scorchedIds`). National buildings' floors come from the world's Region (destroyed ones vanish). Director heatmaps read `peak/deaths[director.cell(s)]`. Minimap uses the country picture.
  - **Tapping:** `Game.inspBuilding` (street zoom, from 0.22: `Game.buildingAt` reads an attached or cached chunk, never generating) shows kind, floors, town, residents and an estimate of those sheltering (`popIn × bres / home`, capped); `Game.inspDistrict` (0.03-0.22) shows "town: district kind", people, the dead, the bitten and fires of its 8x8 sectors; below 0.03 a town's sheet as before. Today's maps keep their thresholds.
  - **The hidden way in:** a challenge code with a national size (`ZC2-28672-0-7-lab_leak`, or 8,192) sets `Game.ngNational`; the menu's size button clears it, so national sizes stay off the menu. The New Game preview's nation is reused by the start. `ScaleProbe game [size] [days] [scenarios]` and `UiShot out w h density national [code]` drive it.
  - **Tests** (8,192, NationGen's smallest working size; 4,096 fails in `placeSites`): "national: a game on a nation starts from its residents, its chunks are the cache's" (sectors' homes, national buildings and doors, 60 s with the audit in strict mode, chunk buildings in active sectors' lists with doors inside, a tap opens the right building, the district sheet, strict reads throw, an edit off the set takes the page in and the overlay records it); "the same game on 1 and 2 threads" (strict); "everyone accounted for"; "a loaded game plays on exactly the same"; "a replay rebuilds the same outbreak"; "every scenario starts sensibly" (sandbox, lab_leak, airliner, prison, festival, port, random, hold_city, evacuate, retake, protect: the start on the map, the dead asked for, 20 s with the audit, the ledger at 0). The golden test passes unchanged: 102 of 102.
  - **Probe** (`ScaleProbe game 28672 5`, seed 7, 2 cores, heap in use after GC): see the numbers in the P7 report; memory 90 MB (lab_leak) and 118 MB (hold_city) at peak, the build 1.9-2.4 s, the street step 0.6-1.2 ms (lab_leak) and 4-7 ms (hold_city with 70,000 dead), fast-forward updates 0.4-3 ms and 3-13 ms.
  - **Left for P9b:** horde rules as content.ini rules (`hordeArrivePeople`; a horde that reaches an empty target sits until its keep timer runs out); one station answers most calls in a city (Dispatch should spread across the nearest few); refugees by foot and car, `evacPerHourPerExit`; the lab leak is contained within two days on the national rules (balance); `nearestNode` radii.
  - **Left for P10:** the sizes on the menu and the codes; doors of national buildings stored by NationGen (most of the chunks made at the start); WorldView's sector maps are 2 px a sector (about 10 MB each while shown at 28,672); tests and the balance band moved to national maps.

**P8. Drawing and tapping** (medium risk)
- Files: `MapPainter.java` (country and district levels, chunks from the cache, prefetch), `Camera.java` (`minZoom` and flights from the map size), `WorldView.java` (vectors, facility symbols, district labels, chunk buildings), `Game.java` (preview, building and district inspector, zoom thresholds).
- Verify: UiShot at the five zooms on 28,672; frame time on desktop; a test that a tap opens the right building.
- As built (drawing half; tapping and the Game inspector are still to do, with P7):
  - The renderer works from a `Nation` plus cached chunks through `NationPainter.Source` (`nation()`, `chunk(cx, cy)` which never generates, `want(cx, cy)` which queues background generation); `NationPainter.source(nation, cache)` wraps a `ChunkCache` (`peek` and `prefetch`). `new WorldView(source, pf)` draws a nation with no `World` (`w == null`): ground, lines, buildings, names. With a `World` and `np != null` (P7), `ground()`, `smoothLines()` and `buildings()` take the national paths too. Today's maps are untouched: `Shot` renders pixel-identical PNGs at five zooms before and after.
  - New `NationPainter.java`: the country picture (a pixel per coarse cell, or per two when `Platform.maxMemory()` (new) is under 768 MB: 1,792² desktop, 896² phone), a sector-resolution density tint, and district pictures (512 tiles) at three levels instead of one: 8, 4 and 2 tiles per pixel (64², 128², 256²; from zoom 0, 0.02, 0.045), since at 0.012 a phone screen shows about 275 districts, which 256 KB pictures can't hold in 16 MB. One LRU cache of 16 MB for all three. Every level paints the same ground: the coarse water as `ChunkGen.terrain` makes it (river corridors back to land, the same wobble noise, evaluated on a shared 4-tile lattice with each noise corner hashed once), land cover under the same jittered point with `landTile`'s tile kinds (copied) in `MapPainter.GROUND` colours, water shaded by distance from the shore as `MapPainter.waterColor`, rivers at width, highway verges, roads by kind from the per-chunk edge buckets (bridges over water), railways, site operations, facility blocks, national buildings, and each lattice block filled by a cheap hashed layout per district type (`blockTile`: plazas and towers, perimeter flats round courtyards, houses in gardens, sheds on yards, lawns...), roofs from ChunkGen's palettes darker at their edges. The country picture uses per-cover averages and a per-sector average of the same block layouts and street share, so the colours hold from country to street.
  - `MapPainter(source, pf, countryImage)`: the same 32-tile pictures at four levels, reading tiles through a 3x3 window of cached chunks (`t()` dispatches; on today's maps it is `r.t()`); a picture whose chunks aren't all cached isn't painted, the chunks are `want`ed, and the district picture shows. Lane markings use the edge buckets. `paintNs` counts painting time.
  - `WorldView.groundNation`: country picture; district pictures fade in over 0.0102-0.0138; street pictures fade in over 0.2-0.25 (chunks in view are prefetched from 0.12, nearest first); the tint fades out over 0.0108-0.0168; a level fully covered by the one above isn't drawn. The paint budget counts painting time only. Buildings from cached chunks (and the national buildings in them, via `ChunkGen.index(n).nats`) go through the existing building code, refactored into `drawBuildings` over gathered arrays; on a national map they rise out of the roofs over 0.22-0.34 (lean and shadows scaled) so nothing pops. Rivers and inter-town avenues are vectors in the country view, fading as the districts come in; highways and railways stay vectors below 0.45 as today. `nationLabels` places names and facility icons through the existing `place()` collision pass (capital and cities always; towns of 15k+ and sites from the country view; all towns from 0.0045; villages from 0.022; power stations, bases, prisons, airfields and ports always; police and hospitals from 0.025; the rest from 0.045, fire, fuel, water, telephones, food, depots and labs from 0.06).
  - `Camera`: `minZoom` was already `fitZoom() * 0.92` of the map (0.0022 on the Country map at 1080 px). On maps of 8,192 tiles and more, a flight that would cross more than the screen shows (or change zoom by more than e^2.5) is an arc: log-zoom dips so both ends fit half way, the ground moves at an even screen pace (position by the integral of 1/zoom), 0.8-3.2 s. Short hops and today's maps keep the old glide.
  - `Game`: the New Game preview is built with `NationGen` for a size in `Nation.SIZES` and painted by `NationPainter.preview` from the coarse layer only (280 ms on desktop at 768²); dead code until P10 puts the sizes on the menu.
  - Desktop tool `NationView` (outDir [w h density] [seed] [size]) drives WorldView over a Country nation: the five zooms, a smooth zoom from the whole country to a street corner, a cross-country flight, the fade bands side by side, frame times and district picture costs. New test "drawing: a real-scale map at every zoom" (pure district pictures, no chunk generated for them, street pictures from background chunks).
  - Measured (desktop, 2 cores, Java2D headless, 1080x2400 at density 2.75, NationView seed 3): district pictures, warm, 2.1 / 6.5 / 8.3 ms in the capital (64² / 128² / 256²), 0.5 / 1.5 / 6.5 ms elsewhere; country picture and tint 0.23 s at startup; New Game preview 0.22 s. Median frame, everything painted: country 67 ms, region (0.0065) 119, district (0.035) 69, town (0.11) 69, street (0.5) 116 ms; without the full-screen vignette every view draws (today's maps too; 35-40 ms in Java2D alone) 29 / 89 / 30 / 31 / 78 ms. Nearly all of it is Java2D's software scaling and compositing of screen-sized pictures (the magnified country picture and the tint at the region zoom, the buildings at street zoom); on Android the canvas does this on the GPU. A 97 km flight from a street corner: 3.2 s, rising to 0.0022, slowest frame 171 ms while painting on the way.
  - The far view as a strategy map (later): `NationPainter.relief()` bakes a light per coarse cell (hillshade from the twice-smoothed height, lit from the north-west, clamped, a touch brighter with altitude) and each sea cell's distance from land; the country picture and the district and fine pictures shade the land with it (bilinear; weaker in the finer pictures, which fade into street pictures that have none) and darken open water with distance (`seaTone`), with a light band of shallows along the shore. Towns in the country picture are no longer a sector's squares: each cell blends the built sectors round it with a noise wobble, each sector's colour deepened by its density (the old tint, now baked in, so the full-screen tint picture isn't drawn), and the district pictures carry the same density shading. The land cover is softened twice. `WorldView`: rivers taper from spring to mouth over a pale bank (points joined into strokes of 3 dp or more); roads between places hidden from the whole country, then pale with a dark edge; railways a dark line with ties from 0.005 to 0.08; highways map yellow with a dark casing, turning to asphalt by 0.05; state borders fainter and left out at sea. `townNames` (both the game's and the bare map's): from far out each place has a mark (a city a ringed dot sized by its people, the capital a dot in a ring, a town a dot, a village three), claimed before any name, and its name, sized by population, sits above, right, left or below it, never on it; the marks shrink and fade out by 0.05, and names then settle onto the places as before (today's maps keep their sizes and placement). Hordes from far: a red disc with a white rim, the count in it, a pulse and a short heading arrow. Small refugee columns aren't numbered far out. The infection heat on national maps runs from a light orange-red edge to crimson. Cloud cover (`clouds`, national maps, under 0.028): one tiling 160 px picture made when the weather changes, drifting with the wind on the game's clock. Desktop tool `FarShot` (outDir [presets] [hours] [zooms]): the far zooms on a 20,480 map, calm and mid-outbreak ("retake", with two hordes painted), with frame times.
  - Left for P7 and the tapping half: chunk overlays (rubble) in the street pictures (`peek` returns chunks as generated) and `MapPainter.refresh()` for national maps; the building and district inspector; Game zoom thresholds for national maps; night lights on national maps.

**P9. Rules and timing** (medium-high risk; balance)
- **P9a:** `Content.java` (rule lookup with `@national` overrides, km/h and km helpers), `assets/content.ini`, speed lookups in `Forces.java` and `Logistics.java`.
- **P9b:** after P7: vehicle transit in `Vehicles.java`; horde and refugee speeds and distances in `Strategic.java`; `Navy.java`; per-area rules in `Sectors.java` and `Ecology.java`.
- Verify: today's maps unchanged; Balance on national maps over 6 seeds × 3 outbreak sizes.
- As built (P9a, with the literals of the P9b files turned into rules too, so P9b is tuning and the remaining mechanics):
  - **`Content`:** a `[rules]` key written `key@national` goes to a second map; `rule(key, def, national)` returns it on a national map, else the plain key, else `def`. `rule(key, def)` is unchanged (plain). Any other `@` suffix is refused. A value may carry a unit: `"2 km/h"` → `Content.kmh` (× 4,000 / 60 = 66.7 px/s), `"20 km"` → `Content.km` (× 4,000 px), `"500 m"`. `plainRule(key)` and `nationalRuleKeys()` are for tests. `rulesHash` still hashes every line, so it changed (a save from before P9a loads with the "different game rules" notice).
  - **`World.national`** (final) is `r.sect != Region.SECT`, so a Region built with chunk-sized sectors is national without P7 setting anything; `World.rule(key, def)` is `c.rule(key, def, national)`. Every lookup below goes through `w.rule`.
  - **Rules** (plain value = the old literal, code default the same; national from section 2.8):

    | Rule | Where | Today | National |
    |---|---|---|---|
    | `hordeSpeed` | Strategic (was 11) | 11 px/s | 2 km/h (133) |
    | `hordeSense` | Strategic (was 24 sectors), px ÷ `Tile.SIZE * r.sect` | 12,288 px | 6 km |
    | `hordeMerge` | Strategic (was 200) | 200 px | 500 m |
    | `refugeeSpeed` | Strategic column (was 28) | 28 px/s | 3 km/h |
    | `refugeeCarSpeed` | not read yet (P9b splits columns) | 28 | 8 km/h |
    | `convoySpeed`, `trainSpeed` | Logistics, Forces | 35, 90 | 30, 60 km/h |
    | `planeSpeed`, `shipSpeed` | Logistics | 500, 25 | 400, 25 km/h |
    | `transitSpeed` | Vehicles (was `TRANSIT_SPEED`, kept as the default) | 1,667 | 25 km/h (1,666.7) |
    | `trainOver`, `troopTrainOver`, `airliftDistance` | Logistics, Forces, Navy | 2,500, 4,000, 7,000 px | 20, 30, 60 km |
    | `indoorDensity`, `sectorSpill` | Sectors | 10,000, 3,000 | ×4 |
    | `hordeSize`, `nestMin` | Ecology | 300, 400 | ×4 |
    | `biteFloor` (bites per 10 s) | Sectors (was `0.5f * dt / 10f`) | 0.5 | 2 |
    | `emergeDead`, `emergeFleeing`, `emergeStreet` | Sectors (were 40/12/28) | 40, 12, 28 | 160, 48, 112 |
    | `migrateRate`, `shambleRate` | Sectors (were 0.02/0.003) | 0.02, 0.003 | halved |
    | `formationSpeed` | Forces road march; default `f.t.speed` | national only | 20 km/h |
    | `formationTactical` | not read yet (no tactical move exists) | national only | 4 km/h |
    | `warshipSpeed` | Navy; default the destroyer's speed | national only | 25 km/h |
    | `airliftSpeed` | Navy; default the transport plane's speed | national only | 400 km/h |
    | `evacPerHourPerExit` | not read yet (P9b, per highway exit) | national only | 4,000 |

  - The code edits are line-local (`w.c.rule` → `w.rule`, a literal → `w.rule("…", literal)`), so P3 and P4 merge easily; float expressions keep their order (`0.5f * dt / 10f` became `rule * dt / 10f`, `d > 24` became `d > 12288f / 512`, exactly 24).
  - Still in code for P9b: the `nearestNode` search radii (Forces 700/2500, Navy airfield 5000/4000), the Strategic horde rethink scan (O(sectors), P3), and refugees split into foot and car. (The radii and the refugees: P9b, below; the rethink scan: P3.)
  - **Evidence:** `Audit.hash` identical before and after at every checkpoint of: 768 lab_leak 1,200 steps; 1024 with 3,000 dead 1,500 steps; sparse 1024 with 2,500 dead 2,400 steps (cars in transit); 1536 hold_city, evacuate and protect, 3 days of fast-forward (hordes moving and merging); 2304 retake and hold_city, 9 days of fast-forward (22 formations, airlifts, 275 supply runs). `Balance.play` on 1536 (2,000 and 20,000 dead, seeds 1-2): identical results. Test "content: national rules override only on national maps, and today's values are the old literals": for every `@national` rule the plain value equals the old literal and the national one differs; national-only rules have no plain value; unit conversions; a 768 World is not national and reads today's values.

- As built (P9b: timing and balance on national maps). Every new number is a `[rules]` value whose plain value is what today's maps did (so they stay byte for byte as they were) and whose `@national` value is tuned; the content test's table lists them all.
  - **Why today's numbers failed:** a national sector is 4x the area of today's but holds real densities: the capital's lived-in sectors have a median of 189 people (p90 1,093), where a 2304 map's capital sectors have 6,806 (p90 32,312). The "x4 per sector" values of P9a (`indoorDensity` 40,000, `sectorSpill` 12,000) made the dead bite about 85 times slower than today, so nothing spread: 50,000 dead were put down in 3 days with 880 civilian deaths, 250,000 lost 0.4% of the country in 30 days, no horde ever formed, and the lab leak was over in under two days with ~900 bitten. The numbers about people per sector now follow the people: `indoorDensity@national` 300, `sectorSpill@national` 300, `overrunRatio@national` 4.
  - **Hordes:** `hordeArrivePeople` (0; national 400) is a rule (was a code default). A horde that reaches its target and isn't stopped there (nobody in numbers) re-targets at once, skipping that sector and towns already emptied or the one it stands in (gated on `hordeArrivePeople` > 0). A big mass on the move forms a horde into fields with fewer than `hordeArrivePeople` people (today: only into empty ones), and horde splits ignore such fields too (no more "one half for the countryside, the other for the countryside"; two halves for the same town now read "both halves making for X by different ways").
  - **The dead move on:** `wanderOver` (0; national 4): where the dead outnumber the few people left that many times, the rest migrate on as from an empty street (all but `popIn x wanderOver` of them); and outside settlements, in a field with fewer people than `hordeArrivePeople`, they all do. Without it the national capital's dead sat for weeks in sectors with 10-99 people left, fed and never hungry, and a fallen state's 20,000 dead sat four to a field in 5,000 fields for the rest of the campaign.
  - **Refugees and evacuation:** columns split into foot and car (`refugeeCarShare` 0; national 0.6, at `refugeeCarSpeed` 8 km/h vs `refugeeSpeed` 3 km/h); `Column.car` is saved after the columns on national maps only. On national maps the roads out carry `evacPerHourPerExit` (4,000) per highway leaving the town's sectors (`Strategic.exits`, worked out once from the graph; at least 0.5 for a town reached by lesser roads): the 28,672 capital has 5 (20,000 an hour at average trust), the four cities 1-4, towns 0.5-2.
  - **Formations:** `formationTactical` (4 km/h) is read: a formation with the dead in its sector or the eight round it, or a horde within 1.5 sectors, moves at that pace instead of the road march. `formationRefront` (0; national 60 s): a formation holding part of a town whose four-sector radius is clear moves to the worst streets no other formation of 100 or more holds or is heading for (`Forces.openFront`); a 16 km capital can't be held from one place, and without this a 20,000 outbreak's last pocket of 1,400 was left to a 7-gun artillery battery for ten days while twelve battalions held clear streets. Moves inside its own town don't announce "contact on the road" (they are the fight, not news). `interceptWaiting` (1; national 0): the general makes no job of a horde still waiting to set off (in "protect" all six formations were sent to wait 28 km east for a horde two days from moving while the first horde's 30,000 took the capital). `maxFormations@national` 45 (22 today): the national army grows to twice the size for a big war (`soldiersPerDead` drives it; small outbreaks never reach the cap).
  - **Fights as numbers and sweeps:** `aggregateKill@national` 0.005 (0.014), `findHalf@national` 10 (300: the dead are spread over 35 times as many sectors, a few per sector). Sweeps (`Recovery`) are rules: `sweepBelow` (4,000; national 20,000), `sweepRate` (1; national 0.5) and `sweepPeakShare` (0; national 0.08: only once the dead are down to 8% of the most there ever were). Today's 4,000 total alone made the national lab leak a two-day affair (every one of its dead was under the threshold from the start).
  - **Search radii:** `World.reach(px)` = px x `reachScale` (1; national 8) for the nearest junction, station or airfield of a formation's road order (2,000 px) and troop train (700/2,500), the airlift's airfields (5,000/4,000), convoys (1,500/3,000) and homecoming columns (1,500). Street-level radii (vehicles, squads, parking) are unchanged.
  - **Scenarios:** `hiddenSpread` (1; national 8) multiplies the streets of a scenario's hidden start (the bitten who went home before anyone knew; Setup's `latent` and `hiddenBitten`). `edgeHordeRing` (0; national 30 km): a scenario's hordes ("protect"'s marching on the capital, "hold_city"'s and "evacuate"'s loose in the country) start on a ring round the capital instead of near the map's edges 50-110 km away (from where they broke up in the towns on the way and never arrived).
  - **Rules looked up per map:** `overrunRatio`, `aggregateKill`, `aggregateLoss`, `findHalf`, `roundsPerKill`, `maxFormations`, `soldiersBase`, `soldiersPerDead` now go through `w.rule` (the plain value on today's maps). `Content.setRule("key@national", v)` sets the national value (Balance and harness overrides).
  - **Balance** (`tools/balance.sh 5000,20000,50000,100000,250000 8 28672 30 2`; `Balance.setup` builds the outbreak, the CSV gains `dead_left`; normal-day life on; 8 seeds, 3 minutes):

    | Dead | Contained in 30 days | Days p10/50/90 | Lost % p50 | Civilian deaths p50 | Police / army lost p50 | Peak dead p50 |
    |---|---|---|---|---|---|---|
    | 5,000 | 8/8 | 1.6 / 2.1 / 2.8 | 0 | 1.0k | 10 / 395 | 5,132 |
    | 20,000 | 8/8 | 5.5 / 5.6 / 9.0 | 1 | 10.0k | 59 / 2,984 | 27,893 |
    | 50,000 | 8/8 | 12.5 / 14.1 / 15.1 | 5 | 45.1k | 1,402 / 11,886 | 99,988 |
    | 100,000 | 7/8 | 18.6 / 21.6 / 22.9 | 10 | 81.4k | 1,887 / 18,513 | 209,985 |
    | 250,000 | 6/8 | 23.8 / 26.1 / 30 | 15 | 127.0k | 1,985 / 20,533 | 439,165 |

    The 100,000 game still going at day 30 had 31 of the dead left, the two 250,000 ones 74 and 38,316. Contained by day 30 is a knife edge for 250,000: most games end between days 24 and 29, and the share contained moved between 3/8 and 6/8 with small changes (aggregateKill 0.0055 gave 3/8 with 50,000 at 17 days; the setting here was chosen for 50,000 as a two-week war). Medians of days, losses and peak dead rise with the size every time. None fell (a third of 4.2M people is out of reach of the capital's war; Balance's criterion is unchanged). The lab leak (fast-forward from the start, seeds 1 and 7): 12-14k bitten, 1.4-1.9k dead, over in 3-4 days; with 30 minutes at 1x first (Camp, idle, seeds 1-2) 13-15k lost, 2.1-4.9 days. Before: ~900 bitten, under two days.
  - **Campaigns** (28,672, Camp harness: 10 game minutes at 1x, then fast-forward; "good" is the president's script (general in command, alert levels, curfew, coast evacuations) or, for retake, the general in command):
    | Campaign | Seed | Good | Idle |
    |---|---|---|---|
    | hold_city (30 days, half the capital's people must live) | 1 | won: 1,170k of 1,197k alive | **won**: 596k of 1,197k (49.8% at the end, under half for less than the 6 hours that lose) |
    | | 2 | won: 1,153k of 1,180k | **won**: 753k of 1,179k (64%) |
    | evacuate (6 days, 6 in 10 of the coast inland) | 1 | won in 1.4 days (465k) | lost: 116k of 472k |
    | | 2 | won in 1.3 days (681k) | lost: 283k of 682k |
    | retake (20 days, the state's dead under 1%) | 1 | won in 11.4 days | lost: 25,417 left |
    | | 2 | won in 10.7 days | lost: 59,172 left |
    | protect (15 days) | 1 | won (0% of streets) | lost on day 3.9 |
    | | 2 | won (0% of streets) | lost on day 3.6 |

    Idle hold_city is still won: an idle player leaves the mayors' and governor's evacuations running, and the 5-exit capital evacuates at 15-20,000 an hour, so about half its people are safe elsewhere however the war goes (idle loses 500-780k people of the country; the good script 32-46k). Tried without effect: 2,500 an exit, three times the scenario's dead, its hordes from the ring. With the ring and the dead in the fields moving on, idle seed 2 had lost on day 27 in an earlier build (and seed 1 on day 22-24 before the ring); it is on the line, not far from it. Left for P10 (a national goal or start for hold_city).
  - **A 100,000 game read as a story** (seed 1000, contained on day 19): the alert climbs to mobilisation in the first minutes; the first Guard brigade and a battalion arrive by troop train 70 minutes after entering the country; the capital (5 highway exits) evacuates at about 15,000 an hour, its first refugees reaching Claydale 1 h 40 after the order (cars) and camps going up round a dozen towns over two days; the capital is down from 1.3M to 200k people by day 3 and its war is fought sector by sector for two weeks while hordes of 500-1,300 leave it for the nearest towns and are met by battalions sent after them. Fixed from the log: 140 "contact on the road at Port Ashhaven, deploying" lines (formations moving street to street in their own city: now silent, ~40 left for real road contacts), 180 fire-mission lines from a dozen batteries (one report per town on national maps), "in position" with no place (national: " 3 km north of Deer Crossing" up to 15 km), and the split hordes' "countryside, countryside". Left as they are: a mayor, police chief or general replaced most days in the capital's worst week (the leaders' system, not the map), fuel convoys from the capital overrun in its first hours, and 46 tallies of shelling killing people in their homes over 19 days (the cost of artillery in a city that still has people).
  - **Evidence:** GOLDEN_STATE unchanged (after merging normal-day life: its values); GOLDEN re-recorded (content.ini and the national-only column flag). `Audit.hash` at every street checkpoint and fast-forward day identical before and after on seven games of today's maps (768 lab_leak; 1024 with 3,000 dead; 1536 hold_city, evacuate, protect; 2304 retake; 2304 with 20,000 dead), run against the merged branch's own build and content.ini.
  - **Left:** hold_city is won when idle (above); one police station answering most calls in a city (Dispatch should spread across the nearest few); occasional slow strategic steps on national campaigns (up to 300-600 ms in hold_city and evacuate, a few dozen in a 30-day game); hordes passing through intermediate towns on long marches break up there (by design today); balance bands for national maps in the test suite (P10).

**P10. The switch** (medium risk)
- Done: new sizes in `RegionGen.SIZES` and the New Game screen, challenge codes, README and DESIGN; tests move to national sizes (balance band on the small national map); today's sizes kept as hidden test maps.
- Files: `Game.java`, `RegionGen.java`, `Tests.java`, `Balance.java`, docs.
- As built:
  - **The menu:** the size button goes round `Nation.SIZES` (State 20,480, Country 28,672 the default, Large 36,864), labelled with the width ("Country 115 km"); Large is skipped where `Platform.maxMemory()` is under 400 MB (`Game.LARGE_NEEDS`; a hold_city game on it peaks at about 176 MB of heap, and runs under -Xmx400m). `ngNational` now holds a size the menu doesn't offer, reached by a code: today's RegionGen maps (768-3,072, "Test map N") and the 8,192 test nation. Codes, the preview (it counts the countryside too, as the game does), the editor and the loading text follow `ngMapSize()`.
  - **Doors without chunks:** `NationGen.doors()` stores each national building's door (`Nation.bdoor`, a tile index) from what ChunkGen will paint round it (other national buildings, the site operations in order, the facility blocks' pavement ring and lot), the first side with the best ground as `World.doors` picks; a side only the chunk knows isn't a candidate (-1 falls back to tiles; none did). Checked against real chunks on 3 sizes x 2-3 seeds x 4 presets: every door walkable, 99.5% the same tile as before. Navy's deep-water search looks only where the coarse layer has sea. Chunks made by a new game (28,672, seed 7): 651 -> 6; new game cold 2.04 -> 1.80 s, warm about 1.0 -> 0.85 s (the world and setup 0.68 -> 0.38 s cold, about 0.3 -> 0.15 s warm; on a phone the 645 chunks were about 3 s). What is left is NationGen (0.7-1.4 s).
  - **Sector maps:** national: a window of 160 x 160 sectors round the camera at two pixels a sector while the view spans under 112 sectors, else the whole map at a pixel per 4 x 4 sectors (the strongest); about 1.6 MB instead of 13 MB a map (picture, pixels and two float buffers), rebuilt when the camera leaves the window. Today's maps as before.
  - **Town zoom:** fine pictures of 128-tile squares at a tile a pixel from zoom 0.075 (fading in over 0.075-0.094) over the district pictures, in the same 16 MB cache; street pictures from 0.16 (was 0.2), chunks prefetched from 0.128 (was 0.12, which made 316 chunks at 0.1). NationView shots at 0.05/0.1/0.15/0.2 (`6_town_*`): sharp where 0.1 and 0.15 were blurred.
  - **Palettes:** the side palette (landscape) is as wide as two columns of its longest label (never narrower than before), lower buttons and then three or four columns when the options don't fit the height, up to half the screen; long single labels take a line. Portrait already wrapped by width. UiShot `tools` at 1280x720@2, 1170x540@1.5, 2400x1080@2.75: every label whole, every option on screen (before: the sizes off the bottom).
  - **Dispatch** (national only): a police station counts as (1 + 3 x share of its officers out)^2 further away (squared distance), so the calls of a district are shared among its nearest stations. Lab leak in the capital, 10 game hours: the busiest station 24 of 138 squads -> 15 of 114; festival 17 of 79 -> 14 of 64.
  - **Strategic spikes** (sampling the main thread in slow fast-forward steps of hold_city, 28,672): (1) `Strategic.evacuation`/`homecoming` -> `RoadGraph.route2`, the same town-to-town routes planned again every second: `RoadGraph.route` keeps long routes until `version` changes (raised by `addNode`, `addEdge`, `changed()` from a blown bridge, a barricade penalty set or lifted, a load), so the answer is the same as asking again; national homecoming sets off at most six columns a second, from a start that moves with the clock. (2) `Society.holdouts` remade the holdout list (a pass over 200,000 sectors) for every sector that changed: once a pass now. Before: idle hold_city seed 1 worst 281 ms, 911 steps over 40 ms. After (10 campaign runs): worst 70-110 ms in most, 4-35 steps over 40 ms; retake idle 312 ms and protect good 191 ms remain (homecoming before the budget, and steps with a handful of samples in 300 ms: GC pauses at -Xmx2g).
  - **Life:** `Vehicles.findSlot` tried up to a hundred kerb places each against every vehicle (`freeAt`): it gathers once the vehicles within reach of any place it may try and checks only those (the same answer). Capital at 17:30, 5 min at 1x: mean step 1.37 -> 0.86-1.06 ms (0.86 without Life), steps over 12 ms 32 -> 13-15 (7 without Life).
  - **hold_city:** national rule `holdHomeMin` (code default 0.4 on national maps, 0 on today's): besides half its people alive, two in five of the capital's people must still be in it ("The capital is abandoned" after 6 hours under). Camp harness, 28,672: seed 1 idle lost on day 2.7 (418k of 1,197k still in it), good won (1,175k all in it); seed 2 idle lost on day 2.6, good won (1,161k). Evacuate (seed 1): good won in 1.5 days, idle lost; retake: good won in 7.6 days, idle lost; protect: good won, idle lost on day 3.9.
  - **Downtown and roads:** core sectors keep 80% of their minor streets (were all: a uniform 13-tile grid), dense 82%; blocks of 20 tiles or more in the centre are towers at the corners, slabs and shops between and a plaza with a ring of trees (45%). Street pictures blend each diagonal road's edge pixels between the road and the ground beside it by coverage. Where a highway meets a city's avenue: a diamond interchange (slip roads both sides) and the carriageway's shadow, drawn with the highway vectors. State borders on national maps are marching-squares lines over 1 km cells, worked out once.
  - **Tests:** "country: a capital of a million..." on the Country map (capital 1.0-1.4M, three cities of 150-450k, 60+ police stations, rail, states, bases, every facility); the balance band on the State map (3,000 / 50,000 / 200,000 dead, 2 seeds, 20 days, 27 s); "sectors belong to the town" and "a small outbreak is put down and everything stands down" on the State map. Today's maps kept as regressions (the 2304 country, the 1536 band and sectors, golden). GOLDEN's save hashes re-recorded for content.ini's hold_city text (GOLDEN_STATE, the outcomes, unchanged); OLD_NATION re-recorded for the new downtown. A clear line in the think phase (`ArmedAI.clearLine`) now treats a page that isn't resident as blocked (the strict test caught it once the downtown changed). 131 tests, about 5 minutes on two cores (304 s; 215 s for 127 before).
  - **Left:** the remaining 200-300 ms steps (GC at -Xmx2g; formation orders' first routes); a national hold_city in the test suite (a 30-day campaign takes 2-4 minutes); NationGen itself is most of a new game's time.

**The world's variety (after P10)**
- As built: curving streets outside the downtowns (`Nation.organic`, the lattice bent by a smooth field and pruned
  with a connectivity-keeping pass; chunks filled along their streets from a road distance that counts the
  neighbouring chunks' roads, so seams agree), central stations with yards the lines run through, field parcels and
  crops, farmsteads and roofs varied, curved roads, turning circles and pavements anti-aliased from the road shapes in
  the street pictures; presets Islands, Archipelago (landmasses on the sector grid: no road or rail search crosses open
  sea, ferries instead), Desert, Swamp and Frozen North (biome ground, palettes and weather); landmarks as content.ini
  data; power lines with their state in `Infrastructure`. Measured (desktop, 2 cores, a busy machine): NationGen at
  28,672 best of 2 1.45-1.63 s (1.40 s before), 35.7 MB measured (30.5 before); the road graph 138k junctions (118k
  before: the bends), long routes two-level 10 ms (3 ms before, more junctions on the way); chunks p50 0.43 ms, p95
  0.64 ms. (Smooth streets: one slow bend field, straight arterials, sampled every 4 tiles within 0.15 of a tile.) a new game (ScaleProbe game, cold) 3.4 s against 2.6 s for the same build before on the same busy machine,
  warm about 0.9 s. Every chunk test also runs on every preset (State map). OLD_NATION re-recorded.

**P10b. Simulation fixes after the switch** (as built)
- **Rules of the road** (`trafficRules`; 0 is the old driving exactly, checked with `TRAFFIC_OFF=1` against the
  previous GOLDEN_STATE): junction boxes at acute junctions, traffic officers directing their junction, touching
  footprints never holding each other up, 30/40 s give-up, no parking in another road's lane, trucks squaring up to the
  road when there's no kerb place. `ScaleProbe traffic` (capital at 9:30 / 17:30, 5 min): mean speed 42 -> 49 / 46 ->
  56 px/s, police cars stopped 47% -> 19% / 30% -> 11%, cars stopped near acute junctions 0.7% -> 2.5% / 10.2% ->
  3.1%, overlaps 0 throughout. `ScaleProbe officer`: the junction held 100%, a siren car through without stopping, 0
  city cars through in a quarantine (25-39 turned back). `ScaleProbe army`: army vehicles off the road 1.0% -> 0.4%,
  on buildings 0.3% -> 0.1%.
- **Rescues by air** on national maps when the station or depot is over 800 m off (`rescueByAir`): `ScaleProbe rescue`
  1/8 -> 8/8 streets with people carried out (40 -> 661 people).
- **Airport** (`closeAirportReported@national` 1,000, `closeAirportDelay@national` 3 h): lab leak, closed at 08:41
  with 0 flights -> 14:19 after 6.
- **Survivor's needs** (`survThirstDays@national` 1.25, `survStarve@national` 0.12): idle alive 3/3 -> 0/4, the
  competent bot (now stops to search when dry) alive 3/3.
- **Fast-forward**: `Sectors.neighbour` allocated two arrays a call (2.5 GB a short campaign); no route search
  between unjoined road pieces; supply convoys plan at most two new long trips a round; level 1 joined over streets
  (no more fallbacks to plain A*, 29 in 100 long trips before) and short street links within it (two-level routes
  1.0008 of plain A* on average, 18.5k junctions settled against 27k).
- **Balance**: `sweepFocus@national` 1500 (the sweeps come down on the last nests). 250,000 dead, 8 seeds, aggregateKill
  0.0045 / 0.005 / 0.0055: contained 3 / 5 / 6 of 8 without, 4 / 6 / 6 with.
- **Also**: drones shared one per 700 px (`droneSpacing`), aircraft on their own orbits, at most 3 forward bases a town
  (`fobPerTown`) and packed up when the war is over (`fobPackUp`), walkers never aim past the active chunks.
- **Left**: trains don't pass the capital's centre on the default map (NationGen: the nearest railway is 1.3 km from it
  and its one station 7.5 km); soldiers' spacing on arrival.

**P10c. Simulation leftovers** (as built; every change behind a national-only rule, so today's maps play exactly as before: GOLDEN_STATE unchanged)
- **Army arrivals** (`armyPark`, `holdSpacing`): a formation's trucks are staged at kerb places in a column by its yard (`Vehicles.stage`), and a soft-skinned truck that has dropped its squad drives back to that place (`Squads.riding`, and `Forces.backToPark` once a second for trucks left in the street); the squad walks rather than fetch a truck parked away. Holding soldiers stand 14 px apart in one or two ranks across the threat, a step forward or back into cover where a wall is just in front, squads sent to one spot side by side, idle squads in rings at home; stragglers catch up to their own file place. `ScaleProbe army 28672 7 15 road` / `... 50 train` (rules off -> on): empty trucks standing over 300 px from their park place 18.2% -> 1.0% / 22.0% -> 0.5%; standing soldiers with two others within 10 px 61.9% -> 30.8% / 39.4% -> 34.8% (holding squads 3-4%; the rest are squads fighting where they stopped); off the road 0.0 -> 0.4% / 0.1 -> 0.2%, on buildings 0.0 -> 0.4% / 0.1 -> 0.2% (trucks cutting corners on the way back), overlaps 0.
- **Fast-forward**: the sector update reads its rules and the hour once an update (the same numbers; `Content.rule` inside `migrate` was a top sample); long trips' level-1 search weights the distance guess by `routeWeight` 1.3 (random long pairs: 5.1 -> 3.0 ms mean, 36 -> 19 ms worst, routes 1.0004 of the best on average). `ScaleProbe campaign` now also prints the main thread's CPU time (wall time on a shared machine was up to 10x it). Worst main-thread CPU step, 10 national campaigns + retake seed 2: 31-68 ms, retake idle 1 65 ms, retake idle 2 98 ms (two steps), evacuate good 65 ms; old build retake 68 / 84 / 73 / 70 ms with 2-7 steps over 60.
- **250k stability** (`brokenWithdraw`, `sweepFocusAll`): a broken outside formation with nobody out is withdrawn to refit, freeing its place under `maxFormations` (the stalled seed had every formation broken at the cap with ammunition 0 and 82,000 dead at day 30); under `sweepFocus` the sweeps take nests and packs of any size (a lone horde of 228 kept one war going). 250,000 dead, 8 seeds, `aggregateKill` 0.0045 / 0.005 / 0.0055: contained 6 / 6 / 7 of 8 before, 8 / 8 / 7 after; median days 29.1 / 26.8 / 24.8 -> 22.3 / 21.9 / 20.6.
- **Balance** (`Balance 5000,20000,50000,100000,250000 6 28672 30 2`): contained 6/6 at every size; days p50 1.5 / 6.1 / 14.5 / 18.0 / 21.9; lost p50 0 / 1 / 6 / 9 / 15%; civilian deaths p50 1.0k / 9.4k / 45.8k / 73.6k / 120.5k; peak dead p50 5.0k / 26k / 97k / 205k / 416k.
- **Survivor** (`survRescueDist` 2 km, `survRescueAfter` 240 game minutes): at the start the radio promises a rescue helicopter at a road junction about 2 km off with few of the dead (a new safe place, `Strategic.SAFE_HELI`, safe from the time it is down). SurvivalBot (now walking long ways junction by junction along the roads, leaving a car that gets nowhere, and waiting under cover by the landing zone): 28,672, half a day, seeds 1-3: competent reached safety 3/3 (after 4.0-8.9 hours), idle 0/3 (before: 0/3 and 0/3; the nearest safe place 16-17 km off).
- **Air strikes** (`strikeCounts`): the strike jet flew at its type's 620 px a game second on national maps, 11 game hours from an air base 100 km off: it now flies at `airSpeed`, hits the counted dead in its street too, and the player sees "Jet on its way, N s" or why not. Test: called on a 28,672 map, player's and AI's, over the target in 15.6 s, 100 of 1,500 dead killed.
- **Movers in view** (`streetSpeed` 110, `streetWalk` 25): national movers (convoys and supply trains, refugee columns, formations and troop trains, aid columns, hordes) go no faster than the traffic on streets in an active chunk at 1x; the few hundred metres in view aren't made up. Formations in view at 1x: 586 -> 109 px a game second (the city's cars 89).
- **Morning gridlock:** not reproduced on this build: no junction of seven roads exists on the national graphs (most six), and `ScaleProbe traffic` at 9:30 shows 0.0% of driving cars stopped near acute junctions (old build identical; 28.8% stopped overall, the queues of the morning rush); evening 9.9% stopped. Traffic left as it was.
- **Golden:** GOLDEN_STATE unchanged (TRAFFIC_OFF and the state check pass); GOLDEN (state mixed with a hash of the save and content) re-recorded for the new content.ini rules and the merged branch.

**P10c. Map leftovers** (as built)
- **Small towns** (villages, and towns under 15,000: `NationGen.smallPlace`) are laid out whole rather than pruned:
  no ragged edge, no cul-de-sac ends, every sector edge kept (a road round every block of sectors and round the town),
  parks still whole; a fringe sector of a small town with a core gets no streets of its own (its houses face the edge
  road; one with a facility block keeps its streets).
- **Coasts**: the coarse water (ChunkGen `K`/`D`, NationPainter `kw`/`kd`) is blurred over 5 x 5 cells
  (`ChunkGen.softWater`, wet cells kept at least 0.65 and dry ones at most 0.35, so every cell's middle stays what it was)
  and read with Catmull-Rom (`ChunkGen.smooth`), the same in chunks and pictures; ChunkGen's window is 16 cells.
- **Islands** off a coast sink towards the map's edge (`islandHeight`); the Archipelago's island off the edge stays.
- **Power lines** follow a search on sectors (`powerWay`): towns 40, water about 12 a wet cell (a cable only where
  there's no way round), country-road sectors 3; smoothed, a pylon every 75 tiles.
- **Loops** see the loops laid before them (no two cross).
- **Railways**: every city's central station has a line out of each end of its yard where there's anything that way
  (a station, else a junction with the nearest line); a line to the north or south leaves by the end fewer lines use.
  Inside its own town a line keeps square to the grid (`gridLeg`: along the middle of the yard's blocks, then across the
  streets, eased corners). `crossings()`: where a railway or highway crosses a town's minor street, the street stops
  either side (unless that cut something off); a road between places meets the streets it crosses at junctions.
  `RoadGraph.removeEdges` (before `finish`) drops edges and maps landmark edges.
- **Speed**: `Sea.route` searches a box round the crossing first (the wide one only if needed) and straightens in
  linear time.

**P10c. Countryside and railways at street zoom** (as built)
- **Railways** (`MapPainter.railTracks`, national maps): drawn from the rail graph's true segments, per pixel from the
  nearest segment in the picture's chunk bucket: a ballast bed with soft shoulders, sleepers square to the line (spaced
  along a world-fixed coordinate, so they line up across pictures), two anti-aliased rails; where the line is on a road
  tile, a level crossing (a panel round the rails and white stop bars 1 m each side). `RAIL` tiles paint as grass under
  it and lose their per-tile stamps. ChunkGen marks a corridor `RAIL_VERGE` (44 px) round every line (mark bit 16):
  grass, never a lot or a building (lots are trimmed as along highways; farmsteads keep off it); a station block's
  ground may still take it. The rail buckets reach as far as the corridor.
- **Fields** (`ChunkGen.field`, now `Fields.at` with per-thread one-entry memos of each hash): bands of 288 tiles split
  in two or three at hashed heights, blocks of 70-180 tiles along each band, each block one heading, strips 22-52 deep
  cut into fields 30-100 long; all of it under a smooth world-space warp (64-tile cells, +-8 tiles), so no repeating
  wave and no boundary on a chunk or picture edge. Block edges are hedgerows with gaps for gates (`F_GATE`), field
  edges a hedge or a grass margin (so crop changes are soft in the street picture). Eight crop colours mixed at 0.42;
  furrows darker (0.82) on national maps.
- **Land cover edges**: the jitter of the cover lookup has a second octave (29-tile noise, +-9 tiles) in ChunkGen and
  NationPainter alike, so woods and fields meet along wandering lines. National street pictures drop the per-tile
  mottling term (it made tile-sized squares), and draw the trees of the tiles round a picture too (no canopy cut off
  at a picture seam).
- **Farmsteads**: rounded yards with a windbreak of trees here and there, and a gravel track (`LOT`) from the middle of
  the yard's side to the nearest road in the chunk, along one axis then the other, over open ground only.
- **Country lanes** (`NationGen.lanes`, before the railways): from a point in every 4 x 4 sector block of open country
  with no road within a sector, a lane (`STREET`, half 20 px, owner -3, level 2 only) along `gridSearch` to the nearest
  road that isn't a highway (earlier lanes included, so they form a network), around towns, woods and water, its bends
  jittered and smoothed; no centre line. OLD_NATION re-recorded for these.

**P11 (optional). Retire `RegionGen`**: move the remaining 768/1024 tests to small `NationGen` maps.

**Normal-day life (alongside P9b)**
- As built: new `Life` (a module, rule `life`) and `Commute` (rule `lifeFlow`), both off unless content.ini turns them on (it does). `Life` lives only in the camera's rectangle plus `lifeMargin` (600 px), inside the chunks the camera keeps active; its vehicles are `Vehicles.R_LIFE` and `ActiveSet.update` skips them, so they never pull the set along; every one it puts down is in an active chunk already (`Ents.spawn` touches the page for drivers and passengers). Drivers and bus passengers are entities aboard (counted by `Audit.people`), train passengers counted aboard (`Life.carried`, added to `Audit.people`); folding counts them into the sector they were going to. Police patrols and the bases' humvees are squads from the pools (`Forces.deploy`/`standDown`); the people left in the pools are drawn in the yards, not simulated. `Commute` changes sleeping sectors' `popIn` through `SectorIndex.addPop` (frozen totals and district sums follow, the paranoid check holds), once a game hour per town in a phase fixed by its id. Cost (`ScaleProbe life [size] [hour] [centre|suburb]`: the same sandbox with the rules on and off, alternating, 2 cores, 1x, a phone's view at zoom 0.5, two game hours from the hour): national capital (seed 7) from 09:30 +0.17 ms a step (0.45 -> 0.62; about 140 cars driving, 320 parked, 4 patrols, 820 on foot), from 17:30 +0.27 ms, a suburb from 09:30 +0.10 ms; 2304 today's map, centre from 09:30 +0.05 ms, a suburb from 17:30 +0.08 ms. The worst single step (a second's update with arrivals looking for kerb places) stays under about 25 ms.

## 4. Parallel work and file ownership
- **Wave 1:** P1 ∥ P3 (P3.0 first, then P3a ∥ P3b) ∥ P5. The file sets are disjoint: P1 owns `Region`, `RegionGen`, `SaveIO` and one line of `Game`; P3 owns the module files listed; P5 owns new files plus `RoadGraph`.
- **Wave 2:** P2 (after P1) ∥ P6 (after P1 and P5; new files only) ∥ the rest of P3.
- **Wave 3:** P4 (after P2) ∥ P8 (after P6) ∥ P9a. Disjoint: P4 owns `SaveIO`, `Overlay` and `Region`; P8 owns `MapPainter`, `Camera`, `WorldView` and `Game`; P9a owns `Content`, content.ini, `Forces` and `Logistics`.
- **Wave 4:** P7 alone.
- **Wave 5:** P9b ∥ the remaining tapping work in P8.
- **Wave 6:** P10.

## 5. What breaks in the tests and how each phase keeps them green
- **Region tests at 768/1024** (loops over `bCount`, checksum): unchanged through P6; national versions are added in P5 and P6.
- **"country: a capital of a million" (2304) and "sectors belong to the town" (1536):** stay on the old generator until P10, then move to `NationGen` (the 15% tolerance holds better with sectors the same size as chunks and residents worked out up front).
- **Save tests:** pass through P1-P3. In P4, version 5 replaces the full tile dump and the full flow field; the round trip is re-checked, and a version-4 fixture keeps loading.
- **Director replay and 1-vs-4 threads:** unchanged on today's maps; P2 and P7 add sparse and national variants.
- **Balance band:** protected by the `@national` overrides until P10, when the bands are tuned again on national maps. This is the main risk.
- **Perf test (20k dead at 1024):** watch it in P1 and P2.
- **New `Audit` invariants:** every free individual in an active chunk; sector counts equal the nation's residents at the start.

## 6. Main risks
1. `Region.t()` indirection on hot paths (P1). Keep a direct page reference and an inlined index in the hot path.
2. Tile reads that slip outside the active set inside parallel phases (P2, P7). The `Audit` invariant plus a debug assertion in `Region` catch these.
3. Rebalancing (P9, P10).
4. Visible frame hitches when the camera jumps to unseen streets and up to about 60 chunks are generated at 5 ms each on a phone. Mitigations: district pictures stand in while the background thread prefetches around the camera and vehicles' routes.
5. Large country on low-memory phones: slim the per-sector arrays to 80 B or less, or offer the Large map only on desktop.

### Critical files for implementation
- /home/user/Zombie-City-Sandbox-2/src/core/com/instantaxtion/zcs2/Region.java
- /home/user/Zombie-City-Sandbox-2/src/core/com/instantaxtion/zcs2/RegionGen.java (and the new NationGen.java and ChunkGen.java beside it)
- /home/user/Zombie-City-Sandbox-2/src/core/com/instantaxtion/zcs2/Sectors.java
- /home/user/Zombie-City-Sandbox-2/src/core/com/instantaxtion/zcs2/RoadGraph.java
- /home/user/Zombie-City-Sandbox-2/src/core/com/instantaxtion/zcs2/SaveIO.java
