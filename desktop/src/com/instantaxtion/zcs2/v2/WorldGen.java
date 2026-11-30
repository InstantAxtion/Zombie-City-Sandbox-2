package com.instantaxtion.zcs2.v2;

import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Makes the world map's land outline (assets/world/land.bin) from Natural Earth's 1:110m land polygons (public
 * domain; "Made with Natural Earth"), simplified (Douglas-Peucker) and with the smallest islands left out, so the
 * game carries a few kilobytes and needs no network.
 *   java -cp build/test com.instantaxtion.zcs2.v2.WorldGen ne_110m_land.geojson assets/world/land.bin [tolerance-degrees]
 * The GeoJSON is from naturalearthdata.com (or github.com/nvkelso/natural-earth-vector, geojson/ne_110m_land.geojson).
 *
 * The file: "ZCWL", a version (1), the ring count, then each ring: its point count and its points as pairs of shorts,
 * longitude and latitude in hundredths of a degree.
 */
public final class WorldGen {
    public static void main(String[] a) throws Exception {
        String json = new String(java.nio.file.Files.readAllBytes(new File(a[0]).toPath()), "UTF-8");
        double tol = a.length > 2 ? Double.parseDouble(a[2]) : 0.3;
        List<double[]> rings = new ArrayList<double[]>();
        // every "coordinates" array: a Polygon's rings, or a MultiPolygon's polygons' rings
        int at = 0;
        while ((at = json.indexOf("\"coordinates\"", at)) >= 0) {
            int p = json.indexOf('[', at);
            Object[] parsed = new Object[1];
            at = parse(json, p, parsed);
            collect(parsed[0], rings);
        }
        int in = 0, kept = 0, points = 0;
        DataOutputStream o = new DataOutputStream(new java.io.BufferedOutputStream(new FileOutputStream(a[1])));
        List<short[]> out = new ArrayList<short[]>();
        for (double[] r : rings) {
            in += r.length / 2;
            double x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9;
            for (int k = 0; k < r.length; k += 2) {
                x0 = Math.min(x0, r[k]);
                x1 = Math.max(x1, r[k]);
                y0 = Math.min(y0, r[k + 1]);
                y1 = Math.max(y1, r[k + 1]);
            }
            if ((x1 - x0) * (y1 - y0) < 2.5) continue; // the smallest islands
            boolean[] keep = new boolean[r.length / 2];
            keep[0] = keep[keep.length - 1] = true;
            dp(r, 0, keep.length - 1, tol, keep);
            int n = 0;
            for (boolean b : keep) if (b) n++;
            if (n < 4) continue;
            short[] s = new short[n * 2];
            int j = 0;
            for (int k = 0; k < keep.length; k++)
                if (keep[k]) {
                    s[j++] = (short) Math.round(r[k * 2] * 100);
                    s[j++] = (short) Math.round(r[k * 2 + 1] * 100);
                }
            out.add(s);
            kept++;
            points += n;
        }
        o.writeBytes("ZCWL");
        o.writeInt(1);
        o.writeInt(out.size());
        for (short[] s : out) {
            o.writeShort(s.length / 2);
            for (short v : s) o.writeShort(v);
        }
        o.close();
        System.out.println(rings.size() + " rings, " + in + " points in; " + kept + " rings, " + points + " points out ("
                + new File(a[1]).length() + " bytes)");
    }

    @SuppressWarnings("unchecked")
    private static void collect(Object o, List<double[]> rings) {
        List<Object> l = (List<Object>) o;
        if (l.isEmpty()) return;
        Object first = l.get(0);
        if (first instanceof List && ((List<Object>) first).size() > 0 && ((List<Object>) first).get(0) instanceof Double) {
            // a ring: a list of [lon, lat]
            double[] r = new double[l.size() * 2];
            for (int k = 0; k < l.size(); k++) {
                List<Object> pt = (List<Object>) l.get(k);
                r[k * 2] = (Double) pt.get(0);
                r[k * 2 + 1] = (Double) pt.get(1);
            }
            rings.add(r);
        } else for (Object c : l) collect(c, rings);
    }

    /** A minimal JSON array-of-numbers parser: returns the index after the array. */
    private static int parse(String s, int i, Object[] out) {
        while (Character.isWhitespace(s.charAt(i))) i++;
        if (s.charAt(i) == '[') {
            List<Object> l = new ArrayList<Object>();
            i++;
            while (true) {
                while (Character.isWhitespace(s.charAt(i)) || s.charAt(i) == ',') i++;
                if (s.charAt(i) == ']') {
                    out[0] = l;
                    return i + 1;
                }
                Object[] v = new Object[1];
                i = parse(s, i, v);
                l.add(v[0]);
            }
        }
        int j = i;
        while ("-+.0123456789eE".indexOf(s.charAt(j)) >= 0) j++;
        out[0] = Double.parseDouble(s.substring(i, j));
        return j;
    }

    private static void dp(double[] r, int a, int b, double tol, boolean[] keep) {
        if (b <= a + 1) return;
        double ax = r[a * 2], ay = r[a * 2 + 1], bx = r[b * 2], by = r[b * 2 + 1];
        double dx = bx - ax, dy = by - ay, l2 = dx * dx + dy * dy;
        int best = -1;
        double bd = -1;
        for (int k = a + 1; k < b; k++) {
            double px = r[k * 2] - ax, py = r[k * 2 + 1] - ay;
            double t = l2 == 0 ? 0 : Math.max(0, Math.min(1, (px * dx + py * dy) / l2));
            double qx = px - dx * t, qy = py - dy * t, d = qx * qx + qy * qy;
            if (d > bd) {
                bd = d;
                best = k;
            }
        }
        if (bd > tol * tol) {
            keep[best] = true;
            dp(r, a, best, tol, keep);
            dp(r, best, b, tol, keep);
        }
    }
}
