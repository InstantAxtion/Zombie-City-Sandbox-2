# Map data: real places

The game's real places (Custom game, Map type: "Real place: ...") are made from
[OpenStreetMap](https://www.openstreetmap.org) data.

**Map data © OpenStreetMap contributors**, available under the
[Open Database License (ODbL) 1.0](https://opendatacommons.org/licenses/odbl/1-0/).
See <https://www.openstreetmap.org/copyright>.

The game shows the credit wherever a real place's map is shown: on the New game screen when one is picked, under
the minimap (or in the map's corner when zoomed out) while playing, and in How to play, About.

## The bundled towns

`assets/maps/*.zcm` are produced works (ODbL section 4.5) derived from the OpenStreetMap database, fetched from the
OSM API (`api.openstreetmap.org/api/0.6/map` and `relation/ID/full`) on 2026-11-30 and converted with
`desktop/src/com/instantaxtion/zcs2/OsmImport.java`:

| File | Place | Box (lon/lat, about) | Side |
|---|---|---|---|
| `whitby.zcm` | Whitby, North Yorkshire, England | -0.6545,54.4623 to -0.5795,54.5057 | 4.9 km |
| `kinsale.zcm` | Kinsale, County Cork, Ireland | -8.5550,51.6879 to -8.4950,51.7241 | 4.1 km |
| `lindau.zcm` | Lindau (Bodensee), Bavaria, Germany | 9.666,47.538 to 9.714,47.570 | 3.8 km |

The conversion keeps roads by class, building footprints (as the game's rectangles) and what they are, water,
coast, rivers, parks, forests, farmland, railways, bridges and place names; it drops everything else and simplifies
shapes to the game's 4 m tiles. A converted map is a database derived from OSM, so it stays under the ODbL: anyone
may share and change it under the same licence with the same credit. The conversion method is this repository's
`OsmImport` (the source of the "derivative database" as the ODbL asks).

## Making your own

```
./test.sh none                      # compiles everything into build/test (runs no test)
java -cp build/test com.instantaxtion.zcs2.OsmImport --name "My Town" mytown.zcm extract.osm [more.osm ...]
```

* Input: `.osm` XML (or `.osm.gz`) from the OSM API, Overpass (`out meta;` with `>;` for way nodes) or osmium/
  osmconvert. Several files are merged (tiles of one area, and whole relations fetched separately: the tool names the
  water and forest multipolygons it found incomplete). `.pbf` is not read: convert it with
  `osmium cat in.pbf -o out.osm` first.
* The map is the square round the data's bounds (or `--bbox minlon,minlat,maxlon,maxlat`), at most 16 km a side
  (`--max-km`), at the game's scale of 4 m a tile. A town of a few km makes a file of 50-200 KB.
* Copy the `.zcm` to the phone and use Settings, Real places, Import map file. The game keeps a copy among its own
  files (named by the file's hash), offline.

If you share a map you made, keep the credit "© OpenStreetMap contributors" with it.

## Saves, replays and challenge codes

A game on a real place is recorded as (side, preset 9000, the map file's 64-bit FNV-1a hash): the hash stands where a
generated map's seed would, so saves, replays, replay snapshots and challenge codes keep their formats (SaveIO's
version is unchanged) and find the map again by its hash among the maps on the phone: the bundled ones, and the
imported ones, which the game copies into its own files as `map_<hash>.zcm` on import. A save holds no copy of the
map: autosaves and the replay's in-memory snapshots are save bytes, and 100-200 KB of map in each would cost more
than it saves, while the copy kept on import can't go missing the way a path to a file in Downloads can. A save on
a map the phone doesn't have (deleted app data, a save moved to another phone) says which map it needs instead of
loading the wrong one; the same file imported again has the same hash and the save loads.
