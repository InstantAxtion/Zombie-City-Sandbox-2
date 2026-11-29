package com.instantaxtion.zcs2;

import java.util.ArrayList;
import java.util.List;

/**
 * The alerts drawer: the important things that happened (towns falling, facilities overrun, big hordes near towns,
 * new strains, blackouts, bridges blown and the other headlines), newest first, each with where it was, and how many
 * came since the player last looked. It only reads the world (Records' alerts and the news headlines), so it never
 * changes a game or its replay.
 */
public final class Alerts {
    public static final int CAP = 60;
    /** An alert's kind for the drawer's colour and icon: a Records.A_* kind, or HEADLINE for a news headline. */
    public static final int HEADLINE = 99;

    public static final class Item {
        public final String text, when;
        public final float x, y;
        public final int kind;

        Item(String text, String when, float x, float y, int kind) {
            this.text = text;
            this.when = when;
            this.x = x;
            this.y = y;
            this.kind = kind;
        }
    }

    /** Newest first. */
    public final List<Item> items = new ArrayList<Item>();
    private int unread;
    private World world;
    private long alertSeen;
    private News.Item lastNews;

    /** Takes in what happened since the last call (a new world starts the list again). */
    public void update(World w) {
        if (w == null) return;
        if (w != world) {
            world = w;
            items.clear();
            unread = 0;
            alertSeen = w.stats.rec.alertSeq;
            lastNews = w.news.log.isEmpty() ? null : w.news.log.get(w.news.log.size() - 1);
            return;
        }
        Records rc = w.stats.rec;
        for (long q = Math.max(alertSeen, rc.alertSeq - rc.alerts.length); q < rc.alertSeq; q++) {
            Records.Alert a = rc.alerts[(int) (q % rc.alerts.length)];
            if (a != null && a.seq == q) push(new Item(a.text, w.clock(), a.x, a.y, a.kind));
        }
        alertSeen = rc.alertSeq;
        // the headlines since the last look (a town lost is an alert already: not twice)
        List<News.Item> log = w.news.log;
        int from = log.size();
        while (from > 0 && log.get(from - 1) != lastNews) from--;
        if (from == 0 && lastNews != null && log.size() > 200) from = log.size() - 20; // (the one seen last fell off the log)
        for (int k = from; k < log.size(); k++) {
            News.Item it = log.get(k);
            if (it.kind == News.HEADLINE && !duplicate(it.text)) push(new Item(it.text, w.clock(), it.x, it.y, HEADLINE));
        }
        if (!log.isEmpty()) lastNews = log.get(log.size() - 1);
    }

    private boolean duplicate(String text) {
        for (int k = 0; k < Math.min(4, items.size()); k++) if (items.get(k).text.equals(text)) return true;
        return false;
    }

    private void push(Item it) {
        items.add(0, it);
        while (items.size() > CAP) items.remove(items.size() - 1);
        unread = Math.min(CAP, unread + 1);
    }

    /** A note the interface would once have popped over the map (Settings.popups): kept here, counted on the bell. */
    public static final int NOTE = 98;

    public void note(String text, String when) {
        if (text == null || duplicate(text)) return;
        push(new Item(text, when, -1, -1, NOTE));
    }

    /** How many came since the drawer was last opened. */
    public int unread() {
        return unread;
    }

    public void markRead() {
        unread = 0;
    }
}
