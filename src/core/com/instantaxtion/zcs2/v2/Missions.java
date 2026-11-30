package com.instantaxtion.zcs2.v2;

import java.util.ArrayList;
import java.util.List;

/**
 * The curated missions, in order. Each is a fixed Scenario: the same town, people, budget, outbreak and events every
 * time. Towns are generated (US style) or bundled real ones: Mystic (USA), Kinsale (Ireland), Lindau (Germany).
 */
public final class Missions {
    private Missions() {
    }

    public static final class Mission {
        public final String id, title, town, tagline;
        final String mapName;
        final Scenario base;

        Mission(String id, String title, String town, String tagline, String mapName, Scenario base) {
            this.id = id;
            this.title = title;
            this.town = town;
            this.tagline = tagline;
            this.mapName = mapName;
            this.base = base;
        }

        /** A fresh copy of the mission's scenario (null if its town isn't on this device). */
        public Scenario scenario() {
            Scenario s = base.copy();
            if (mapName != null) {
                Maps.Entry e = Maps.byName(mapName);
                if (e == null) return null;
                s.mapId = e.id;
            }
            return s;
        }
    }

    private static final List<Mission> ALL = new ArrayList<Mission>();

    /** What may be placed: police, army, roadblock, safe zone, checkpoint, sniper, fence, supplies. */
    private static boolean[] allow(String which) {
        boolean[] a = new boolean[Plan.KINDS];
        for (int k = 0; k < Plan.KINDS; k++) a[k] = which.charAt(k) == '1';
        return a;
    }

    private static Scenario generated(String id, String title, long seed, int side) {
        Scenario s = new Scenario();
        s.id = id;
        s.title = title;
        s.mapId = 0;
        s.genSeed = seed;
        s.genSideM = side;
        s.areaM = side;
        s.pzFixed = true;
        s.pzX = -1;
        return s;
    }

    private static Scenario real(String id, String title, float cx, float cy, int area) {
        Scenario s = new Scenario();
        s.id = id;
        s.title = title;
        s.centerX = cx;
        s.centerY = cy;
        s.areaM = area;
        s.pzFixed = true;
        return s;
    }

    private static void ev(Scenario s, int type, int at, float x, float y, int n, int m, String warn, String text) {
        s.events.add(new Scenario.Event(type, at, x, y, n, m, warn, text));
    }

    static {
        // 1. the basics: police and roadblocks, a small town
        Scenario s = generated("first-response", "First Response", 20261130L, 2048);
        s.brief = "A man bitten by a stray dog collapsed downtown this morning, then bit the paramedic who helped him. "
                + "You have police, roadblocks and checkpoints. Box in downtown, keep people moving out of town, and "
                + "screen them at the exits nearest the trouble.";
        s.population = 1500;
        s.budget = 3000;
        s.seed = 101;
        s.pzCount = 2;
        s.timeLimit = 1800;
        s.stars = new float[]{0.5f, 0.85f, 0.95f};
        s.breachesAllowed = 15;
        s.breaches3 = 15;
        s.containStars = 0;
        s.allowed = allow("10101000");
        ALL.add(new Mission(s.id, s.title, TownGen.nameFor(s.genSeed), "Learn the ropes in a small town", null, s));

        // 2. checkpoints: the answer to breaches
        s = generated("county-line", "County Line", 909L, 2560);
        s.brief = "Cedar Point has fourteen roads out of town, and the state wants them watched: nobody sick may leave. "
                + "Checkpoints at the exits stop the infected, but every person in line has to be screened. "
                + "Pick the busy roads, and keep the lines moving.";
        s.population = 2000;
        s.budget = 5500;
        s.seed = 202;
        s.pzCount = 2;
        s.timeLimit = 1800;
        s.stars = new float[]{0.5f, 0.75f, 0.80f};
        s.breachesAllowed = 10;
        s.breaches3 = 3;
        s.allowed = allow("10111000");
        ALL.add(new Mission(s.id, s.title, TownGen.nameFor(s.genSeed), "Nobody sick leaves town", null, s));

        // 3. Mystic: hold the river
        s = real("river-crossing", "River Crossing", -1, -1, 3000);
        s.brief = "Mystic sits on both banks of its river, joined by a drawbridge downtown and the highway to the north. "
                + "The outbreak began on the west bank. Hold the river, shelter who you can, and get the rest out. "
                + "Snipers on the rooftops can cover the bridge.";
        s.population = 2500;
        s.budget = 6000;
        s.seed = 303;
        s.pzX = 700;
        s.pzY = 1450;
        s.pzCount = 3;
        s.timeLimit = 1800;
        s.stars = new float[]{0.5f, 0.84f, 0.95f};
        s.breachesAllowed = 70;
        s.allowed = allow("11111101");
        ALL.add(new Mission(s.id, s.title, "Mystic, Connecticut", "Hold the river", "Mystic", s));

        // 4. a bus of infected
        s = generated("county-fair", "County Fair", 4242L, 2560);
        s.pzX = 1350;
        s.pzY = 585;
        s.brief = "A sick farmhand was found in Lakeview, north of Birch Landing, at dawn. Worse: a charter bus from the "
                + "county fair is due downtown at 8:05, and the driver says some of the passengers were bitten. Be "
                + "ready for it.";
        s.population = 2500;
        s.budget = 6000;
        s.seed = 404;
        s.pzCount = 2;
        s.timeLimit = 1800;
        s.stars = new float[]{0.5f, 0.80f, 0.90f};
        s.breachesAllowed = 150;
        s.breaches3 = 30;
        s.containStars = 0;
        s.allowed = allow("11111111");
        ev(s, Scenario.Event.BUS, 300, 1350, 1200, 45, 14, "The fair bus is a minute out: downtown, at Main Street",
                "The fair bus has pulled in downtown. Some of its passengers are sick");
        ALL.add(new Mission(s.id, s.title, TownGen.nameFor(s.genSeed), "A busload of trouble at 8:05", null, s));

        // 5. Kinsale: a second case comes in by sea
        s = real("harbor-lockdown", "Harbor Lockdown", -1, -1, 2600);
        s.brief = "Kinsale's narrow streets climb from the harbor, and only a few roads lead out. A sick deckhand came "
                + "ashore at the pier. Safe zones will matter: the roads out will be crowded. And the rest of the "
                + "fishing fleet is still out.";
        s.population = 2000;
        s.budget = 5500;
        s.seed = 505;
        s.pzX = 1300;
        s.pzY = 1350;
        s.pzCount = 2;
        s.timeLimit = 1800;
        s.stars = new float[]{0.5f, 0.70f, 0.80f};
        s.breachesAllowed = 40;
        s.breaches3 = 30;
        s.containStars = 0;
        s.allowed = allow("11111111");
        ev(s, Scenario.Event.OUTBREAK, 540, 1500, 1050, 2, 0, "The harbor master says a trawler is coming in with a sick crew",
                "A trawler has tied up with a sick crew: new cases on the east side");
        ALL.add(new Mission(s.id, s.title, "Kinsale, Ireland", "One harbor, few roads out", "Kinsale", s));

        // 6. Mystic: the bridge must be raised
        s = real("drawbridge", "Drawbridge", 1730, 1840, 2400);
        s.pzX = 1650;
        s.pzY = 1000;
        s.brief = "The outbreak is on Mystic's east bank this time. The Coast Guard has a tall ship coming up the river: "
                + "the drawbridge goes up at 8:06 and stays up ten minutes, whatever happens. That cuts the town in two. "
                + "Use the time.";
        s.population = 2500;
        s.budget = 6000;
        s.seed = 606;
        s.pzCount = 3;
        s.timeLimit = 1800;
        s.stars = new float[]{0.5f, 0.84f, 0.90f};
        s.breachesAllowed = 120;
        s.allowed = allow("11111111");
        ev(s, Scenario.Event.BRIDGE, 360, 1198, 1199, 14, 600, "The drawbridge goes up in a minute: get people across",
                "The drawbridge is up. Nobody crosses downtown for ten minutes");
        ALL.add(new Mission(s.id, s.title, "Mystic, Connecticut", "The bridge goes up at 8:06", "Mystic", s));

        // 7. a second outbreak
        s = generated("second-wave", "Second Wave", 777L, 2560);
        s.brief = "Spruce Rapids has twenty-eight roads out and a river through the middle. It started downtown, but "
                + "the hospital in Fairview is treating two men with the same bites. Quarantine fences can seal off "
                + "a neighborhood; a crowd of zombies can still break through.";
        s.population = 3000;
        s.budget = 6500;
        s.seed = 707;
        s.pzCount = 2;
        s.timeLimit = 2100;
        s.stars = new float[]{0.5f, 0.75f, 0.80f};
        s.breachesAllowed = 70;
        s.breaches3 = 25;
        s.containStars = 0;
        s.allowed = allow("11111111");
        ev(s, Scenario.Event.FUNDS, 480, 0, 0, 2500, 0, "", "The governor has declared an emergency: $2,500 more to spend");
        ev(s, Scenario.Event.OUTBREAK, 600, 661, 1260, 3, 0, "The hospital in Fairview reports a patient turning violent",
                "New cases in Fairview, west of downtown");
        ALL.add(new Mission(s.id, s.title, TownGen.nameFor(s.genSeed), "Two outbreaks, one town", null, s));

        // 8. Lindau: keep it on the island
        s = real("island-town", "Island Town", 1900, 2350, 2800);
        s.brief = "Lindau's old town stands on an island in the lake, joined to the mainland by a road bridge and a rail "
                + "causeway. The outbreak is on the island. Keep it off the mainland. The state police are sending "
                + "soldiers; they'll be here at 8:08.";
        s.population = 3000;
        s.budget = 6000;
        s.seed = 808;
        s.pzX = 1100;
        s.pzY = 1780;
        s.pzCount = 3;
        s.timeLimit = 2100;
        s.stars = new float[]{0.5f, 0.78f, 0.84f};
        s.breachesAllowed = 15;
        s.allowed = allow("11111111");
        ev(s, Scenario.Event.REINFORCE, 480, 1500, 1350, Plan.ARMY, 0, "", "An army squad has arrived from the north: free of charge");
        ALL.add(new Mission(s.id, s.title, "Lindau, Germany", "Keep it on the island", "Lindau", s));

        // 9. Lindau: a festival crowd, and the highway closes
        s = real("lake-festival", "Lake Festival", 2600, 1760, 2400);
        s.pzX = 900;
        s.pzY = 1100;
        s.brief = "It's the lake festival in Lindau: four thousand people in Aeschach and Reutin, and a shuttle bus "
                + "bringing more. The first case is in Aeschach. At 8:08 the federal police close the main road east to "
                + "keep it in: the rest of the roads will have to do. Stars here are for lives and breaches, not containment.";
        s.population = 4000;
        s.budget = 7000;
        s.seed = 909;
        s.pzCount = 3;
        s.timeLimit = 2100;
        s.stars = new float[]{0.5f, 0.75f, 0.80f};
        s.breachesAllowed = 80;
        s.breaches3 = 50;
        s.containStars = 0;
        s.allowed = allow("11111111");
        ev(s, Scenario.Event.BUS, 240, 1700, 1400, 40, 10, "The festival shuttle is due in Reutin in a minute",
                "The festival shuttle has arrived in Reutin, with bitten passengers on board");
        ev(s, Scenario.Event.EXIT_CLOSED, 480, 2398, 1526, 0, 0, "The federal police will close the main road east in a minute",
                "The main road east is closed");
        ALL.add(new Mission(s.id, s.title, "Lindau, Germany", "A crowd, and a road closing", "Lindau", s));

        // 10. everything at once
        s = generated("last-stand", "Last Stand", 31337L, 2560);
        s.brief = "Oak Lake is the last town before the state line, and the outbreak is already downtown. The National "
                + "Guard will raise the Main Street bridge at 8:10 for good, and more cases are expected. Three stars need "
                + "it ended: every zombie gone before the clock runs out.";
        s.population = 3500;
        s.budget = 7000;
        s.seed = 1010;
        s.pzCount = 3;
        s.timeLimit = 2400;
        s.stars = new float[]{0.5f, 0.75f, 0.80f};
        s.breachesAllowed = 40;
        s.allowed = allow("11111111");
        ev(s, Scenario.Event.REINFORCE, 300, 1293, 900, Plan.ARMY, 0, "", "The National Guard has sent an army squad north of downtown");
        ev(s, Scenario.Event.BRIDGE, 600, 1293, 1423, 16, 0, "The Main Street bridge goes up in a minute, for good",
                "The Main Street bridge is up: the south bank is cut off downtown");
        ev(s, Scenario.Event.OUTBREAK, 780, 1907, 1160, 2, 0, "Reports of a fight at a gas station in Northside",
                "New cases in Northside, east of downtown");
        ev(s, Scenario.Event.FUNDS, 900, 0, 0, 3000, 0, "", "Federal money has come through: $3,000 more to spend");
        ALL.add(new Mission(s.id, s.title, TownGen.nameFor(s.genSeed), "Contain it, whatever it takes", null, s));
    }

    public static List<Mission> all() {
        return ALL;
    }

    public static Mission byId(String id) {
        for (Mission m : ALL) if (m.id.equals(id)) return m;
        return null;
    }
}
