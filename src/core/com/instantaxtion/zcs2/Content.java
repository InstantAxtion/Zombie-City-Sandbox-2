package com.instantaxtion.zcs2;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Game content (people, weapons, vehicles, zombies, scenarios), read from assets/content.ini. */
public final class Content {
    public static final int CIV = 0, COP = 1, SOLDIER = 2, ZOMBIE = 3;

    public static final class Weapon {
        public String id, name, sound;
        public float range, rof, dmg, head, blast, blastDmg, reload;
        public int ammo, index, mag;
        /** 1.7: a flamethrower (burns the dead in its reach, plates or not, and can set buildings alight); a round
         *  that goes through helmets and riot plates (pierce). */
        public boolean fire, pierce;
    }

    public static final class Unit {
        public String id, name, agency;
        /** What this person does beyond fighting (medic, commander, marksman, k9, traffic, drone; "" for none),
         *  and the training they fight by (police, army, swat). See ArmedAI. */
        public String role, doctrine;
        public int kind, index, color;
        public float hp, walk, run, armor, infect, aim, nerve, radius;
        public Weapon weapon, grenade;
        public boolean engineer;
    }

    public static final class ZType {
        public String id, name;
        public int index, color, strain;
        public float hp, walk, run, bite, infect, radius, weight;
        public boolean smash, helmet, night, placedOnly;
        /** How hard each blow lands on a barricade, fence or wall (smash; 0 = can't); smash >= 5 also counts as smash. */
        public float smashPower;
        /** Lunges after a wind-up (lunge), charges and knocks the living back (charge), runs in packs (pack). */
        public boolean lunge, charge, pack;
        /** False for the dead that can't get into buildings or claw at cars (dogs). */
        public boolean breakIn = true;
        /** The share of these that lead the others (alphas, pack leaders); -1 = the rules' default. */
        public float leads = -1;
        /** 1.7: bursts when killed and infects those close by (burst); shrieks and pulls the dead round about (scream);
         *  lies still and hard to see until someone comes close (hides); riot plates that turn small-arms rounds (plated);
         *  wades across shallow water but never deep (wade); sprints at what it sees (sprint). */
        public boolean burst, scream, hides, plated, wade, sprint;
    }

    public static final class VType {
        public String id, name, faction;
        public int index, color, stripe, seats;
        public float speed, hp, length, width, armor;
        public boolean flies, tracked, siren, supply;
        public Weapon weapon, weapon2;
        /** What it is beyond a road vehicle (content key kind): "" (none), boat, train, artillery, dozer, engineer, strafe, bike. */
        public String kind = "";
        /** Moves only on water (Fleet), or only on the railways (Fleet). */
        public boolean boat, rail;
    }

    /** A squad: who goes out together, in what, from where. */
    public static final class SquadT {
        public String id, name, faction;
        public int index;
        public Unit[] units;
        public VType vehicle;
        public String[] homes;
    }

    /** A formation on the national map. */
    public static final class FormationT {
        public String id, name, faction;
        public int index, tanks, guns;
        public SquadT[] squads;
        public float speed;
    }

    public static final class Scenario {
        public String id, name, mode, origin, goal, desc, role = "";
        public int zombies, days, index, hordes, hordeSize;
        /** Day of the year it starts (-1 = the default, 1 September). */
        public int season = -1;
        public boolean custom;
        /**
         * The editor's additions (all empty in the built-in scenarios). points: more outbreak points, "x,y,n; ..." as
         * fractions of the map's side and how many of the dead; place: forces and defences put down at the start,
         * "squad:swat@0.4,0.5; defence:2@0.41,0.5" (a [squad] id or a Defences kind); rules: the rules sheet,
         * "key:value, ..." (Rules.*); strain: the strain of the dead at the start (0-3); goals: the scenario's own
         * win and lose conditions (Script); triggers: "condition -> action" lines (Script), trigger.1, trigger.2...
         */
        public String points = "", place = "", rules = "", goals = "";
        public int strain;
        public final List<String> triggers = new ArrayList<String>();

        /** The scenario as a content.ini section (for custom scenarios and replays). */
        public String toIni() {
            StringBuilder b = new StringBuilder();
            b.append("[scenario ").append(id).append("]\n");
            b.append("name = ").append(name).append("\n");
            b.append("mode = ").append(mode).append("\n");
            b.append("origin = ").append(origin).append("\n");
            if (goal.length() > 0) b.append("goal = ").append(goal).append("\n");
            b.append("zombies = ").append(zombies).append("\n");
            b.append("days = ").append(days).append("\n");
            b.append("hordes = ").append(hordes).append("\n");
            b.append("hordeSize = ").append(hordeSize).append("\n");
            if (season >= 0) b.append("season = ").append(season).append("\n");
            if (role.length() > 0) b.append("role = ").append(role).append("\n");
            if (points.length() > 0) b.append("points = ").append(points).append("\n");
            if (place.length() > 0) b.append("place = ").append(place).append("\n");
            if (rules.length() > 0) b.append("rules = ").append(rules).append("\n");
            if (strain > 0) b.append("strain = ").append(strain).append("\n");
            if (goals.length() > 0) b.append("goals = ").append(goals).append("\n");
            for (int k = 0; k < triggers.size(); k++) b.append("trigger.").append(k + 1).append(" = ").append(triggers.get(k).replace('\n', ' ')).append("\n");
            b.append("desc = ").append(desc.replace('\n', ' ')).append("\n");
            return b.toString();
        }
    }

    public final List<Weapon> weapons = new ArrayList<Weapon>();
    public final List<Unit> units = new ArrayList<Unit>();
    public final List<ZType> ztypes = new ArrayList<ZType>();
    public final List<VType> vtypes = new ArrayList<VType>();
    public final List<Scenario> scenarios = new ArrayList<Scenario>();
    public final List<SquadT> squads = new ArrayList<SquadT>();
    public final List<FormationT> formations = new ArrayList<FormationT>();
    private final Map<String, SquadT> squadById = new HashMap<String, SquadT>();
    private final Map<String, FormationT> formationById = new HashMap<String, FormationT>();
    private final Map<String, Float> rules = new HashMap<String, Float>();
    /** Rules written key@national in content.ini: they replace the plain value on national (real-scale) maps. */
    private final Map<String, Float> nationalRules = new HashMap<String, Float>();
    private final Map<String, Weapon> weaponById = new HashMap<String, Weapon>();
    private final Map<String, Unit> unitById = new HashMap<String, Unit>();
    private final Map<String, ZType> zById = new HashMap<String, ZType>();
    private final Map<String, VType> vById = new HashMap<String, VType>();
    private final Map<String, Scenario> scById = new HashMap<String, Scenario>();
    /** A fingerprint of the rules, stored in saves. */
    public long rulesHash;

    public static Content load(InputStream in) throws IOException {
        return load(in, true);
    }

    /** Reads a content.ini; install = false only checks it (its data sections aren't put in use: an import being checked). */
    public static Content load(InputStream in, boolean install) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        List<String[]> heads = new ArrayList<String[]>();
        List<Map<String, String>> bodies = new ArrayList<Map<String, String>>();
        List<Integer> lines = new ArrayList<Integer>();
        Map<String, String> cur = null;
        String line;
        long h = 1469598103934665603L;
        boolean inData = false;
        int lineNo = 0;
        while ((line = r.readLine()) != null) {
            lineNo++;
            line = line.trim();
            if (line.length() == 0 || line.startsWith("#")) continue;
            boolean head = line.startsWith("[") && line.endsWith("]");
            String[] p = null;
            if (head) {
                p = line.substring(1, line.length() - 1).trim().split("\\s+");
                if (p.length != 2) throw new IOException("line " + lineNo + ": a section is [kind id], not " + line);
                inData = Data.isKind(p[0]);
            }
            // (the data sections, names, buildings' looks, presets, origins and outside help, are kept out of the
            // fingerprint: moving them out of the code changed nothing a save holds)
            if (!inData) for (int i = 0; i < line.length(); i++) h = (h ^ line.charAt(i)) * 1099511628211L;
            if (head) {
                heads.add(p);
                cur = new LinkedHashMap<String, String>();
                bodies.add(cur);
                lines.add(lineNo);
                continue;
            }
            int eq = line.indexOf('=');
            if (eq < 0) throw new IOException("line " + lineNo + ": expected key = value, not \"" + line + "\"");
            if (cur == null) throw new IOException("line " + lineNo + ": a value before the first [section]");
            cur.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
        }
        Content c = new Content();
        c.rulesHash = h;
        c.installs = install;
        try {
            c.build(heads, bodies, lines);
        } catch (NumberFormatException e) {
            throw new IOException(c.where + ": a number was expected (" + e.getMessage() + ")");
        } catch (IOException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IOException(c.where + ": " + e);
        }
        // the hold-the-base starts are made in code (kept out of the fingerprint: they change nothing a save holds)
        Base.addScenarios(c);
        Ops.addScenarios(c);
        return c;
    }

    /** A scenario made in code (Base's starts). */
    void addBuilt(Scenario sc) {
        sc.index = scenarios.size();
        scenarios.add(sc);
        scById.put(sc.id, sc);
    }

    /** Where the loader is (a section and its line), for its error messages. */
    private String where = "content.ini";
    private boolean installs = true;

    private void at(int line, String kind, String id) {
        where = "line " + line + " [" + kind + " " + id + "]";
    }

    private void build(List<String[]> heads, List<Map<String, String>> bodies, List<Integer> lines) throws IOException {
        Content c = this;
        // weapons first, everything else refers to them
        for (int i = 0; i < heads.size(); i++)
            if (heads.get(i)[0].equals("weapon")) {
                at(lines.get(i), "weapon", heads.get(i)[1]);
                c.addWeapon(heads.get(i)[1], bodies.get(i));
            }
        for (int i = 0; i < heads.size(); i++) {
            String kind = heads.get(i)[0], id = heads.get(i)[1];
            at(lines.get(i), kind, id);
            Map<String, String> b = bodies.get(i);
            if (kind.equals("unit")) c.addUnit(id, b);
            else if (kind.equals("zombie")) c.addZombie(id, b);
            else if (kind.equals("vehicle")) c.addVehicle(id, b);
            else if (kind.equals("scenario")) c.addScenario(id, b);
            else if (kind.equals("rules")) {
                for (Map.Entry<String, String> en : b.entrySet()) {
                    String k = en.getKey();
                    float v = ruleValue(en.getValue());
                    if (k.endsWith(NATIONAL)) c.nationalRules.put(k.substring(0, k.length() - NATIONAL.length()), v);
                    else if (k.indexOf('@') >= 0) throw new IOException(where + ": a rule's key can only end in @national, not " + k);
                    else c.rules.put(k, v);
                }
            } else if (Data.isKind(kind)) c.data.add(kind, id, b, where);
            else if (!kind.equals("weapon") && !kind.equals("squad") && !kind.equals("formation"))
                throw new IOException(where + ": unknown kind of section \"" + kind + "\" (weapon, unit, zombie, vehicle, squad, formation, "
                        + "scenario, rules, names, building, preset, origin, outside)");
        }
        for (int i = 0; i < heads.size(); i++)
            if (heads.get(i)[0].equals("squad")) {
                at(lines.get(i), "squad", heads.get(i)[1]);
                c.addSquad(heads.get(i)[1], bodies.get(i));
            }
        for (int i = 0; i < heads.size(); i++)
            if (heads.get(i)[0].equals("formation")) {
                at(lines.get(i), "formation", heads.get(i)[1]);
                c.addFormation(heads.get(i)[1], bodies.get(i));
            }
        // a scenario's triggers, goals, points, placings and rules (the editor's), read once to find mistakes
        for (int i = 0; i < heads.size(); i++)
            if (heads.get(i)[0].equals("scenario")) {
                at(lines.get(i), "scenario", heads.get(i)[1]);
                String bad = Script.check(c, c.scenario(heads.get(i)[1]));
                if (bad != null) throw new IOException(where + ": " + bad);
            }
        where = "content.ini";
        for (String need : new String[]{"civilian", "patrol", "rifleman"}) if (c.unit(need) == null) throw new IOException("content needs unit " + need);
        if (c.ztype("walker") == null) throw new IOException("content needs zombie walker");
        for (String need : new String[]{"patrol_car", "army_truck", "humvee"}) if (c.vtype(need) == null) throw new IOException("content needs vehicle " + need);
        c.data.check();
        // the tables the map makers and the names read (they have no Content of their own): each kind this file has
        // replaces the one in use, so a mod without them keeps the built-in ones
        if (installs) Data.install(c.data);
    }

    /** This file's data sections (names, buildings, presets, origins, outside help). */
    public final Data data = new Data();

    private static float f(Map<String, String> b, String k, float def) {
        String v = b.get(k);
        return v == null ? def : Float.parseFloat(v);
    }

    private static String s(Map<String, String> b, String k, String def) {
        String v = b.get(k);
        return v == null ? def : v;
    }

    private static int color(Map<String, String> b, String k, int def) {
        String v = b.get(k);
        if (v == null) return def;
        if (v.startsWith("#")) v = v.substring(1);
        return 0xFF000000 | Integer.parseInt(v, 16);
    }

    private void addWeapon(String id, Map<String, String> b) {
        Weapon w = new Weapon();
        w.id = id;
        w.name = s(b, "name", id);
        w.range = f(b, "range", 150);
        w.rof = f(b, "rof", 1);
        w.dmg = f(b, "dmg", 25);
        w.head = f(b, "head", 0.3f);
        w.ammo = (int) f(b, "ammo", 60);
        w.blast = f(b, "blast", 0);
        w.blastDmg = f(b, "blastDmg", 0);
        w.sound = s(b, "sound", "pistol");
        // a magazine: rounds between reloads (0 = no reloading), and seconds to reload
        w.mag = (int) f(b, "mag", 0);
        w.reload = f(b, "reload", 2);
        w.fire = f(b, "fire", 0) > 0;
        w.pierce = f(b, "pierce", 0) > 0;
        w.index = weapons.size();
        weapons.add(w);
        weaponById.put(id, w);
    }

    private void addUnit(String id, Map<String, String> b) {
        Unit u = new Unit();
        u.id = id;
        u.name = s(b, "name", id);
        String k = s(b, "kind", "civ");
        u.kind = k.equals("cop") ? COP : k.equals("soldier") ? SOLDIER : CIV;
        u.hp = f(b, "hp", 100);
        u.walk = f(b, "walk", 20);
        u.run = f(b, "run", 36);
        u.armor = f(b, "armor", 0);
        u.infect = f(b, "infect", 1);
        u.aim = f(b, "aim", 0.5f);
        u.nerve = f(b, "nerve", 0.5f);
        u.radius = f(b, "radius", 4);
        u.color = color(b, "color", 0xFFCCCCCC);
        u.weapon = weaponById.get(s(b, "weapon", ""));
        u.grenade = weaponById.get(s(b, "grenade", ""));
        u.engineer = f(b, "engineer", 0) > 0;
        u.agency = s(b, "agency", u.kind == SOLDIER ? "Army" : "");
        u.role = s(b, "role", "");
        u.doctrine = s(b, "doctrine", u.kind == SOLDIER ? "army" : u.kind == COP ? "police" : "");
        u.index = units.size();
        units.add(u);
        unitById.put(id, u);
    }

    private void addZombie(String id, Map<String, String> b) {
        ZType z = new ZType();
        z.id = id;
        z.name = s(b, "name", id);
        z.hp = f(b, "hp", 90);
        z.walk = f(b, "walk", 9);
        z.run = f(b, "run", 18);
        z.bite = f(b, "bite", 17);
        z.infect = f(b, "infect", 0.9f);
        z.radius = f(b, "radius", 4);
        z.color = color(b, "color", 0xFF7F9C5A);
        z.weight = f(b, "weight", 0);
        z.strain = (int) f(b, "strain", 0);
        z.smashPower = f(b, "smash", 1);
        z.smash = z.smashPower >= 5;
        z.lunge = f(b, "lunge", 0) > 0;
        z.charge = f(b, "charge", 0) > 0;
        z.pack = f(b, "pack", 0) > 0;
        z.breakIn = f(b, "breakIn", 1) > 0;
        if (!z.breakIn) z.smashPower = 0;
        z.leads = f(b, "leads", -1);
        z.helmet = f(b, "helmet", 0) > 0;
        z.night = f(b, "night", 0) > 0;
        z.placedOnly = f(b, "placedOnly", 0) > 0;
        z.burst = f(b, "burst", 0) > 0;
        z.scream = f(b, "scream", 0) > 0;
        z.hides = f(b, "hides", 0) > 0;
        z.plated = f(b, "plated", 0) > 0;
        z.wade = f(b, "wade", 0) > 0;
        z.sprint = f(b, "sprint", 0) > 0;
        z.index = ztypes.size();
        ztypes.add(z);
        zById.put(id, z);
    }

    private void addVehicle(String id, Map<String, String> b) {
        VType v = new VType();
        v.id = id;
        v.name = s(b, "name", id);
        v.faction = s(b, "faction", "civil");
        v.speed = f(b, "speed", 120);
        v.hp = f(b, "hp", 500);
        v.seats = (int) f(b, "seats", 4);
        v.length = f(b, "length", 28);
        v.width = f(b, "width", 14);
        v.armor = f(b, "armor", 0);
        v.color = color(b, "color", 0xFF888888);
        v.stripe = color(b, "stripe", 0);
        v.flies = f(b, "flies", 0) > 0;
        v.tracked = f(b, "tracked", 0) > 0;
        v.siren = f(b, "siren", 0) > 0;
        v.supply = f(b, "supply", 0) > 0;
        v.weapon = weaponById.get(s(b, "weapon", ""));
        v.weapon2 = weaponById.get(s(b, "weapon2", ""));
        v.kind = s(b, "kind", "");
        v.boat = v.kind.equals("boat");
        v.rail = v.kind.equals("train");
        v.index = vtypes.size();
        vtypes.add(v);
        vById.put(id, v);
    }

    private void addScenario(String id, Map<String, String> b) {
        Scenario sc = new Scenario();
        sc.id = id;
        sc.name = s(b, "name", id);
        sc.mode = s(b, "mode", "sandbox");
        sc.origin = s(b, "origin", "none");
        sc.goal = s(b, "goal", "");
        sc.desc = s(b, "desc", "");
        sc.zombies = (int) f(b, "zombies", 0);
        sc.days = (int) f(b, "days", 0);
        sc.hordes = (int) f(b, "hordes", 0);
        sc.hordeSize = (int) f(b, "hordeSize", 800);
        sc.season = (int) f(b, "season", -1);
        sc.role = s(b, "role", "");
        sc.points = s(b, "points", "");
        sc.place = s(b, "place", "");
        sc.rules = s(b, "rules", "");
        sc.strain = (int) f(b, "strain", 0);
        sc.goals = s(b, "goals", "");
        for (Map.Entry<String, String> en : b.entrySet()) if (en.getKey().startsWith("trigger")) sc.triggers.add(en.getValue());
        sc.index = scenarios.size();
        scenarios.add(sc);
        scById.put(id, sc);
    }

    private void addSquad(String id, Map<String, String> b) throws IOException {
        SquadT t = new SquadT();
        t.id = id;
        t.name = s(b, "name", id);
        t.faction = s(b, "faction", "army");
        List<Unit> us = new ArrayList<Unit>();
        for (String part : s(b, "units", "").split(",")) {
            part = part.trim();
            if (part.length() == 0) continue;
            String[] p = part.split("\\*");
            Unit u = unit(p[0].trim());
            if (u == null) throw new IOException(where + ": no unit called \"" + p[0].trim() + "\"");
            int n = p.length > 1 ? Integer.parseInt(p[1].trim()) : 1;
            for (int k = 0; k < n; k++) us.add(u);
        }
        t.units = us.toArray(new Unit[0]);
        t.vehicle = vtype(s(b, "vehicle", ""));
        String[] h = s(b, "homes", "").split(",");
        for (int i = 0; i < h.length; i++) h[i] = h[i].trim();
        t.homes = h;
        t.index = squads.size();
        squads.add(t);
        squadById.put(id, t);
    }

    private void addFormation(String id, Map<String, String> b) throws IOException {
        FormationT t = new FormationT();
        t.id = id;
        t.name = s(b, "name", id);
        t.faction = s(b, "faction", "army");
        List<SquadT> sq = new ArrayList<SquadT>();
        for (String part : s(b, "squads", "").split(",")) {
            part = part.trim();
            if (part.length() == 0) continue;
            String[] p = part.split("\\*");
            SquadT st = squadById.get(p[0].trim());
            if (st == null) throw new IOException(where + ": no squad called \"" + p[0].trim() + "\"");
            int n = p.length > 1 ? Integer.parseInt(p[1].trim()) : 1;
            for (int k = 0; k < n; k++) sq.add(st);
        }
        t.squads = sq.toArray(new SquadT[0]);
        t.tanks = (int) f(b, "tanks", 0);
        t.guns = (int) f(b, "guns", 0);
        t.speed = f(b, "speed", 30);
        t.index = formations.size();
        formations.add(t);
        formationById.put(id, t);
    }

    public SquadT squadT(String id) {
        return squadById.get(id);
    }

    public FormationT formationT(String id) {
        return formationById.get(id);
    }

    /** Overrides a rule (for balancing tools; the game reads content.ini). */
    public void setRule(String key, float value) {
        if (key.endsWith("@national")) nationalRules.put(key.substring(0, key.length() - 9), value);
        else rules.put(key, value);
    }

    /** A number from the [rules] section, as on today's maps (World.rule picks the national value on a national map). */
    public float rule(String key, float def) {
        Float v = rules.get(key);
        return v == null ? def : v;
    }

    /**
     * A number from the [rules] section for a map of either kind: on a national map key@national if content.ini has
     * it, else the plain key; def when neither is there. World.rule passes the world's own flag.
     */
    public float rule(String key, float def, boolean national) {
        if (national) {
            Float v = nationalRules.get(key);
            if (v != null) return v;
        }
        Float v = rules.get(key);
        return v == null ? def : v;
    }

    /** The plain value of a rule, or null if content.ini has none (only a national one, or neither). */
    public Float plainRule(String key) {
        return rules.get(key);
    }

    /** The keys that have an @national override, sorted. */
    public List<String> nationalRuleKeys() {
        List<String> k = new ArrayList<String>(nationalRules.keySet());
        java.util.Collections.sort(k);
        return k;
    }

    /** The suffix of a rule that applies only on national maps: indoorDensity@national = 40000. */
    public static final String NATIONAL = "@national";
    /** Pixels in a kilometre: a tile is 16 px and 4 m. */
    public static final float PX_PER_KM = 1000f / 4f * Tile.SIZE;
    /** Game seconds (simulated seconds) in a game hour. */
    public static final float SECONDS_PER_HOUR = 60f;

    /** A speed in km per game hour as px per game second (1 km/h = 66.7 px/s). */
    public static float kmh(float kmPerHour) {
        return kmPerHour * PX_PER_KM / SECONDS_PER_HOUR;
    }

    /** A distance in km as px (1 km = 4,000 px). */
    public static float km(float km) {
        return km * PX_PER_KM;
    }

    /** A rule's value: a number, or a number and a unit ("2 km/h", "20 km", "500 m"), converted to px/s or px. */
    static float ruleValue(String v) {
        v = v.trim();
        if (v.endsWith("km/h")) return kmh(Float.parseFloat(v.substring(0, v.length() - 4).trim()));
        if (v.endsWith("km")) return km(Float.parseFloat(v.substring(0, v.length() - 2).trim()));
        if (v.endsWith(" m")) return km(Float.parseFloat(v.substring(0, v.length() - 2).trim()) / 1000f);
        return Float.parseFloat(v);
    }

    /** Reads extra scenarios (custom ones, or one from a replay). Only [scenario] sections; returns them. */
    public List<Scenario> addScenarios(InputStream in, boolean custom) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        List<Scenario> out = new ArrayList<Scenario>();
        String id = null;
        Map<String, String> cur = null;
        String line;
        while (true) {
            line = r.readLine();
            boolean head = line != null && line.trim().startsWith("[");
            if ((line == null || head) && id != null) {
                scenarios.remove(scById.get(id));
                addScenario(id, cur);
                Scenario sc = scById.get(id);
                sc.custom = custom;
                out.add(sc);
                id = null;
            }
            if (line == null) break;
            line = line.trim();
            if (line.length() == 0 || line.startsWith("#")) continue;
            if (head) {
                String[] p = line.substring(1, line.length() - 1).trim().split("\\s+");
                if (p.length == 2 && p[0].equals("scenario")) {
                    id = p[1];
                    cur = new LinkedHashMap<String, String>();
                }
                continue;
            }
            int eq = line.indexOf('=');
            if (eq > 0 && cur != null) cur.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
        }
        for (int i = 0; i < scenarios.size(); i++) scenarios.get(i).index = i;
        return out;
    }

    public Weapon weapon(String id) {
        return weaponById.get(id);
    }

    public Unit unit(String id) {
        return unitById.get(id);
    }

    public ZType ztype(String id) {
        return zById.get(id);
    }

    public VType vtype(String id) {
        return vById.get(id);
    }

    public Scenario scenario(String id) {
        return scById.get(id);
    }
}
