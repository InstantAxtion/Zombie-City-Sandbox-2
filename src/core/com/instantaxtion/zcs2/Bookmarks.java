package com.instantaxtion.zcs2;

import java.util.ArrayList;
import java.util.List;

/**
 * Saved camera spots for one map (kept in the preferences under the map's seed, so they come back with the game and
 * never touch a save or a replay), plus the two the game makes itself: the outbreak and the capital.
 */
public final class Bookmarks {
    public static final int MAX = 12;

    public static final class Mark {
        public final String name;
        public final float x, y, zoom;
        /** Made by the game (the outbreak, the capital): can't be deleted. */
        public final boolean auto;

        public Mark(String name, float x, float y, float zoom, boolean auto) {
            this.name = name;
            this.x = x;
            this.y = y;
            this.zoom = zoom;
            this.auto = auto;
        }
    }

    public final List<Mark> marks = new ArrayList<Mark>();
    private long seed = Long.MIN_VALUE;

    static String key(long seed) {
        return "bookmarks." + seed;
    }

    /** The marks for a world: the automatic ones, then the player's saved for its map. */
    public void load(Platform pf, World w, float outbreakX, float outbreakY) {
        seed = w.seed;
        marks.clear();
        if (outbreakX > 0 || outbreakY > 0) marks.add(new Mark("The outbreak", outbreakX, outbreakY, 0.6f, true));
        Region.Settlement c = w.r.settlements.isEmpty() ? null : w.r.city();
        if (c != null) marks.add(new Mark(c.name + " (capital)", c.cx * 16f, c.cy * 16f, 0.35f, true));
        marks.addAll(parse(pf.pref(key(seed), "")));
    }

    public boolean loaded(World w) {
        return w != null && w.seed == seed;
    }

    /** Adds a mark of the player's (the oldest of theirs goes when full) and keeps them. */
    public Mark add(Platform pf, String name, float x, float y, float zoom) {
        int own = 0;
        for (Mark m : marks) if (!m.auto) own++;
        if (own >= MAX) {
            for (int k = 0; k < marks.size(); k++)
                if (!marks.get(k).auto) {
                    marks.remove(k);
                    break;
                }
        }
        Mark m = new Mark(name, x, y, zoom, false);
        marks.add(m);
        save(pf);
        return m;
    }

    public void remove(Platform pf, int k) {
        if (k < 0 || k >= marks.size() || marks.get(k).auto) return;
        marks.remove(k);
        save(pf);
    }

    void save(Platform pf) {
        pf.setPref(key(seed), format(marks));
    }

    /** The player's marks as one line: name|x|y|zoom, separated by newlines (names lose any | or newline). */
    static String format(List<Mark> ms) {
        StringBuilder b = new StringBuilder();
        for (Mark m : ms) {
            if (m.auto) continue;
            if (b.length() > 0) b.append('\n');
            b.append(m.name.replace('|', '/').replace('\n', ' ')).append('|').append(Math.round(m.x)).append('|')
                    .append(Math.round(m.y)).append('|').append(Math.round(m.zoom * 1000) / 1000f);
        }
        return b.toString();
    }

    static List<Mark> parse(String s) {
        List<Mark> out = new ArrayList<Mark>();
        if (s == null || s.length() == 0) return out;
        for (String line : s.split("\n")) {
            String[] p = line.split("\\|");
            if (p.length != 4) continue;
            try {
                out.add(new Mark(p[0], Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3]), false));
            } catch (NumberFormatException e) {
                // a damaged line: skipped
            }
        }
        return out;
    }
}
