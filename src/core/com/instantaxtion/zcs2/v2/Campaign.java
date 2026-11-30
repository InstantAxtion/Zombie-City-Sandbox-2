package com.instantaxtion.zcs2.v2;

import java.util.ArrayList;
import java.util.List;

/**
 * The campaigns: five stages each on one town, every stage a larger square around the same place (700 m to 2.8 km).
 * Each stage is a fresh battle. Our own towns and words: Mystic (Connecticut), Kinsale (Ireland), Lindau (Germany)
 * and two made-up American towns.
 */
public final class Campaign {
    public final String id, title, town, region, tagline;
    /** A bundled map's name, or null for a made-up town. */
    public final String mapName;
    public final long genSeed;
    public final String[] stageTitle, stageBrief;

    private Campaign(String id, String title, String town, String region, String mapName, long genSeed, String tagline,
                     String[] stageTitle, String[] stageBrief) {
        this.id = id;
        this.title = title;
        this.town = town;
        this.region = region;
        this.mapName = mapName;
        this.genSeed = genSeed;
        this.tagline = tagline;
        this.stageTitle = stageTitle;
        this.stageBrief = stageBrief;
    }

    private static List<Campaign> all;

    public static synchronized List<Campaign> all() {
        if (all != null) return all;
        List<Campaign> l = new ArrayList<Campaign>();
        l.add(new Campaign("harbor", "Harbor Line", "Mystic", "Connecticut, USA", "Mystic", 0,
                "A river town split by a drawbridge",
                new String[]{"Main Street", "Both Banks", "The Seaport", "Up the River", "The Whole Shore"},
                new String[]{
                        "A few cases downtown. Wall in a haven, give it gates, and put riflemen on the roofs.",
                        "The river cuts the town in two. Bridges are the only way across: use them.",
                        "More ground, more people, more outbreaks. Lanes bring people to your gates.",
                        "The first mutants: bloaters burst on barricades. Mend walls with a workshop.",
                        "The whole shore. Hold what you can and bring the rest in."}));
        l.add(new Campaign("prairie", "Prairie Watch", TownGen.nameFor(11), "Kansas, USA (made up)", null, 11,
                "A grid town on open ground, roads everywhere",
                new String[]{"Courthouse Square", "The Grid", "Rail Yards", "Outskirts", "County Line"},
                new String[]{
                        "Straight streets and no water to help. A tight haven and a good crossfire.",
                        "Roads from every side. Rally points draw the calm in before the panic.",
                        "Big warehouses make cheap, long-reaching posts.",
                        "Mutants knot up out in the open. Break the knots before they turn.",
                        "The county turns out. Spend skill points where the hordes are."}));
        l.add(new Campaign("cove", "Stone Cove", "Kinsale", "County Cork, Ireland", "Kinsale", 0,
                "Narrow lanes climbing from the harbor",
                new String[]{"The Quay", "Old Lanes", "The Hill", "Across the Bay", "The Headland"},
                new String[]{
                        "Tight lanes are easy to wall but hard to see down. Marksmen help.",
                        "Steep ground and twisting streets: lanes guide people where you need them.",
                        "Tall buildings on the hill: mortars there reach far.",
                        "The bay splits the stage. Divers cross water when they must.",
                        "Everything from the harbor to the headland."}));
        l.add(new Campaign("island", "Island Gate", "Lindau", "Bavaria, Germany", "Lindau", 0,
                "An old town on an island, two ways across",
                new String[]{"Harbor Gate", "The Island", "Two Causeways", "Lakeshore", "The Whole Lake"},
                new String[]{
                        "The island is a fortress if the crossings hold.",
                        "Everyone on the island in one haven: is it big enough?",
                        "Two ways onto the island. Bring a bridge down and the horde turns back.",
                        "The mainland shore is wide open. Rally points and lanes.",
                        "The whole lakeside, mutants and all."}));
        l.add(new Campaign("river", "Twin Rivers", TownGen.nameFor(29), "Oregon, USA (made up)", null, 29,
                "A river town with bridges on every side",
                new String[]{"Ferry Street", "The Bridges", "Mill District", "Both Shores", "Floodplain"},
                new String[]{
                        "One bridge into the old town. Watch it.",
                        "Charges on a bridge buy time. Detonate when the horde is on it.",
                        "Mills and warehouses: depots and workshops keep the guns going.",
                        "Two havens, one on each bank, or one big one?",
                        "The last stand on the floodplain."}));
        all = l;
        return all;
    }

    public static Campaign byId(String id) {
        for (Campaign c : all()) if (c.id.equals(id)) return c;
        return null;
    }

    public static int indexOf(String id) {
        List<Campaign> l = all();
        for (int k = 0; k < l.size(); k++) if (l.get(k).id.equals(id)) return k;
        return -1;
    }

    /** A stage's key in the progress file. */
    public static String key(int campaign, int stage) {
        return "c" + campaign + "s" + stage;
    }

    /** The town's map entry (null if it's made up, or missing). */
    public Maps.Entry map() {
        return mapName == null ? null : Maps.byName(mapName);
    }

    /** A stage's scenario (null if its map is missing), before the player's unlocks and difficulty. */
    public Scenario stage(int index, int stage) {
        Scenario s = new Scenario();
        s.id = key(index, stage);
        s.campaign = index;
        s.stage = stage;
        s.title = title + " " + stage + ": " + stageTitle[stage - 1];
        s.brief = stageBrief[stage - 1];
        if (mapName == null) {
            s.mapId = 0;
            s.genSeed = genSeed;
            s.genSideM = 3200;
        } else {
            Maps.Entry e = map();
            if (e == null) return null;
            s.mapId = e.id;
        }
        s.areaM = Rules.STAGE_SIDE[stage - 1];
        s.people = Rules.STAGE_PEOPLE[stage - 1];
        s.seed = 1000L * (index + 1) + stage;
        s.tutorial = index == 0 && stage == 1;
        return s;
    }
}
