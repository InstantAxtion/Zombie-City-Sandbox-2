# Map data: real places

The game's real towns are made from [OpenStreetMap](https://www.openstreetmap.org) data.

**Map data © OpenStreetMap contributors**, available under the
[Open Database License (ODbL) 1.0](https://opendatacommons.org/licenses/odbl/1-0/).
See <https://www.openstreetmap.org/copyright>.

The game shows the credit wherever a real town's map is shown: on the mission and quick game screens when one is
picked, in the corner of the map while planning and playing, and in Help, Credits.

## The bundled towns

`assets/maps/*.zcm` are produced works (ODbL section 4.5) derived from the OpenStreetMap database, fetched from the
OSM API (`api.openstreetmap.org/api/0.6/map` and `relation/ID/full`) on 2026-11-30 and converted with
`src/core/com/instantaxtion/zcs2/v2/OsmImport.java` (in the game itself since 3.0: the phone uses it to convert places fetched from the Overpass API, see `Places.java`):

| File | Place | Box (lon/lat, about) | Side |
|---|---|---|---|
| `mystic.zcm` | Mystic, Connecticut, USA | -71.988,41.338 to -71.945,41.370 | 3.8 km |
| `kinsale.zcm` | Kinsale, County Cork, Ireland | -8.5550,51.6879 to -8.4950,51.7241 | 4.1 km |
| `lindau.zcm` | Lindau (Bodensee), Bavaria, Germany | 9.666,47.538 to 9.714,47.570 | 3.8 km |

The conversion keeps roads by class, building footprints and what they are, water, coast, rivers, parks, forests,
farmland, railways, bridges and place names; it drops everything else and simplifies shapes to 4 m. A converted map
is a database derived from OSM, so it stays under the ODbL: anyone may share and change it under the same license
with the same credit. The conversion method is this repository's `OsmImport` (the source of the "derivative
database" as the ODbL asks).

## Making your own

```
./test.sh none                      # compiles everything into build/test (runs no test)
java -cp build/test com.instantaxtion.zcs2.v2.OsmImport --name "My Town" mytown.zcm extract.osm [more.osm ...]
```

* Input: `.osm` XML (or `.osm.gz`) from the OSM API, Overpass (`out meta;` with `>;` for way nodes) or osmium/
  osmconvert. Several files are merged (tiles of one area, and whole relations fetched separately: the tool names the
  water and forest multipolygons it found incomplete). `.pbf` is not read: convert it with
  `osmium cat in.pbf -o out.osm` first.
* The map is the square round the data's bounds (or `--bbox minlon,minlat,maxlon,maxlat`), at most 16 km a side
  (`--max-km`). A town of a few km makes a file of 50-200 KB. The game plays a square of at most 3.8 km of it.
* To bundle it, put it in `assets/maps` and list it in `assets/maps/index.txt`.

If you share a map you made, keep the credit "© OpenStreetMap contributors" with it.

## The United Kingdom outline

Places in the United Kingdom can't be fetched. `src/core/.../UkOutline.java` is the outline the game checks a box
against: made by `tools/uk-outline.py` from OpenStreetMap boundary relations (© OpenStreetMap contributors, ODbL,
fetched through polygons.openstreetmap.fr on 2026-12-01): the United Kingdom (62149, with its territorial sea), the
Isle of Man, Jersey, Guernsey, Gibraltar, the overseas territories and the Sovereign Base Areas, grown about 400 m at
sea and simplified, cut back to the exact line where it meets Ireland, Spain or Cyprus (simplified there to about
10 m). The script also writes `desktop/testdata/uk-border-grid.txt`, test points answered from the exact boundaries.

## Saves

A save names its town by the map file's 64-bit FNV-1a hash (or, for a generated town, by its seed). A save holds no
copy of the map; a save on a map the phone doesn't have says so instead of loading the wrong one.
