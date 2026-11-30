package com.instantaxtion.zcs2.v2;

import java.util.ArrayList;
import java.util.List;

/** The curated missions, in order. Each is a fixed Scenario: the same town, people, budget and outbreak every time. */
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
            Scenario s = copy(base);
            if (mapName != null) {
                Maps.Entry e = Maps.byName(mapName);
                if (e == null) return null;
                s.mapId = e.id;
            }
            return s;
        }
    }

    static Scenario copy(Scenario b) {
        Scenario s = new Scenario();
        s.id = b.id;
        s.title = b.title;
        s.brief = b.brief;
        s.mapId = b.mapId;
        s.genSeed = b.genSeed;
        s.genSideM = b.genSideM;
        s.centerX = b.centerX;
        s.centerY = b.centerY;
        s.areaM = b.areaM;
        s.population = b.population;
        s.budget = b.budget;
        s.seed = b.seed;
        s.pzFixed = b.pzFixed;
        s.pzX = b.pzX;
        s.pzY = b.pzY;
        s.pzCount = b.pzCount;
        s.timeLimit = b.timeLimit;
        s.stars = b.stars.clone();
        s.breachesAllowed = b.breachesAllowed;
        s.allowed = b.allowed.clone();
        s.pzHidden = b.pzHidden;
        return s;
    }

    private static final List<Mission> ALL = new ArrayList<Mission>();

    static {
        Scenario s = new Scenario();
        s.id = "first-response";
        s.title = "First Response";
        s.brief = "A man bitten by a stray dog collapsed downtown this morning, then bit the paramedic who helped him. "
                + "You have police and roadblocks. Box in downtown, and keep people moving out of town.";
        s.mapId = 0;
        s.genSeed = 20261130L;
        s.genSideM = 2048;
        s.areaM = 2048;
        s.population = 1500;
        s.budget = 3000;
        s.seed = 101;
        s.pzFixed = true;
        s.pzX = -1;
        s.pzCount = 2;
        s.timeLimit = 1500;
        s.stars = new float[]{0.5f, 0.75f, 0.9f};
        s.breachesAllowed = 30;
        s.allowed = new boolean[]{true, false, true, false};
        ALL.add(new Mission(s.id, s.title, TownGen.nameFor(s.genSeed), "Learn the ropes in a small town", null, s));

        s = new Scenario();
        s.id = "river-crossing";
        s.title = "River Crossing";
        s.brief = "Mystic sits on both banks of its river, joined by a drawbridge downtown and the highway to the north. "
                + "The outbreak began on the west bank. Hold the river, shelter who you can, and get the rest out.";
        s.areaM = 3000;
        s.population = 2500;
        s.budget = 5000;
        s.seed = 202;
        s.pzFixed = true;
        s.pzX = 700;
        s.pzY = 1450;
        s.pzCount = 3;
        s.timeLimit = 1800;
        s.stars = new float[]{0.45f, 0.7f, 0.85f};
        s.breachesAllowed = 50;
        ALL.add(new Mission(s.id, s.title, "Mystic, Connecticut", "Hold the river", "Mystic", s));

        s = new Scenario();
        s.id = "harbor-lockdown";
        s.title = "Harbor Lockdown";
        s.brief = "Kinsale's narrow streets climb from the harbor, and only a few roads lead out. A sick deckhand came "
                + "ashore at the pier. Safe zones will matter: the roads out will be crowded.";
        s.areaM = 2600;
        s.population = 2000;
        s.budget = 4500;
        s.seed = 303;
        s.pzFixed = true;
        s.pzX = 1300;
        s.pzY = 1350;
        s.pzCount = 2;
        s.timeLimit = 1800;
        s.stars = new float[]{0.45f, 0.7f, 0.85f};
        s.breachesAllowed = 40;
        ALL.add(new Mission(s.id, s.title, "Kinsale, Ireland", "One harbor, few roads out", "Kinsale", s));

        s = new Scenario();
        s.id = "island-town";
        s.title = "Island Town";
        s.brief = "Lindau's old town stands on an island in the lake, joined to the mainland by a road bridge and a rail "
                + "causeway. The outbreak is on the island. Keep it off the mainland.";
        s.centerX = 1900;
        s.centerY = 2350;
        s.areaM = 2800;
        s.population = 3000;
        s.budget = 6000;
        s.seed = 404;
        s.pzFixed = true;
        s.pzX = 1100;
        s.pzY = 1780;
        s.pzCount = 3;
        s.timeLimit = 2100;
        s.stars = new float[]{0.4f, 0.65f, 0.85f};
        s.breachesAllowed = 30;
        ALL.add(new Mission(s.id, s.title, "Lindau, Germany", "Keep it on the island", "Lindau", s));
    }

    public static List<Mission> all() {
        return ALL;
    }

    public static Mission byId(String id) {
        for (Mission m : ALL) if (m.id.equals(id)) return m;
        return null;
    }
}
