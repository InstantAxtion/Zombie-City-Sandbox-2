package com.instantaxtion.zcs2;

/**
 * The saves list: games saved by name (each with a small picture of the country and a line saying how it stood),
 * and the last few autosaves, kept by turning them over (autosave, autosave2, autosave3). A save is "id.sav" with its
 * picture in "id.thumb" and its name, line and time in the preferences ("sname.", "info.", "stime." + id). The
 * slots of older versions (slot1-3) are named saves like any other.
 */
final class Saves {
    static final int AUTOSAVES = 3;
    /** The picture's side in pixels. */
    static final int THUMB = 96;

    private Saves() {
    }

    static String autoId(int k) {
        return k == 0 ? "autosave" : "autosave" + (k + 1);
    }

    static boolean isAuto(String id) {
        return id.startsWith("autosave");
    }

    /** The named saves, newest first. */
    static java.util.List<String> named(final Platform pf) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        for (String f : pf.list()) {
            if (!f.endsWith(".sav")) continue;
            String id = f.substring(0, f.length() - 4);
            if (isAuto(id) || id.length() == 0) continue;
            out.add(id);
        }
        java.util.Collections.sort(out, new java.util.Comparator<String>() {
            public int compare(String a, String b) {
                long ta = time(pf, a), tb = time(pf, b);
                return ta != tb ? (tb > ta ? 1 : -1) : a.compareTo(b);
            }
        });
        return out;
    }

    /** The autosaves there are, newest first. */
    static java.util.List<String> autos(Platform pf) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        for (int k = 0; k < AUTOSAVES; k++) if (pf.exists(autoId(k) + ".sav")) out.add(autoId(k));
        return out;
    }

    static long time(Platform pf, String id) {
        try {
            return Long.parseLong(pf.pref("stime." + id, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** What the player called it (or a name of its own). */
    static String name(Platform pf, String id) {
        String n = pf.pref("sname." + id, "");
        if (n.length() > 0) return n;
        if (id.equals("autosave")) return "Autosave (latest)";
        if (isAuto(id)) return "Autosave " + id.substring(8);
        if (id.startsWith("slot")) return "Slot " + id.substring(4);
        return "Saved game";
    }

    /** A new save's id: save1, save2... the first not taken. */
    static String newId(Platform pf) {
        for (int k = 1; ; k++) if (!pf.exists("save" + k + ".sav")) return "save" + k;
    }

    static void rename(Platform pf, String id, String name) {
        pf.setPref("sname." + id, name == null ? "" : name.trim());
    }

    static void delete(Platform pf, String id) {
        pf.delete(id + ".sav");
        pf.delete(id + ".thumb");
        for (String k : new String[]{"sname.", "info.", "stime.", "follow."}) pf.setPref(k + id, "");
    }

    /** Marks a save as written now, with its line. */
    static void stamp(Platform pf, String id, String info, long when) {
        pf.setPref("info." + id, info);
        pf.setPref("stime." + id, "" + when);
    }

    /** Before a new autosave: the oldest goes, the others move down one (their files, pictures and lines). */
    static void rotateFiles(Platform pf) {
        for (int k = AUTOSAVES - 1; k >= 1; k--) {
            String from = autoId(k - 1), to = autoId(k);
            if (!pf.exists(from + ".sav")) continue;
            pf.delete(to + ".sav");
            pf.delete(to + ".thumb");
            if (!pf.rename(from + ".sav", to + ".sav")) continue;
            if (pf.exists(from + ".thumb")) pf.rename(from + ".thumb", to + ".thumb");
        }
    }

    /** The lines that go with the files rotateFiles moved (on the game's thread, where the preferences are written). */
    static void rotatePrefs(Platform pf) {
        for (int k = AUTOSAVES - 1; k >= 1; k--) {
            String from = autoId(k - 1), to = autoId(k);
            for (String p : new String[]{"info.", "stime.", "follow."}) pf.setPref(p + to, pf.pref(p + from, ""));
        }
    }

    /** The country as the minimap shows it, small: the picture kept with a save. */
    static int[] thumbPixels(Platform pf, GImage country, World w) {
        if (country == null) return null;
        GImage img = pf.newImage(THUMB, THUMB);
        try {
            Gfx g = img.gfx();
            g.color(0xFF0E1116);
            g.fillRect(0, 0, THUMB, THUMB);
            g.image(country, 0, 0, THUMB, THUMB);
            float k = THUMB / (float) w.r.px(), cs = w.r.sect * Tile.SIZE;
            for (int sec = 0; sec < w.sec.n; sec++) {
                int zz = w.sec.zIn[sec] + w.sp.secZ[sec];
                if (zz <= 0) continue;
                g.color(zz > 100 ? 0xD0E02020 : 0x90E02020);
                g.fillRect((sec % w.sec.sw) * cs * k, (sec / w.sec.sw) * cs * k, Math.max(1, cs * k), Math.max(1, cs * k));
            }
            int[] px = new int[THUMB * THUMB];
            img.getPixels(px);
            return px;
        } finally {
            img.recycle();
        }
    }

    static void writeThumb(Platform pf, String id, int[] px) throws java.io.IOException {
        if (px == null) return;
        java.io.OutputStream o = new java.util.zip.DeflaterOutputStream(pf.openWrite(id + ".thumb"));
        byte[] b = new byte[px.length * 3];
        for (int i = 0; i < px.length; i++) {
            b[i * 3] = (byte) (px[i] >> 16);
            b[i * 3 + 1] = (byte) (px[i] >> 8);
            b[i * 3 + 2] = (byte) px[i];
        }
        o.write(b);
        o.close();
    }

    /** A save's picture (ARGB, THUMB x THUMB), or null. */
    static int[] readThumb(Platform pf, String id) {
        if (!pf.exists(id + ".thumb")) return null;
        try {
            java.io.InputStream in = new java.util.zip.InflaterInputStream(pf.openRead(id + ".thumb"));
            byte[] b = new byte[THUMB * THUMB * 3];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            in.close();
            if (n < b.length) return null;
            int[] px = new int[THUMB * THUMB];
            for (int i = 0; i < px.length; i++) px[i] = 0xFF000000 | (b[i * 3] & 255) << 16 | (b[i * 3 + 1] & 255) << 8 | (b[i * 3 + 2] & 255);
            return px;
        } catch (Exception e) {
            return null;
        }
    }

    /** How long ago, in plain words. */
    static String ago(long then, long now) {
        if (then <= 0) return "";
        long m = (now - then) / 60000;
        if (m < 1) return "just now";
        if (m < 60) return m + (m == 1 ? " minute ago" : " minutes ago");
        long h = m / 60;
        if (h < 24) return h + (h == 1 ? " hour ago" : " hours ago");
        long d = h / 24;
        return d + (d == 1 ? " day ago" : " days ago");
    }
}
