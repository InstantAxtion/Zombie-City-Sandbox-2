# Changelog

Every release of Zombie City Sandbox 2, newest first. The version lives in one place, `Texts.VERSION` in
`src/core/com/instantaxtion/zcs2/Texts.java`; `build.sh` makes the Android `versionName` from it and the
`versionCode` as major × 100 + minor × 10 + patch (1.4 is 140). The in-game "What's new" screen (`Texts.NOTES`)
says the same things in the game's own words; the dates are those of the commits that set each version.

## 1.4 (2026-11-27, packaged for release 2026-11-29)

The country at its real size, your tools, and why things happened.

**The country**
- Real-scale national maps are the default: State (82 km, about 3 million people), Country (115 km, over 4
  million) and Large country (147 km, over 5 million, offered where the phone has 400 MB of heap). A capital of
  about 1.2 million in 16-19 km of streets, cities of 150-450 thousand, towns and villages; every street, block and
  building is made as the camera or the simulation comes close (chunks generated on demand and cached).
- Countries of their own: Islands and Archipelago (bridges and ferries that carry refugees and the infection),
  Desert, Swamp and Frozen North with their own ground, colours and weather.
- Curving suburbs, crescents and cul-de-sacs, old towns with crooked streets, ragged town edges, fields of their
  own shapes and crops; natural streets with gentle arcs, square junctions, straight arterials and even widths.
- Central stations with yards that every city's trains run through; named landmarks (the Capitol, twin towers,
  cathedrals, stadiums, universities, a general hospital, malls, a port, the longest bridge), tappable, some of them
  outbreak origins; power lines from each station to the towns it feeds, brought down by storms and blasts and
  mended by engineers.
- Real distances and speeds for hordes, refugees, convoys, trains, ships and planes; police answer from the
  nearest of a city's many stations; holding the capital means keeping its people in it.
- One camera from a street corner to 147 km: country, district, town and street pictures, anti-aliased roads,
  interchanges, downtowns of towers and plazas.

**Playing**
- Learn to play: a guided first game on a small country of its own, and one-line tips the first time each tool is
  picked.
- Survival as one person: hiding and barricades, scavenging by kind of building, hunger, thirst, fatigue and breath,
  melee, weapons with their own rounds, tap to aim, cars on limited fuel, up to three companions, the way to safety.
- Player tools: Build (barricades, walls, sandbags, razor wire, machine-gun nests, ammunition, medical kits, command
  posts; for God roads, houses, clearing, people and civil vehicles), Clear, richer orders (stances, routes, fall
  back, cordons, clear an area, escort, mount up; formation orders), vehicle orders and driving, possession, a
  rules sheet, palettes built from the game's content.
- Air and emergency services: air assaults and lift-outs by helicopter, ambulances and paramedics, fire crews on
  foot, coast guard boats, aid convoys, police checkpoints, escorted corridors, rescues by bus, engineers building
  walls and forward bases, martial-law seizures, strains that change the fighting, civilian flights.
- Legibility: a numbers panel, callouts on the map, each fighter's last ten seconds and why they fell, why a town
  fell, an after-action report that tells the story, fast-forward that slows for big events.
- Replays you can scrub, camera keyframes and paths, a director's cut; clips exported as PNG frames and an
  animated GIF (made smaller: changed rectangles, transparency, lossy LZW), shared or saved to Pictures.
- The editor's tabs (outbreak points, squads and defences, rules, strains, goals and triggers); names, buildings,
  presets, origins and outside help moved into content.ini; import and share a content.ini from Settings.
- A UI pass: scrolling palette strips, people as tokens at mid zoom, a key with who's who, landscape pause and side
  palettes, labels and notices that keep clear of each other.

**Release packaging**
- A new launcher icon (a zombie's hand rising before a dark city under a red moon) at every density, an adaptive
  icon with a themed (monochrome) layer from Android 8 and 13, and a round icon.
- A dark launch screen and theme: no white flash at start, black bars, Material dark dialogs; the game kept clear of
  camera cutouts now that Android 15 and newer draw every app edge to edge.
- Targets Android 16 (API 36), still installs from Android 5.0 (API 21); compiled against API 34 when the platform
  jar is fetched (`tools/fetch-platform.sh`), else API 23. Back is handled through Android 13's back callback as
  well as the old back button.
- Signed with a release key kept outside the repository (`tools/make-release-key.sh`); the debug key remains for
  test builds and CI.
- On devices: "Continue your game?" after the app was closed or killed with a game open; crash reports kept on the
  phone and offered for sharing next time (nothing is sent); memory given back when Android asks (street chunks and
  painted pictures dropped); a full phone no longer leaves half a save, and says so; phones with under 240 MB of
  heap start on the State map; a frame-time watchdog lowers effects, then 3D buildings and people in detail, when
  frames stay slow (Settings: Auto detail); screenshots shared without any storage permission; backup rules for the
  saves and settings.
- The game no longer stalls for up to half a second behind the sound mixer (seen on the first emulator run): the
  mixer takes requests through a queue the audio thread applies between buffers. The loading screen says which stage
  a new game's build is at and for how long, with a Cancel button.
- Store assets in `store/`: the feature graphic, the 512 px icon, phone screenshots, the descriptions and the
  privacy statement.

## 1.3 (2026-11-26)

A country that makes sense, and a look that reads.
- Wars at the scale of a country: small outbreaks put down in a day, big ones wars of weeks; bites, turning and
  fights by the numbers paced over hours; ammunition from depots and escorted convoys.
- Things come down again: alerts lowered, curfews, shelter orders, evacuations and quarantines lifted, outside units
  sent home, people back in their towns.
- Officials act on a reported picture that lags the truth; trust follows the response.
- Evacuations at the roads' pace, to towns with room; facilities fall and are retaken.
- The general plans for towns, hordes and nests; hand the army to the general or take formations back.
- Fair campaign judging with progress under the top bar; the report says where people were lost; the news says
  things once.
- A new look: muted ground, marked streets, buildings with roofs and shadows, trees, nights with lit windows, smoke,
  rain, fog, snow and lightning; everything sized for the phone; labels that don't collide.
- A compact top bar, tools with icons, a sideways layout, aimed and confirmed strikes, arrows to fights out of view.
- Sturdier on phones: errors no longer close the game (it saves and offers the menu), damaged saves set aside,
  cancellable loads, the renderer setting honoured, saves every three minutes in the background.
- Cars wait their turn at junctions and park in places of their own; 1.2 saves and result codes still load.
- Synthesised sound and a layered score, captions, mono sound, a colour-blind palette.

## 1.2 (2026-11-26)

Together.
- Pass-and-play: up to four players share a game, each in a role.
- Friends' results: share your result on a challenge as a code and compare.
- Ships into the port and cargo planes on a schedule; freight trains between cities.
- Troop trains for formations on long journeys.
- Barricades close roads to vehicles, which go round.
- Survivor settlements farm, trade food for ammunition by caravan and defend themselves.

## 1.1 (2026-11-26)

Play at any level.
- Eight roles: God, President, Military commander, Incident commander, Precinct commander, Squad leader, Police
  officer and Survivor, each with its own powers.
- Country-scale campaigns: hold the capital for 30 days, evacuate the coast, retake a state, protect the capital.
- New starts: a ship in the port, somewhere random.
- Director mode: replays of whole outbreaks, a timelapse, heatmaps.
- Challenge codes and your best for each; a scenario editor; your own content.ini.
- Map layers: infection, utilities, supplies, trust and fear, forces and fronts, deaths, peak infection.

## 1.0 (2026-11-26)

The sequel, built from the ground up: a country of about two million people (cities, towns, villages, farms,
rivers, a coast, interstates, railways and bridges) simulated by the sector and in person where it matters;
formations, hordes, refugees, power, fuel, the government and the news; weather and seasons; fast-forward to weeks.
