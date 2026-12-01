#!/usr/bin/env python3
"""Makes src/core/.../UkOutline.java (the "no British towns" outline) and desktop/testdata/uk-border-grid.txt.

Not part of the build: run it by hand (needs shapely) when the outline should change.

    mkdir -p build/geo && cd build/geo
    for id in 62149 62269 367988 270009 1278736 2185374 1983628 1993208 2185366 547479 285454 2177161 537257 \
              1964272 2185375 1993867 3263728 62273 1311341 307787; do
        curl -s -o $id.wkt "https://polygons.openstreetmap.fr/get_wkt.py?id=$id&params=0"; done
    python3 ../../tools/uk-outline.py build/geo

The source is OpenStreetMap's boundary relations (© OpenStreetMap contributors, ODbL): the United Kingdom (with its
territorial sea), the Isle of Man, Jersey (with the Ecrehous and the Minquiers), Guernsey (with Alderney and Sark),
Gibraltar, the overseas territories and the Sovereign Base Areas on Cyprus. The outline is the union of those, grown by
a small buffer and simplified, then cut back to the exact border wherever it meets a neighbour's land or waters
(Ireland, Spain, Cyprus), and simplified there only to about 10 m, so towns on the far side of a border (Lifford,
Pettigo, Blacklion, La Linea) are open and towns on the near side (Rosslea, Strabane, Belcoo) aren't.
"""
import os
import random
import sys

import shapely
import shapely.wkt
from shapely.geometry import Point, Polygon, MultiPolygon
from shapely.ops import unary_union

HOME = ["62149", "62269", "367988", "270009", "1278736", "3263728"]  # UK, IM, JE, GG, GI, Akrotiri & Dhekelia
FAR = ["2185374", "1983628", "1993208", "2185366", "547479", "285454", "2177161", "537257", "1964272", "2185375",
       "1993867"]  # the remote overseas territories (all at sea, far from anyone's land)
NEIGHBOURS = ["62273", "1311341", "307787"]  # Ireland, Spain, Cyprus
BUFFER, TOL, BORDER_TOL = 0.004, 0.0015, 0.0001
FAR_BUFFER, FAR_TOL = 0.02, 0.01

root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
geo = sys.argv[1] if len(sys.argv) > 1 else "build/geo"


def load(i):
    return shapely.wkt.loads(open(os.path.join(geo, i + ".wkt")).read().split(";", 1)[1])


def polys(g):
    if g.is_empty:
        return []
    if isinstance(g, Polygon):
        return [g]
    out = []
    for p in g.geoms:
        out += polys(p)
    return out


home = unary_union([load(i) for i in HOME])
far = unary_union([load(i) for i in FAR])
truth = unary_union([home, far])
foreign = unary_union([load(i) for i in NEIGHBOURS]).difference(truth)

near = home.buffer(BUFFER, 4).simplify(TOL)
remote = far.buffer(FAR_BUFFER, 2).simplify(FAR_TOL)
cover = unary_union([near, remote]).difference(foreign).simplify(BORDER_TOL)
missed = truth.difference(cover).area
print("missed area (deg^2):", missed)
for g in polys(truth.difference(cover)):
    if g.area > 2e-6:
        print("  missed piece", g.area, g.bounds)

parts = [p for p in polys(cover) if p.area > 1e-7]
n = sum(len(p.exterior.coords) - 1 + sum(len(r.coords) - 1 for r in p.interiors) for p in parts)
print(len(parts), "polygons,", n, "points")


def enc(v):
    # Google's polyline encoding of one signed value
    v = ~(v << 1) if v < 0 else v << 1
    s = ""
    while v >= 0x20:
        s += chr((0x20 | (v & 0x1F)) + 63)
        v >>= 5
    return s + chr(v + 63)


def ring_str(coords):
    coords = list(coords)[:-1]
    s, px, py = "", 0, 0
    for x, y in coords:
        ix, iy = int(round(x * 1e5)), int(round(y * 1e5))
        s += enc(ix - px) + enc(iy - py)
        px, py = ix, iy
    return s


# one string per polygon: rings separated by spaces (the first is the outline, then any holes)
strings = []
for p in parts:
    rings = [p.exterior] + list(p.interiors)
    strings.append(" ".join(ring_str(r.coords) for r in rings))
chunks, cur = [], []
size = 0
for s in strings:
    if size + len(s) > 50000 and cur:
        chunks.append(cur)
        cur, size = [], 0
    cur.append(s)
    size += len(s) + 1
if cur:
    chunks.append(cur)


def jstr(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"').replace("\n", "\\n") + '"'


java = os.path.join(root, "src/core/com/instantaxtion/zcs2/v2/UkOutline.java")
with open(java, "w") as f:
    f.write("package com.instantaxtion.zcs2.v2;\n\n")
    f.write("/**\n * The United Kingdom and its territories (for the \"no British towns\" rule): %d polygons, %d points, made by\n"
            " * tools/uk-outline.py from OpenStreetMap boundary relations (© OpenStreetMap contributors, ODbL). Each string is\n"
            " * one polygon, its rings (outline, then holes) separated by spaces, each ring in Google's polyline encoding\n"
            " * (longitude, latitude in 1e-5 degrees). Generated: don't edit.\n */\n" % (len(parts), n))
    f.write("final class UkOutline {\n    private UkOutline() {\n    }\n\n")
    f.write("    static String[] parts() {\n        java.util.List<String> l = new java.util.ArrayList<String>();\n")
    for k in range(len(chunks)):
        f.write("        add(l, P%d);\n" % k)
    f.write("        return l.toArray(new String[0]);\n    }\n\n")
    f.write("    private static void add(java.util.List<String> l, String s) {\n"
            "        for (String p : s.split(\"\\n\")) if (p.length() > 0) l.add(p);\n    }\n")
    for k, c in enumerate(chunks):
        f.write("\n    private static final String P%d = %s;\n" % (k, jstr("\n".join(c))))
    f.write("}\n")
print("wrote", java)

# test points: near the borders and coasts, with the answer from the exact boundaries (kept only when clearly on one
# side: inside the UK, or inside a neighbour more than 60 m from the UK, or out at sea well past the buffer)
random.seed(7)
areas = {"ni-border": (-8.25, 53.95, -5.9, 55.25), "gibraltar": (-5.42, 36.10, -5.30, 36.20),
         "jersey": (-2.40, 48.85, -1.75, 49.40), "guernsey": (-2.80, 49.35, -2.05, 49.80),
         "man": (-4.95, 53.95, -4.25, 54.45), "cyprus-bases": (32.70, 34.50, 34.00, 35.15)}
ni_border = load("62149").boundary.intersection(load("62273").buffer(0.0005))
lines = []
for name, (x0, y0, x1, y1) in areas.items():
    got = 0
    tries = 0
    while got < 300 and tries < 200000:
        tries += 1
        x, y = random.uniform(x0, x1), random.uniform(y0, y1)
        if name == "ni-border" and ni_border.distance(Point(x, y)) > 0.04:
            continue
        p = Point(x, y)
        d = truth.boundary.distance(p)
        if truth.contains(p) and d > 0.0006:
            want = 1
        elif not truth.contains(p) and foreign.contains(p) and d > 0.0006:
            want = 0
        elif not truth.contains(p) and d > BUFFER + TOL + 0.002:
            want = 0
        else:
            continue
        lines.append("%s %.5f %.5f %d" % (name, y, x, want))
        got += 1
grid = os.path.join(root, "desktop/testdata/uk-border-grid.txt")
with open(grid, "w") as f:
    f.write("# made by tools/uk-outline.py: area, lat, lon, 1 if in the UK (blocked) else 0\n")
    f.write("\n".join(lines) + "\n")
print("wrote", grid, len(lines))
