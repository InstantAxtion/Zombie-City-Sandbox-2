package com.instantaxtion.zcs2;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Stakes: what the player's decisions cost and what they lead to. A module only once a game is started with it
 * (Actions.STAKES, chosen on the New Game screen and on for players by default), so games without it, the golden
 * games among them, and their saves are exactly as before.
 *
 * - Things to spend: a budget, artillery shells, fuel, reserve units and air strikes a day. Orders through Actions
 *   pay for themselves (pay) and are refused when there isn't enough. The budget and supplies come in by the hour
 *   from what's left of the economy, which shrinks as towns fall and people die.
 * - Decision cards at key moments (Card): two or three choices, each changing the simulation, remembered, with
 *   follow-ups days later that refer back to them. Answered through Actions.DECIDE, so replays are exact.
 * - Lasting consequences: towns fall and stay fallen until retaken (a trail of lost ground on the map), veterans
 *   are mourned by name, trust moves with outcomes; low trust brings riots, refused orders and resignations, and
 *   very low trust removes the President (and the commanders) from office.
 * - A scorecard, objectives with deadlines, a mission with a fail state, a grade and a report card each day.
 * Everything is decided in update from the world's own state and a hash of the seed, never the clock on the wall.
 */
public final class Stakes extends Module {
    public static final int EASY = 0, NORMAL = 1, HARD = 2;
    public static final String[] DIFF = {"Easy", "Normal", "Hard"};
    public static final String[] DIFF_DESC = {
            "More money and supplies, slower zombies, fewer hard choices.",
            "The outbreak as it is meant to be played.",
            "Little money, few reserves, faster zombies, hard choices come often."};
    private static final float[] RES = {1.5f, 1f, 0.6f};
    /** Game seconds between decision cards (a card can't come sooner than this after the last). */
    private static final float[] GAP = {300, 200, 130};
    private static final int[] FALL_LIMIT = {8, 5, 3};
    private static final int[] MISSION_DAYS = {6, 5, 4};

    public boolean on;
    public int diff = NORMAL;
    /** Scenario inputs (Actions.scripted) and the consequences of a decision are free. */
    boolean free;

    // ------------------------------------------------------------------ what there is to spend
    public float money, ammo, fuel;
    public int reserves, strikes, strikesMax;
    /** The share of the country's economy still working (1 at the start). */
    public float economy = 1;
    public float spent;
    public int refused;
    /** The last order refused, and why (the HUD shows it). */
    public String refusal = "";
    public int refusalSeq;

    // ------------------------------------------------------------------ the towns
    public static final byte SAFE = 0, THREAT = 1, FALLEN = 2, RETAKEN = 3, BOMBED = 4;
    /** The towns and cities watched (settlement ids), and each one's state. */
    public int[] towns = new int[0];
    public byte[] status = new byte[0];
    /** Settlement ids in the order they fell: the trail of lost ground. */
    public final List<Integer> trail = new ArrayList<Integer>();
    public int fallenNow, retakenCount, peakFallen;

    // ------------------------------------------------------------------ the people
    public long saved, lost, lostAtDay;
    public int veteransLost, fallenFighters;
    public final List<String> honour = new ArrayList<String>();
    public float trustAtDay = -1;
    public int fallenAtDay;

    // ------------------------------------------------------------------ cards
    public static final int T_FIRST = 0, T_EVAC = 1, T_QUAR = 2, T_BRIDGE = 3, T_RESERVE = 4, T_MARTIAL = 5, T_BOMB = 6, T_HOSPITAL = 7, T_CURFEW = 8;
    private static final int TYPES = 9;

    public static final class Card {
        public int id, type, place = -1, place2 = -1, arg = -1;
        public String title = "", text = "";
        public String[] opts = new String[0], effects = new String[0];
        public double at;
    }

    public Card card;
    public int nextCardId = 1;
    public double lastCardAt = -1000;
    /** Each kind of card at most once (the quarantine card once per town). */
    public final boolean[] seen = new boolean[TYPES];
    public final List<Integer> quarAsked = new ArrayList<Integer>();
    /** The decisions made, in words, in order ("Day 1: sealed Oakford with 4,000 inside"). */
    public final List<String> decisions = new ArrayList<String>();
    public int decided;

    /** Consequences that come due later: at a time, a check, what's said. */
    static final class Later {
        double at;
        int kind, place, place2;
        String text;
    }

    private static final int L_COVERUP = 0, L_EVACWAIT = 1, L_SEALED = 2, L_BRIDGE_OPEN = 3, L_RESERVE = 4, L_CALM = 5, L_BOMB = 6;
    final List<Later> later = new ArrayList<Later>();

    // ------------------------------------------------------------------ objectives and the mission
    public static final class Goal {
        public int kind, place = -1;
        public float limit;
        public double due;
        public int state; // 0 open, 1 met, 2 failed
        public String text = "";
    }

    public static final int G_HOLD = 0, G_TRUST = 1, G_LOSSES = 2;
    public final List<Goal> goals = new ArrayList<Goal>();
    /** The game has a goal of the stakes' own to win or lose (a scenario chosen, or any role but God's open sandbox). */
    public boolean mission;
    public int grade = -1;
    public String gradeWhy = "";
    /** Game seconds trust has been below the line that ends a career. */
    public float lowTrustT;
    public int resignations, riots;
    private double nextRiotCheck, nextHour, nextScan;
    public int dayReported;
    public String dayReport = "";

    // ------------------------------------------------------------------ feedback for the HUD
    public static final int FB_GOOD = 1, FB_BAD = 2;
    public int fbSeq, fbKind;
    public String fbText = "";
    public float startTrust = 70;

    // ------------------------------------------------------------------ pacing: the crisis comes in waves
    /** The next wave (0: a flare-up in another town, 1: a horde forms, 2: the final wave on the capital; 3: all came). */
    public int wave;
    public final double[] waveAt = new double[3];
    public static final String[] WAVE_NAMES = {"A second outbreak", "A horde forms", "The final wave"};
    /** Choices that change what's coming (C_*), as bits. */
    public int choices;
    static final int C_QUIET = 1, C_WARNED = 2, C_CURFEW = 4, C_TREAT = 8, C_ALLIN = 16;
    private boolean wasContained;
    private int lastResignDay;

    public Stakes(World w) {
        super(w);
    }

    @Override
    public String id() {
        return "stakes";
    }

    public static String diffName(int d) {
        return DIFF[Math.max(0, Math.min(2, d))];
    }

    /** The game is played with stakes from here on (Actions.STAKES at the start). */
    void enable(int d) {
        if (on) return;
        on = true;
        diff = Math.max(0, Math.min(2, d));
        float m = RES[diff];
        money = 60 * m;
        ammo = 80 * m;
        fuel = 100 * m;
        reserves = diff == EASY ? 6 : diff == NORMAL ? 4 : 2;
        strikesMax = strikes = diff == EASY ? 4 : diff == NORMAL ? 3 : 2;
        // zombie strength: Normal is the game as it is; Easy and Hard move the dead's speed and infection a step
        if (diff != NORMAL && w.rules.v[Rules.INFECTION] == Rules.DEFAULTS[Rules.INFECTION] && w.rules.v[Rules.Z_SPEED] == Rules.DEFAULTS[Rules.Z_SPEED]) {
            w.rules.set(Rules.INFECTION, diff == EASY ? 1 : 3);
            w.rules.set(Rules.Z_SPEED, diff == EASY ? 1 : 3);
        }
        List<Integer> t = new ArrayList<Integer>();
        for (Region.Settlement s : w.r.settlements) if (s.kind == Region.S_CITY || s.kind == Region.S_TOWN) t.add(s.id);
        towns = new int[t.size()];
        for (int k = 0; k < towns.length; k++) towns[k] = t.get(k);
        status = new byte[towns.length];
        Content.Scenario sc = w.scenario;
        mission = w.roles.role != Roles.GOD || sc != null && !"sandbox".equals(sc.id);
        startTrust = w.gov.trust;
        trustAtDay = w.gov.trust;
        dayReported = w.day();
        float pace = diff == EASY ? 1.25f : diff == NORMAL ? 1f : 0.75f;
        waveAt[0] = 600 * pace;
        waveAt[1] = 1680 * pace;
        waveAt[2] = 2880 * pace;
        makeGoals();
        if (!w.modules.contains(this)) w.modules.add(this);
    }

    private void makeGoals() {
        goals.clear();
        Region.Settlement cap = w.r.city();
        Goal g = new Goal();
        g.kind = G_HOLD;
        g.place = cap.id;
        g.due = (diff == HARD ? 3 : 2) * 1440.0;
        g.text = "Keep " + cap.name + " from falling";
        goals.add(g);
        g = new Goal();
        g.kind = G_TRUST;
        g.limit = diff == EASY ? 35 : diff == NORMAL ? 40 : 45;
        g.due = 1440.0;
        g.text = "Keep trust above " + (int) g.limit + "%";
        goals.add(g);
        g = new Goal();
        g.kind = G_LOSSES;
        g.limit = Math.max(500, w.stats.startPeople * (diff == EASY ? 0.01f : diff == NORMAL ? 0.006f : 0.004f));
        g.due = 2 * 1440.0;
        g.text = "Lose fewer than " + News.num((long) g.limit) + " people";
        goals.add(g);
    }

    // ------------------------------------------------------------------ paying for orders

    /** What an order costs, or null if it's free: {money, ammo, fuel, reserves, strikes, trust}. */
    public float[] cost(int kind, int[] i) {
        float d = diff == HARD ? 1.25f : diff == EASY ? 0.8f : 1f;
        switch (kind) {
            case Actions.STRIKE: return new float[]{5 * d, 0, 10, 0, 1, 0};
            case Actions.ARTILLERY: return new float[]{1, 12, 0, 0, 0, 0};
            case Actions.BRIDGE: return new float[]{6 * d, 0, 0, 0, 0, 0};
            case Actions.QUARANTINE: return i != null && i.length > 1 && i[1] != 0 ? new float[]{4 * d, 0, 0, 0, 0, 3} : null;
            case Actions.EVAC: return i != null && i.length > 1 && i[1] != 0 ? new float[]{6 * d, 0, 4, 0, 0, 0} : null;
            case Actions.LEVEL:
                if (i == null || i.length == 0 || i[0] <= w.gov.level) return null;
                if (i[0] >= 4) return new float[]{15 * d, 0, 0, 0, 0, 4};
                if (i[0] == 3) return new float[]{0, 0, 0, 0, 0, 8};
                return new float[]{2, 0, 0, 0, 0, 0};
            case Actions.CURFEW: return i != null && i.length > 0 && i[0] != 0 ? new float[]{2, 0, 0, 0, 0, 2} : null;
            case Actions.DEPLOY: return new float[]{1, 0, 1, 0, 0, 0};
            case Actions.REQUEST_ARMY: return new float[]{4 * d, 0, 5, 1, 0, 0};
            case Actions.FORM_ORDER: return new float[]{0, 0, 3, 0, 0, 0};
            case Actions.ENGINEER: return new float[]{5 * d, 0, 2, 0, 0, 0};
            case Actions.DEFENCE: return new float[]{3 * d, 0, 0, 0, 0, 0};
            case Actions.SQUAD: case Actions.TEMPLATE: return new float[]{2 * d, 0, 0, 0, 0, 0};
            case Actions.VEHICLE: return new float[]{1, 0, 1, 0, 0, 0};
            case Actions.AIRPORT: case Actions.FERRIES: return i != null && i.length > 0 && i[0] != 0 ? new float[]{5 * d, 0, 0, 0, 0, 0} : null;
            case Actions.CORRIDOR: return new float[]{3 * d, 0, 2, 0, 0, 0};
            case Actions.TOOL:
                if (i == null || i.length == 0) return null;
                switch (i[0]) {
                    case Arsenal.T_NUKE: return new float[]{40 * d, 0, 0, 0, 0, 20};
                    case Arsenal.T_CARPET: return new float[]{12 * d, 0, 20, 0, 2, 2};
                    case Arsenal.T_GAS: return new float[]{6 * d, 0, 0, 0, 0, 4};
                    case Arsenal.T_EMP: return new float[]{8 * d, 0, 0, 0, 0, 1};
                    case Arsenal.T_SUPPLY: return new float[]{3 * d, 0, 5, 0, 0, 0};
                    case Arsenal.T_EXTRACT: return new float[]{4 * d, 0, 8, 0, 0, 0};
                    default: return new float[]{1, 0, 0, 0, 0, 0};
                }
            default: return null;
        }
    }

    private static final String[] RES_NAMES = {"money", "shells", "fuel", "reserve units", "air strikes", "trust"};

    /** The cost in words ("$5M, 10 fuel, 1 air strike"), or "" if it's free. */
    public String costText(int kind, int[] i) {
        if (!on) return "";
        float[] c = cost(kind, i);
        if (c == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < c.length; k++) {
            if (c[k] <= 0) continue;
            if (sb.length() > 0) sb.append(", ");
            int n = Math.round(c[k]);
            if (k == 0) sb.append('$').append(n).append('M');
            else if (k == 5) sb.append(n).append("% trust");
            else if (k == 4) sb.append(n).append(n == 1 ? " air strike" : " air strikes");
            else if (k == 3) sb.append(n).append(n == 1 ? " reserve unit" : " reserve units");
            else sb.append(n).append(' ').append(RES_NAMES[k]);
        }
        return sb.toString();
    }

    /** What would stop this order, or null if it can be paid for. */
    public String lack(int kind, int[] i) {
        if (!on || free) return null;
        float[] c = cost(kind, i);
        if (c == null) return null;
        if (c[0] > 0 && money < c[0]) return "Not enough money";
        if (c[1] > 0 && ammo < c[1]) return "Out of shells";
        if (c[2] > 0 && fuel < c[2]) return "Out of fuel";
        if (c[3] > 0 && reserves < c[3]) return "No reserve units left";
        if (c[4] > 0 && strikes < c[4]) return "No air strikes left today";
        // with trust this low, officials ignore orders to seal or empty a town now and then
        if (w.gov.trust < 30 && (kind == Actions.QUARANTINE || kind == Actions.EVAC) && i != null && i.length > 1 && i[1] != 0
                && hash(w.tick, kind, i[0]) % 3 == 0)
            return "Local officials ignored the order (trust is too low)";
        return null;
    }

    /** Pays for an order (Actions.apply, before carrying it out); false if it was refused. */
    boolean pay(Director.Event e) {
        if (!on || free) return true;
        String why = lack(e.kind, e.i);
        if (why != null) {
            refused++;
            refusal = why + ": order refused";
            refusalSeq++;
            feedback(FB_BAD, refusal);
            return false;
        }
        float[] c = cost(e.kind, e.i);
        if (c == null) return true;
        money -= c[0];
        ammo -= c[1];
        fuel -= c[2];
        reserves -= (int) c[3];
        strikes -= (int) c[4];
        trust(-c[5]);
        spent += c[0];
        return true;
    }

    private void trust(float d) {
        w.gov.trust = Math.max(5, Math.min(95, w.gov.trust + d));
    }

    private static long hash(long a, long b, long c) {
        long h = a * 0x9E3779B97F4A7C15L ^ b * 0xC2B2AE3D27D4EB4FL ^ c * 0x165667B19E3779F9L;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        return h & 0x7FFFFFFFFFFFFFFFL;
    }

    void feedback(int kind, String text) {
        fbSeq++;
        fbKind = kind;
        fbText = text;
        w.fx.sound(kind == FB_BAD ? "thunder2" : "radio2", -1, -1);
    }

    // ------------------------------------------------------------------ every second

    @Override
    public void update(float dt) {
        if (!on) return;
        double t = w.time;
        if (t >= nextHour) {
            nextHour = t + 60;
            hour();
        }
        if (t >= nextScan) {
            nextScan = t + (w.strategic ? 30 : 15);
            scanTowns();
            people();
        }
        if (w.ended) {
            if (grade < 0) grade();
            return;
        }
        if (wave < 3 && w.time >= waveAt[wave]) wave();
        boolean contained = w.roles.containedAt >= 0;
        if (contained && !wasContained && wave < 3) {
            money += 10;
            trust(4);
            feedback(FB_GOOD, "Outbreak contained, for now");
            w.news.headline("The outbreak is contained, for now. Officials warn it may not be over.", -1, -1);
        }
        wasContained = contained;
        goals();
        laters();
        trustConsequences(dt);
        if (card == null && w.roles.role <= Roles.PRECINCT) cards();
        else if (card != null && t - card.at > 180) decide(card.id, card.opts.length - 1, true);
        mission();
        if (w.day() > dayReported) dayReport();
    }

    private void hour() {
        float m = RES[diff];
        float econ = economy * w.ops.income(); // (budget cuts)
        money += 2.2f * m * econ;
        ammo += 4 * m * econ;
        fuel += 5 * m * econ;
        // supplies are kept within what the depots can hold
        money = Math.min(money, 200 * m);
        ammo = Math.min(ammo, 160 * m);
        fuel = Math.min(fuel, 200 * m);
        int h = (int) (w.time / 60);
        // a new reserve unit every 12 hours while the economy can raise one
        if (h > 0 && h % 12 == 0 && economy > 0.45f && reserves < 8) reserves++;
    }

    /** The towns: fallen once zombies hold half their streets, retaken when they're down to a tenth. */
    private void scanTowns() {
        int fallen = 0;
        long held = 0, all = 0;
        for (int k = 0; k < towns.length; k++) {
            int st = towns[k];
            Region.Settlement s = w.r.settlements.get(st);
            float sh = w.roles.infestedShare(st);
            byte was = status[k];
            all += s.residents;
            if (was == BOMBED) continue;
            if (was == FALLEN) {
                if (sh < 0.1f) {
                    status[k] = RETAKEN;
                    retakenCount++;
                    w.news.headline(s.name + " has been retaken", s.cx * 16f, s.cy * 16f);
                    feedback(FB_GOOD, s.name + " retaken");
                    trust(s.kind == Region.S_CITY ? 6 : 3);
                } else fallen++;
            } else if (sh >= 0.5f && w.time > 60 && (st >= w.stats.zBySettlement.length || w.stats.zBySettlement[st] >= 100)) {
                status[k] = FALLEN;
                fallen++;
                trail.add(st);
                w.news.headline(s.name + " has fallen to the zombies", s.cx * 16f, s.cy * 16f);
                feedback(FB_BAD, s.name + " has fallen");
                trust(s.kind == Region.S_CITY ? -10 : -4);
            } else if (sh >= 0.05f) {
                if (was == SAFE) status[k] = THREAT;
            } else if (was == THREAT && sh == 0) status[k] = SAFE;
            if (status[k] != FALLEN) held += s.residents;
        }
        fallenNow = fallen;
        peakFallen = Math.max(peakFallen, fallen);
        float territory = all == 0 ? 1 : held / (float) all;
        long start = Math.max(1, w.stats.startPeople);
        float alive = 1 - Math.min(1, lost / (float) start);
        float evac = 0;
        for (boolean b : w.gov.evac) if (b) evac += 0.01f;
        float target = Math.max(0.15f, 0.25f + 0.75f * territory * alive - Math.min(0.15f, evac) - (w.gov.martialLaw() ? 0.05f : 0));
        economy += (target - economy) * 0.2f;
    }

    private void people() {
        Stats s = w.stats;
        lost = s.civDeaths + s.civTurned;
        long sv = w.strat.refugeeTotal();
        for (int k = 0; k < towns.length; k++)
            if (status[k] != SAFE && towns[k] < s.popBySettlement.length) sv += s.popBySettlement[towns[k]];
        saved = sv;
    }

    /** A fighter fell (Stats.noteFallen): veterans are mourned by name. */
    void fell(int i) {
        if (!on) return;
        fallenFighters++;
        Ents e = w.e;
        if (e.kills[i] >= 10 || e.rank[i] >= 3) {
            veteransLost++;
            String n = w.nameOf(i);
            String line = n + ", " + e.kills[i] + " zombies put down, fell on day " + w.day();
            if (honour.size() < 60) honour.add(line);
            w.news.radio("Veteran " + n + " has been killed (" + e.kills[i] + " zombies put down)", e.x[i], e.y[i], News.UNIT);
            if (veteransLost <= 12 || veteransLost % 10 == 0) feedback(FB_BAD, "Veteran lost: " + n);
            trust(-0.5f);
        }
    }

    // ------------------------------------------------------------------ objectives

    private void goals() {
        for (Goal g : goals) {
            if (g.state != 0) continue;
            boolean failed = false;
            switch (g.kind) {
                case G_HOLD: failed = statusOf(g.place) == FALLEN; break;
                case G_TRUST: failed = w.gov.trust < g.limit; break;
                case G_LOSSES: failed = lost >= g.limit; break;
            }
            if (failed) {
                g.state = 2;
                money = Math.max(0, money - 5);
                trust(-3);
                feedback(FB_BAD, "Objective failed: " + g.text);
                w.news.headline("Failed: " + g.text, -1, -1);
            } else if (w.time >= g.due) {
                g.state = 1;
                money += 12;
                trust(3);
                reserves++;
                feedback(FB_GOOD, "Objective met: " + g.text);
                w.news.radio("Objective met: " + g.text + ". $12M and a reserve unit released", -1, -1, News.COMMAND);
            }
        }
    }

    public byte statusOf(int settlement) {
        for (int k = 0; k < towns.length; k++) if (towns[k] == settlement) return status[k];
        return SAFE;
    }

    public int goalsMet() {
        int n = 0;
        for (Goal g : goals) if (g.state == 1) n++;
        return n;
    }

    // ------------------------------------------------------------------ trust

    private void trustConsequences(float dt) {
        float tr = w.gov.trust;
        if (w.time >= nextRiotCheck) {
            nextRiotCheck = w.time + 60 * (diff == HARD ? 3 : diff == NORMAL ? 4 : 6);
            int h = (int) (w.time / 60);
            if (tr < 35 && hash(w.seed, h, 7) % 3 != 0 && !w.gov.martialLaw()) {
                int st = heldTown((int) hash(w.seed, h, 5));
                if (st >= 0) {
                    Region.Settlement s = w.r.settlements.get(st);
                    riots++;
                    money = Math.max(0, money - 3);
                    economy = Math.max(0.15f, economy - 0.02f);
                    w.news.headline("Riots in " + s.name + ": people say the government has failed them", s.cx * 16f, s.cy * 16f);
                    feedback(FB_BAD, "Riots in " + s.name);
                }
            }
            if (tr < 25 && hash(w.seed, h, 11) % 2 == 0 && resignations < 6 && w.day() > lastResignDay) {
                lastResignDay = w.day();
                resignations++;
                money = Math.max(0, money - 5);
                if (reserves > 0) reserves--;
                String who = resignations % 3 == 1 ? "The health minister" : resignations % 3 == 2 ? "A state governor" : "The army's chief of staff";
                w.news.headline(who + " resigns, saying the response has lost the country's trust", -1, -1);
                feedback(FB_BAD, who + " resigns");
            }
        }
        int ro = w.roles.role;
        boolean career = ro == Roles.PRESIDENT || ro == Roles.MILITARY || ro == Roles.INCIDENT;
        if (career && tr < 15) lowTrustT += dt;
        else lowTrustT = Math.max(0, lowTrustT - dt);
        if (career && lowTrustT >= 60 && !w.ended && !w.watching) {
            String title = ro == Roles.PRESIDENT ? "Removed from office" : ro == Roles.MILITARY ? "Relieved of command" : "Replaced as incident commander";
            end(false, title, "Public trust fell to " + (int) tr + "% and stayed there. Congress, the governors and the press turned on you: "
                    + (ro == Roles.PRESIDENT ? "you were removed from office." : "someone else takes over."));
        }
    }

    /** A held town picked by a hash, the bigger the likelier (riots break out where people are). */
    private int heldTown(int h) {
        long sum = 0;
        for (int k = 0; k < towns.length; k++) if (status[k] != FALLEN && status[k] != BOMBED) sum += w.r.settlements.get(towns[k]).residents;
        if (sum <= 0) return -1;
        long pick = (h & 0x7FFFFFFF) % sum;
        for (int k = 0; k < towns.length; k++) {
            if (status[k] == FALLEN || status[k] == BOMBED) continue;
            pick -= w.r.settlements.get(towns[k]).residents;
            if (pick < 0) return towns[k];
        }
        return -1;
    }

    private int biggestHeld() {
        int best = -1, bp = -1;
        for (int k = 0; k < towns.length; k++) {
            if (status[k] == FALLEN || status[k] == BOMBED) continue;
            int r = w.r.settlements.get(towns[k]).residents;
            if (r > bp) {
                bp = r;
                best = towns[k];
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ the mission

    private void mission() {
        if (!mission || w.ended || w.watching) return;
        String og = w.roles.goal();
        boolean ownGoal = og != null && og.length() > 0;
        if (ownGoal) {
            // a campaign has its goal; the stakes add the fail state of the capital falling for the leaders
            int ro = w.roles.role;
            if ((ro == Roles.PRESIDENT || ro == Roles.MILITARY) && statusOf(w.r.city().id) == FALLEN)
                end(false, "The capital has fallen", w.r.city().name + " is in the hands of the zombies. The government has fled and you with it.");
            return;
        }
        if (w.roles.containedAt > waveAt[2] && wave >= 3) {
            end(true, "Outbreak contained", "Every zombie is down and no one bitten is left to turn. " + News.num(lost) + " people were lost.");
            return;
        }
        if (fallenNow >= FALL_LIMIT[diff]) {
            end(false, "Too much ground lost", fallenNow + " towns and cities have fallen to the zombies. The country is breaking apart.");
            return;
        }
        if (statusOf(w.r.city().id) == FALLEN) {
            end(false, "The capital has fallen", w.r.city().name + " is in the hands of the zombies.");
            return;
        }
        if (w.time >= MISSION_DAYS[diff] * 1440.0) {
            if (fallenNow <= FALL_LIMIT[diff] / 2) end(true, "You held the country", "After " + MISSION_DAYS[diff] + " days zombies still walk, but most towns stand. " + News.num(lost) + " people were lost.");
            else end(false, "Out of time", "After " + MISSION_DAYS[diff] + " days the outbreak still grows and " + fallenNow + " towns have fallen.");
        }
    }

    /** The crisis in waves: bigger after bad choices (and on Hard), smaller after good ones (and on Easy). */
    private void wave() {
        int k = wave++;
        float m = diff == EASY ? 0.6f : diff == NORMAL ? 1f : 1.6f;
        if ((choices & C_QUIET) != 0) m *= 1.5f;
        if ((choices & C_CURFEW) != 0) m *= 0.75f;
        if ((choices & C_TREAT) != 0) m *= 1.2f;
        if ((choices & C_ALLIN) != 0) m *= 0.8f;
        Region.Settlement cap = w.r.city();
        if (k == 0) {
            // an infected traveller: another town, away from the first
            int st = pickTown((int) hash(w.seed, 17, 0), false);
            if (st < 0) return;
            Region.Settlement s = w.r.settlements.get(st);
            int n = Math.round(350 * m);
            horde(s, s, 0.15f, n);
            w.news.headline("A second outbreak: zombies in " + s.name + ", far from the first" + ((choices & C_QUIET) != 0 ? ". Nobody there had been warned." : ""), s.cx * 16f, s.cy * 16f);
            feedback(FB_BAD, "A second outbreak in " + s.name);
        } else if (k == 1) {
            int st = pickTown((int) hash(w.seed, 23, 1), true);
            if (st < 0) return;
            Region.Settlement s = w.r.settlements.get(st);
            int n = Math.round(3500 * m);
            horde(s, cap, -0.25f, n);
            w.news.headline("A horde of " + News.num(n) + " zombies has formed near " + s.name, s.cx * 16f, s.cy * 16f);
            feedback(FB_BAD, "A horde forms near " + s.name);
        } else {
            int n = Math.round(9000 * m);
            int a = pickTown((int) hash(w.seed, 29, 2), true), b = pickTown((int) hash(w.seed, 31, 3), true);
            if (a >= 0) horde(w.r.settlements.get(a), cap, 0.3f, n / 2);
            if (b >= 0) horde(w.r.settlements.get(b), cap, 0.3f, n - n / 2);
            w.news.headline("The final wave: " + News.num(n) + " zombies are marching on " + cap.name, cap.cx * 16f, cap.cy * 16f);
            feedback(FB_BAD, "The final wave marches on " + cap.name);
        }
    }

    /** A horde of n: from town s, part of the way (f) towards t (negative: away from it), on open ground. */
    private void horde(Region.Settlement s, Region.Settlement t, float f, int n) {
        float x = s.cx * 16f + (t.cx - s.cx) * 16f * f, y = s.cy * 16f + (t.cy - s.cy) * 16f * f;
        if (s == t) x += s.radius * 16f * 0.5f;
        x = Math.max(64, Math.min(w.r.px() - 64, x));
        y = Math.max(64, Math.min(w.r.px() - 64, y));
        float[] p = w.r.openGroundNear(x, y, true);
        if (p != null) {
            x = p[0];
            y = p[1];
        }
        free = true;
        try {
            Actions.scripted(w, Actions.HORDE, new float[]{x, y}, new int[]{n}, null);
        } finally {
            free = false;
        }
    }

    /** A town not fallen and not the capital, picked by a hash; far: of the half furthest from the capital. */
    private int pickTown(int h, boolean far) {
        Region.Settlement cap = w.r.city();
        List<Integer> c = new ArrayList<Integer>();
        float maxD = 0;
        for (int st : towns) {
            Region.Settlement s = w.r.settlements.get(st);
            maxD = Math.max(maxD, Math.abs(s.cx - cap.cx) + Math.abs(s.cy - cap.cy));
        }
        for (int k = 0; k < towns.length; k++) {
            Region.Settlement s = w.r.settlements.get(towns[k]);
            if (s.capital || status[k] == FALLEN || status[k] == BOMBED) continue;
            float d = Math.abs(s.cx - cap.cx) + Math.abs(s.cy - cap.cy);
            if (far && d < maxD * 0.5f) continue;
            if (!far && status[k] != SAFE) continue;
            c.add(towns[k]);
        }
        return c.isEmpty() ? -1 : c.get(Math.abs(h) % c.size());
    }

    /** Days the mission runs (with no campaign goal of its own). */
    public int missionDays() {
        return MISSION_DAYS[diff];
    }

    public int fallLimit() {
        return FALL_LIMIT[diff];
    }

    void end(boolean win, String title, String text) {
        w.ended = true;
        w.won = win;
        w.endTitle = title;
        w.endText = text;
        feedback(win ? FB_GOOD : FB_BAD, title);
        grade();
    }

    /** The final grade, 0-4 (A to F) and why. */
    void grade() {
        int s = score();
        grade = s >= 85 ? 0 : s >= 70 ? 1 : s >= 55 ? 2 : s >= 40 ? 3 : 4;
        if (w.ended && !w.won && grade < 2) grade = 2;
        gradeWhy = "Score " + s + " of 100";
    }

    /** 0-100: lives kept, ground held, trust, objectives, a win. */
    public int score() {
        long start = Math.max(1, w.stats.startPeople);
        float alive = 1 - Math.min(1, lost * 50f / start); // losing 2% of the country scores nothing here
        float ground = towns.length == 0 ? 1 : 1 - Math.min(1, fallenNow / (float) Math.max(1, FALL_LIMIT[diff]));
        float tr = w.gov.trust / 100f;
        float obj = goals.isEmpty() ? 0.5f : goalsMet() / (float) goals.size();
        float s = 35 * alive + 25 * ground + 20 * tr + 15 * obj + (w.ended && w.won ? 10 : 0) - Math.min(10, veteransLost);
        return Math.max(0, Math.min(100, Math.round(s)));
    }

    public static String letter(int g) {
        return g < 0 ? "-" : "ABCDF".substring(g, g + 1);
    }

    private void dayReport() {
        int d = w.day() - 1;
        dayReported = w.day();
        long lostToday = lost - lostAtDay;
        lostAtDay = lost;
        int fellToday = fallenNow - fallenAtDay;
        fallenAtDay = fallenNow;
        float dTrust = w.gov.trust - trustAtDay;
        trustAtDay = w.gov.trust;
        int s = score();
        String g = letter(s >= 85 ? 0 : s >= 70 ? 1 : s >= 55 ? 2 : s >= 40 ? 3 : 4);
        StringBuilder sb = new StringBuilder("Day " + d + " report: " + g + ". ");
        sb.append(News.num(lostToday)).append(lostToday == 1 ? " person lost" : " people lost");
        if (fellToday > 0) sb.append(", ").append(fellToday).append(fellToday == 1 ? " town fell" : " towns fell");
        else if (fellToday < 0) sb.append(", ").append(-fellToday).append(" retaken");
        sb.append(", trust ").append(dTrust >= 0 ? "up " : "down ").append(Math.abs(Math.round(dTrust))).append('.');
        dayReport = sb.toString();
        strikes = strikesMax;
        w.news.headline(dayReport, -1, -1);
        feedback(fellToday <= 0 && dTrust >= -2 ? FB_GOOD : FB_BAD, dayReport);
    }

    // ------------------------------------------------------------------ decision cards

    private float gap() {
        return GAP[diff];
    }

    private void cards() {
        double t = w.time;
        int z = w.totalZombies();
        // the first hour: small calls to make straight away, a few minutes apart
        if (seen[T_FIRST] && t - lastCardAt > 15 && z > 0) {
            int st = worstTown();
            if (!seen[T_HOSPITAL] && t > 25 && st >= 0) {
                Region.Settlement s = w.r.settlements.get(st);
                Card c = newCard(T_HOSPITAL, st);
                c.title = "Bitten patients in " + s.name;
                c.text = "Ambulances are bringing bitten people to the hospital in " + s.name + ". Some of them have died and got up again. Doctors want to keep treating everyone.";
                c.opts = new String[]{"Turn the bitten away", "Keep treating them"};
                c.effects = new String[]{"$3M, trust down 3. The hospital stays clean; the bitten turn where they are.",
                        "Free, trust up 2. If the bitten turn inside, the hospital could fall."};
                post(c);
                return;
            }
            if (!seen[T_CURFEW] && t > 50 && !w.gov.curfew && st >= 0) {
                Region.Settlement s = w.r.settlements.get(st);
                Card c = newCard(T_CURFEW, st);
                c.title = "Keep people indoors?";
                c.text = "Zombies are on the streets of " + s.name + ". Shops, schools and offices are still open. A curfew empties the streets and costs the economy.";
                c.opts = new String[]{"Order a curfew", "Keep life normal"};
                c.effects = new String[]{"$2M, trust down 2, the economy slows. Fewer people meet the zombies.",
                        "Free. The economy keeps going; people stay out in the open."};
                post(c);
                return;
            }
        }
        if (t - lastCardAt < gap() && seen[T_FIRST]) return;
        // the first reports: something to decide straight away
        if (!seen[T_FIRST]) {
            if (z > 0 && t > 8) {
                int st = worstTown();
                Card c = newCard(T_FIRST, st);
                String where = st >= 0 ? w.r.settlements.get(st).name : "the countryside";
                c.title = "First reports from " + where;
                c.text = "People are attacking others in the street in " + where + ". The police say the attackers don't stop when shot. What do you do?";
                c.opts = new String[]{"Send everything now", "Warn the public", "Keep it quiet"};
                c.effects = new String[]{"$6M. The nearest army unit goes in and the alert goes up. Best chance to stop it early.",
                        "$2M. Trust up, people leave early, the economy takes a small hit.",
                        "Free. The police handle it alone. If it gets out, people will learn you hid it."};
                post(c);
            }
            return;
        }
        // evacuate early or late
        if (!seen[T_EVAC] && t > 90) {
            int st = worstTown();
            if (st >= 0 && !w.gov.evacuating(st) && st < w.stats.zBySettlement.length && w.stats.zBySettlement[st] >= 20) {
                Region.Settlement s = w.r.settlements.get(st);
                Card c = newCard(T_EVAC, st);
                c.title = "Evacuate " + s.name + "?";
                c.text = "Zombies are in " + s.name + ". Moving " + News.num(pop(st)) + " people out now is expensive and empties the shops and factories. Waiting is cheap, until it isn't.";
                c.opts = new String[]{"Evacuate now", "Wait and see"};
                c.effects = new String[]{"$10M and 6 fuel. The economy shrinks. Fewer trapped if the town falls.",
                        "Free. If the town is overrun in the next hours, the blame is yours."};
                post(c);
                return;
            }
        }
        // quarantine a town with healthy people inside
        for (int k = 0; k < towns.length; k++) {
            int st = towns[k];
            if (status[k] != THREAT || quarAsked.contains(st) || w.roles.quarantined(st) || quarAsked.size() >= 4) continue;
            Region.Settlement s = w.r.settlements.get(st);
            Card c = newCard(T_QUAR, st);
            quarAsked.add(st);
            c.title = "Seal off " + s.name + "?";
            c.text = "Zombies are spreading in " + s.name + ". About " + News.num(pop(st)) + " healthy people are still inside. Sealing it keeps the infection in, and them with it.";
            c.opts = new String[]{"Seal it now", "Get people out first", "Leave it open"};
            c.effects = new String[]{"$4M, trust down 6. Checkpoints turn everyone back.",
                    "$8M. Evacuate, then seal. Some bitten may get out with them.",
                    "Free. People come and go, and so does the infection."};
            post(c);
            return;
        }
        // the last reserve: the capital or a town
        if (!seen[T_RESERVE] && reserves >= 1 && reserves <= 2) {
            int cap = w.r.city().id, other = -1;
            if (statusOf(cap) == THREAT || statusOf(cap) == SAFE && w.time > 600) {
                for (int k = 0; k < towns.length; k++) if (status[k] == THREAT && towns[k] != cap) other = towns[k];
                if (other >= 0) {
                    Region.Settlement cs = w.r.settlements.get(cap), os = w.r.settlements.get(other);
                    Card c = newCard(T_RESERVE, cap);
                    c.place2 = other;
                    c.title = "Your last reserve";
                    c.text = "One reserve unit is ready to move. " + cs.name + " wants it to protect the government. " + os.name + " is fighting for its life now.";
                    c.opts = new String[]{"Send it to " + cs.name, "Send it to " + os.name};
                    c.effects = new String[]{"The capital is safer. " + os.name + " is on its own.",
                            os.name + " gets help now. The capital is thinner if zombies come."};
                    post(c);
                    return;
                }
            }
        }
        // martial law or trust
        if (!seen[T_MARTIAL] && w.gov.trust < 42 && w.gov.level < 3) {
            Card c = newCard(T_MARTIAL, biggestHeld());
            c.title = "Order is breaking down";
            c.text = "Trust has fallen to " + (int) w.gov.trust + "%. People are ignoring the curfew and looting. The army offers to take control of the streets.";
            c.opts = new String[]{"Declare martial law", "Appeal for calm", "Do nothing"};
            c.effects = new String[]{"Streets enforced, riots stop. Trust down 8, the economy slows.",
                    "$10M on aid and a speech. Trust up 6 if it works.",
                    "Free. Riots will spread while trust stays low."};
            post(c);
            return;
        }
        // a bridge with refugees on it and zombies behind them
        if (!seen[T_BRIDGE]) {
            int[] b = bridgeCrisis();
            if (b != null) {
                Card c = newCard(T_BRIDGE, b[2]);
                c.arg = b[0];
                c.place2 = b[1];
                String where = b[2] >= 0 ? w.r.settlements.get(b[2]).name : "the river";
                c.title = "Blow the bridge at " + where + "?";
                c.text = "A horde of " + News.num(b[3]) + " zombies is heading for the bridge at " + where + ". Refugees are still crossing. Blowing it now stops the horde and kills the people on it.";
                c.opts = new String[]{"Blow it now", "Hold it open"};
                c.effects = new String[]{"$6M. The horde is stopped at the river. Refugees on the bridge die. Trust down.",
                        "Free. The refugees cross, and the horde may cross behind them."};
                post(c);
                return;
            }
        }
        // the bomb: at the extreme
        if (!seen[T_BOMB] && fallenNow >= Math.max(2, FALL_LIMIT[diff] - 2)) {
            int st = worstFallen();
            if (st >= 0) {
                Region.Settlement s = w.r.settlements.get(st);
                Card c = newCard(T_BOMB, st);
                c.title = "The last resort";
                c.text = "The generals ask to use a nuclear weapon on " + s.name + ", which has fallen. It would wipe out the zombies there, and everyone still hiding inside, about " + News.num(pop(st)) + " people.";
                c.opts = new String[]{"Use it", "Never"};
                c.effects = new String[]{"Zombies there are gone. Everyone there dies. Trust collapses, the world turns on you.",
                        "The fallen town stays fallen until you retake it."};
                post(c);
            }
        }
    }

    private Card newCard(int type, int place) {
        Card c = new Card();
        c.id = nextCardId++;
        c.type = type;
        c.place = place;
        c.at = w.time;
        return c;
    }

    private void post(Card c) {
        card = c;
        seen[c.type] = true;
        lastCardAt = w.time;
        fbSeq++;
        fbKind = FB_BAD;
        fbText = c.title;
    }

    private int pop(int st) {
        if (st < 0) return 0;
        int p = st < w.stats.popBySettlement.length ? w.stats.popBySettlement[st] : 0;
        return p > 0 ? p : w.r.settlements.get(st).residents;
    }

    /** The town with the most zombies (or nearest the first of them), or -1. */
    private int worstTown() {
        int best = -1;
        int bz = 0;
        for (int st : towns) {
            int z = st < w.stats.zBySettlement.length ? w.stats.zBySettlement[st] : 0;
            if (z > bz) {
                bz = z;
                best = st;
            }
        }
        if (best >= 0) return best;
        // before the first count: the town nearest the outbreak
        float ox = Setup.originX, oy = Setup.originY;
        for (int i = 0; i < w.e.top && ox <= 0; i++)
            if (w.e.loc[i] == Ents.FREE && w.e.kind[i] == Ents.ZOMBIE) {
                ox = w.e.x[i];
                oy = w.e.y[i];
            }
        float bd = Float.MAX_VALUE;
        for (int st : towns) {
            Region.Settlement s = w.r.settlements.get(st);
            float dx = s.cx * 16f - ox, dy = s.cy * 16f - oy, d = dx * dx + dy * dy;
            if (d < bd) {
                bd = d;
                best = st;
            }
        }
        return best;
    }

    private int worstFallen() {
        int best = -1, bp = -1;
        for (int k = 0; k < towns.length; k++) {
            if (status[k] != FALLEN || towns[k] == w.r.city().id) continue;
            int r = w.r.settlements.get(towns[k]).residents;
            if (r > bp) {
                bp = r;
                best = towns[k];
            }
        }
        return best;
    }

    /** {bridge edge, column index, nearest town, horde size} for a horde near a bridge refugees are on, or null. */
    private int[] bridgeCrisis() {
        RoadGraph g = w.r.roads;
        List<Strategic.Horde> hs = w.strat.hordes;
        for (Strategic.Horde h : hs) {
            if (!h.alive || h.count < 200) continue;
            for (int e = 0; e < g.edgeCount; e++) {
                if (!g.ebridge[e] || !g.ealive[e]) continue;
                float mx = (g.nx[g.ea[e]] + g.nx[g.eb[e]]) / 2, my = (g.ny[g.ea[e]] + g.ny[g.eb[e]]) / 2;
                if (Math.abs(mx - h.x) + Math.abs(my - h.y) > 2400) continue;
                for (int c = 0; c < w.strat.columns.size(); c++) {
                    Strategic.Column col = w.strat.columns.get(c);
                    if (!col.alive || col.count < 20) continue;
                    if (Math.abs(col.x - mx) + Math.abs(col.y - my) < 1800) return new int[]{e, c, nearestTown(mx, my), h.count};
                }
            }
        }
        return null;
    }

    private int nearestTown(float x, float y) {
        int best = -1;
        float bd = Float.MAX_VALUE;
        for (Region.Settlement s : w.r.settlements) {
            if (s.kind > Region.S_VILLAGE) continue;
            float dx = s.cx * 16f - x, dy = s.cy * 16f - y, d = dx * dx + dy * dy;
            if (d < bd) {
                bd = d;
                best = s.id;
            }
        }
        return best;
    }

    /** The player answered a card (Actions.DECIDE); or the time to answer ran out (auto: the last choice). */
    Object decide(int id, int opt, boolean auto) {
        Card c = card;
        if (c == null || c.id != id || opt < 0 || opt >= c.opts.length) return Boolean.FALSE;
        card = null;
        decided++;
        String where = c.place >= 0 ? w.r.settlements.get(c.place).name : "";
        float px = c.place >= 0 ? w.r.settlements.get(c.place).cx * 16f : -1, py = c.place >= 0 ? w.r.settlements.get(c.place).cy * 16f : -1;
        String said;
        free = true;
        try {
            switch (c.type) {
                case T_FIRST:
                    if (opt == 0) {
                        money -= 6;
                        if (c.place >= 0) Actions.scripted(w, Actions.REQUEST_ARMY, null, new int[]{c.place}, null);
                        if (w.gov.level < 1) w.gov.raiseTo(1);
                        choices |= C_ALLIN;
                        said = "sent everything to " + where + " at once";
                    } else if (opt == 1) {
                        money -= 2;
                        trust(5);
                        economy = Math.max(0.15f, economy - 0.03f);
                        w.rules.set(Rules.FLEE, 1);
                        w.news.headline("The government warns of a dangerous outbreak in " + where + ". Stay indoors, leave if told to.", px, py);
                        choices |= C_WARNED;
                        said = "warned the public about " + where;
                    } else {
                        later(L_COVERUP, 1440, c.place, -1, null);
                        w.gov.heldT = 360;
                        w.gov.heldLevel = 0;
                        w.gov.heldNat = 1e9f;
                        choices |= C_QUIET;
                        said = "kept the attacks in " + where + " quiet";
                    }
                    break;
                case T_EVAC:
                    if (opt == 0) {
                        money -= 10;
                        fuel -= 6;
                        economy = Math.max(0.15f, economy - 0.04f);
                        w.gov.setEvac(c.place, true);
                        said = "evacuated " + where + " early";
                    } else {
                        later(L_EVACWAIT, 480, c.place, -1, null);
                        said = "waited before evacuating " + where;
                    }
                    break;
                case T_QUAR:
                    if (opt == 0) {
                        money -= 4;
                        trust(-6);
                        quarantine(c.place);
                        later(L_SEALED, 1440, c.place, pop(c.place), null);
                        said = "sealed " + where + " with " + News.num(pop(c.place)) + " healthy people inside";
                    } else if (opt == 1) {
                        money -= 8;
                        w.gov.setEvac(c.place, true);
                        later(L_SEALED, 240, c.place, -2, null);
                        said = "evacuated " + where + " before sealing it";
                    } else said = "left " + where + " open";
                    break;
                case T_RESERVE: {
                    int to = opt == 0 ? c.place : c.place2, not = opt == 0 ? c.place2 : c.place;
                    if (reserves > 0) reserves--;
                    Actions.scripted(w, Actions.REQUEST_ARMY, null, new int[]{to}, null);
                    later(L_RESERVE, 720, not, to, null);
                    said = "sent the last reserve to " + w.r.settlements.get(to).name + ", not " + w.r.settlements.get(not).name;
                    break;
                }
                case T_MARTIAL:
                    if (opt == 0) {
                        w.gov.raiseTo(3);
                        trust(-8);
                        nextRiotCheck = w.time + 1440;
                        said = "declared martial law";
                    } else if (opt == 1) {
                        money -= 10;
                        later(L_CALM, 240, -1, -1, null);
                        said = "appealed for calm";
                    } else said = "did nothing as order broke down";
                    break;
                case T_BRIDGE:
                    if (opt == 0) {
                        money -= 6;
                        w.strat.blowBridge(c.arg, true);
                        int killed = 0;
                        if (c.place2 >= 0 && c.place2 < w.strat.columns.size()) {
                            Strategic.Column col = w.strat.columns.get(c.place2);
                            killed = col.count / 3;
                            col.count -= killed;
                            w.stats.civDeaths += killed;
                            w.stats.civTurned += 0;
                        }
                        trust(-7);
                        w.news.headline("Bridge at " + where + " blown with refugees still crossing: " + News.num(killed) + " feared dead", px, py);
                        said = "blew the bridge at " + where + " with refugees on it";
                    } else {
                        later(L_BRIDGE_OPEN, 360, c.place, -1, null);
                        said = "kept the bridge at " + where + " open for the refugees";
                    }
                    break;
                case T_HOSPITAL:
                    if (opt == 0) {
                        money -= 3;
                        trust(-3);
                        w.services.setAdmitBitten(c.place, false, true);
                        said = "turned the bitten away from the hospital in " + where;
                    } else {
                        trust(2);
                        choices |= C_TREAT;
                        said = "kept treating the bitten in " + where;
                    }
                    break;
                case T_CURFEW:
                    if (opt == 0) {
                        money -= 2;
                        trust(-2);
                        economy = Math.max(0.15f, economy - 0.03f);
                        w.gov.setCurfew(true);
                        choices |= C_CURFEW;
                        said = "ordered a curfew";
                    } else said = "kept life normal while zombies walked in " + where;
                    break;
                case T_BOMB:
                    if (opt == 0) {
                        bomb(c.place);
                        said = "used a nuclear weapon on " + where;
                    } else said = "refused to use the bomb on " + where;
                    break;
                default:
                    said = "decided";
            }
        } finally {
            free = false;
        }
        money = Math.max(0, money);
        fuel = Math.max(0, fuel);
        decisions.add("Day " + w.day() + ": " + (auto ? "(no answer) " : "") + said);
        w.news.radio("Your decision: " + said, px, py, News.COMMAND);
        return Boolean.TRUE;
    }

    private void quarantine(int st) {
        if (st < 0 || st >= w.roles.quarantine.length) return;
        w.roles.quarantine[st] = true;
        w.command.setQuarantine(st, true);
    }

    private void bomb(int st) {
        Region.Settlement s = w.r.settlements.get(st);
        Tools.clear(w, Tools.CLEAR_TOWN, st);
        Sectors sec = w.sec;
        long killed = 0;
        for (int k = 0; k < sec.n; k++)
            if (sec.settlement[k] == st && sec.popIn[k] > 0) {
                killed += sec.popIn[k];
                sec.popIn[k] = 0;
            }
        w.stats.civDeaths += (int) Math.min(Integer.MAX_VALUE / 2, killed);
        Tools.erase(w, s.cx * 16f, s.cy * 16f, s.radius * 16f + 200);
        for (int k = 0; k < towns.length; k++) if (towns[k] == st) status[k] = BOMBED;
        trust(-35);
        economy = Math.max(0.15f, economy - 0.15f);
        w.news.headline("Nuclear weapon used on " + s.name + ". The world condemns it. " + News.num(killed) + " were still inside.", s.cx * 16f, s.cy * 16f);
        feedback(FB_BAD, s.name + " destroyed");
        later(L_BOMB, 1440, st, -1, null);
    }

    private void later(int kind, float after, int place, int place2, String text) {
        Later l = new Later();
        l.at = w.time + after;
        l.kind = kind;
        l.place = place;
        l.place2 = place2;
        l.text = text == null ? "" : text;
        later.add(l);
    }

    /** Consequences coming due: each refers back to the decision that set it up. */
    private void laters() {
        for (int k = 0; k < later.size(); k++) {
            Later l = later.get(k);
            if (w.time < l.at) continue;
            later.remove(k--);
            String where = l.place >= 0 ? w.r.settlements.get(l.place).name : "";
            float px = l.place >= 0 ? w.r.settlements.get(l.place).cx * 16f : -1, py = l.place >= 0 ? w.r.settlements.get(l.place).cy * 16f : -1;
            switch (l.kind) {
                case L_COVERUP:
                    if (w.totalZombies() > 50) {
                        trust(-12);
                        w.news.headline("Leaked papers: the government knew about " + where + " a day ago and kept it quiet", px, py);
                        feedback(FB_BAD, "Your cover-up of " + where + " came out");
                        decisions.add("Day " + w.day() + ": the cover-up of " + where + " came out (trust down 12)");
                    } else {
                        trust(2);
                        w.news.radio("The trouble in " + where + " passed quietly, as you hoped", px, py, News.COMMAND);
                    }
                    break;
                case L_EVACWAIT:
                    if (statusOf(l.place) == FALLEN || statusOf(l.place) == THREAT && w.roles.infestedShare(l.place) > 0.25f) {
                        trust(-8);
                        w.news.headline("Too late: families trapped in " + where + " ask why no one told them to leave", px, py);
                        feedback(FB_BAD, "You waited too long to evacuate " + where);
                    } else {
                        trust(3);
                        money += 4;
                        w.news.radio("Waiting paid off: " + where + " held without an evacuation", px, py, News.COMMAND);
                        feedback(FB_GOOD, "Waiting on " + where + " paid off");
                    }
                    break;
                case L_SEALED:
                    if (l.place2 == -2) {
                        // the evacuation is done: now seal it
                        quarantine(l.place);
                        w.news.radio(where + " is sealed now its people are out", px, py, News.COMMAND);
                    } else if (statusOf(l.place) == FALLEN) {
                        trust(-6);
                        w.news.headline("The families you sealed inside " + where + " are gone. Relatives blame the government.", px, py);
                        feedback(FB_BAD, "The people sealed in " + where + " were lost");
                    } else {
                        trust(4);
                        w.news.headline("The quarantine of " + where + " held. The infection didn't get out.", px, py);
                        feedback(FB_GOOD, "The quarantine of " + where + " held");
                    }
                    break;
                case L_BRIDGE_OPEN:
                    if (fallenNow > fallenAtDay || w.strat.hordeTotal() > 0) {
                        trust(-3);
                        w.news.headline("The horde crossed the bridge at " + where + " behind the refugees", px, py);
                        feedback(FB_BAD, "The horde crossed at " + where);
                    } else {
                        trust(4);
                        w.news.radio("The refugees from " + where + " crossed safely", px, py, News.COMMAND);
                        feedback(FB_GOOD, "Refugees crossed safely at " + where);
                    }
                    break;
                case L_RESERVE: {
                    String to = l.place2 >= 0 ? w.r.settlements.get(l.place2).name : "";
                    if (statusOf(l.place) == FALLEN) {
                        trust(-5);
                        w.news.headline(where + " fell while the last reserve went to " + to, px, py);
                        feedback(FB_BAD, where + " fell without the reserve");
                    } else {
                        trust(2);
                        w.news.radio(where + " held on without the reserve", px, py, News.COMMAND);
                    }
                    break;
                }
                case L_CALM:
                    if (hash(w.seed, (long) w.time, 3) % 3 != 0 || w.gov.trust > 35) {
                        trust(6);
                        w.news.headline("The President's appeal for calm is working: the streets are quieter", -1, -1);
                        feedback(FB_GOOD, "Your appeal for calm worked");
                    } else {
                        trust(-2);
                        w.news.headline("The appeal for calm falls flat", -1, -1);
                        feedback(FB_BAD, "The appeal for calm failed");
                    }
                    break;
                case L_BOMB:
                    trust(-5);
                    economy = Math.max(0.15f, economy - 0.05f);
                    w.news.headline("A day after " + where + ": allies cut aid, protests in every city", px, py);
                    break;
            }
        }
    }

    // ------------------------------------------------------------------ drawing: the towns' state and the lost ground

    @Override
    public void draw(Gfx g, Camera cam, WorldView view) {
        if (!on || cam.zoom > 0.25f) return;
        float d = cam.dp;
        // the trail of lost ground, in the order the towns fell
        for (int k = 1; k < trail.size(); k++) {
            Region.Settlement a = w.r.settlements.get(trail.get(k - 1)), b = w.r.settlements.get(trail.get(k));
            g.color(0x90801010);
            g.line(cam.toScreenX(a.cx * 16f), cam.toScreenY(a.cy * 16f), cam.toScreenX(b.cx * 16f), cam.toScreenY(b.cy * 16f), 3 * d);
        }
        for (int k = 0; k < towns.length; k++) {
            if (status[k] == SAFE) continue;
            Region.Settlement s = w.r.settlements.get(towns[k]);
            float x = cam.toScreenX(s.cx * 16f), y = cam.toScreenY(s.cy * 16f);
            float r = Math.max(7 * d, s.radius * 16f * cam.zoom * 0.6f);
            int col = status[k] == THREAT ? 0xFFFFB030 : status[k] == FALLEN ? 0xFFE0302A : status[k] == RETAKEN ? 0xFF50D070 : 0xFF909090;
            g.color(MapPainter.alpha(col, 0.22f));
            g.fillCircle(x, y, r);
            g.color(col);
            g.strokeCircle(x, y, r, 2.2f * d);
            if (status[k] == FALLEN || status[k] == BOMBED) {
                float q = r * 0.45f;
                g.line(x - q, y - q, x + q, y + q, 2.2f * d);
                g.line(x - q, y + q, x + q, y - q, 2.2f * d);
            }
        }
    }

    // ------------------------------------------------------------------ the HUD's words

    /** The resources in one line for the HUD. */
    public String resourceLine() {
        return "$" + (int) money + "M  · Fuel " + (int) fuel + " · Shells " + (int) ammo + " · Reserves " + reserves + " · Air " + strikes + "/" + strikesMax;
    }

    public int towns(byte st) {
        int n = 0;
        for (byte b : status) if (b == st) n++;
        return n;
    }

    /** Towns not fallen, of all watched, as a share (0..1). */
    public float territory() {
        return towns.length == 0 ? 1 : 1 - (fallenNow + towns(BOMBED)) / (float) towns.length;
    }

    // ------------------------------------------------------------------ saving

    @Override
    public void save(DataOutputStream o) throws IOException {
        o.writeInt(1);
        o.writeBoolean(on);
        o.writeInt(diff);
        o.writeFloat(money);
        o.writeFloat(ammo);
        o.writeFloat(fuel);
        o.writeInt(reserves);
        o.writeInt(strikes);
        o.writeInt(strikesMax);
        o.writeFloat(economy);
        o.writeFloat(spent);
        o.writeInt(refused);
        o.writeUTF(refusal);
        o.writeInt(towns.length);
        for (int k = 0; k < towns.length; k++) {
            o.writeInt(towns[k]);
            o.writeByte(status[k]);
        }
        o.writeInt(trail.size());
        for (int t : trail) o.writeInt(t);
        o.writeInt(fallenNow);
        o.writeInt(retakenCount);
        o.writeInt(peakFallen);
        o.writeLong(saved);
        o.writeLong(lost);
        o.writeLong(lostAtDay);
        o.writeInt(veteransLost);
        o.writeInt(fallenFighters);
        strings(o, honour);
        o.writeFloat(trustAtDay);
        o.writeInt(fallenAtDay);
        o.writeBoolean(card != null);
        if (card != null) {
            o.writeInt(card.id);
            o.writeInt(card.type);
            o.writeInt(card.place);
            o.writeInt(card.place2);
            o.writeInt(card.arg);
            o.writeUTF(card.title);
            o.writeUTF(card.text);
            o.writeInt(card.opts.length);
            for (int k = 0; k < card.opts.length; k++) {
                o.writeUTF(card.opts[k]);
                o.writeUTF(card.effects[k]);
            }
            o.writeDouble(card.at);
        }
        o.writeInt(nextCardId);
        o.writeDouble(lastCardAt);
        for (boolean b : seen) o.writeBoolean(b);
        o.writeInt(quarAsked.size());
        for (int q : quarAsked) o.writeInt(q);
        strings(o, decisions);
        o.writeInt(decided);
        o.writeInt(later.size());
        for (Later l : later) {
            o.writeDouble(l.at);
            o.writeInt(l.kind);
            o.writeInt(l.place);
            o.writeInt(l.place2);
            o.writeUTF(l.text);
        }
        o.writeInt(goals.size());
        for (Goal g : goals) {
            o.writeInt(g.kind);
            o.writeInt(g.place);
            o.writeFloat(g.limit);
            o.writeDouble(g.due);
            o.writeInt(g.state);
            o.writeUTF(g.text);
        }
        o.writeBoolean(mission);
        o.writeInt(grade);
        o.writeUTF(gradeWhy);
        o.writeFloat(lowTrustT);
        o.writeInt(resignations);
        o.writeInt(riots);
        o.writeDouble(nextRiotCheck);
        o.writeDouble(nextHour);
        o.writeDouble(nextScan);
        o.writeInt(dayReported);
        o.writeUTF(dayReport);
        o.writeFloat(startTrust);
        o.writeInt(wave);
        for (double d : waveAt) o.writeDouble(d);
        o.writeInt(choices);
        o.writeBoolean(wasContained);
        o.writeInt(lastResignDay);
    }

    @Override
    public void load(DataInputStream in) throws IOException {
        in.readInt();
        on = in.readBoolean();
        diff = in.readInt();
        money = in.readFloat();
        ammo = in.readFloat();
        fuel = in.readFloat();
        reserves = in.readInt();
        strikes = in.readInt();
        strikesMax = in.readInt();
        economy = in.readFloat();
        spent = in.readFloat();
        refused = in.readInt();
        refusal = in.readUTF();
        int n = in.readInt();
        towns = new int[n];
        status = new byte[n];
        for (int k = 0; k < n; k++) {
            towns[k] = in.readInt();
            status[k] = in.readByte();
        }
        trail.clear();
        n = in.readInt();
        for (int k = 0; k < n; k++) trail.add(in.readInt());
        fallenNow = in.readInt();
        retakenCount = in.readInt();
        peakFallen = in.readInt();
        saved = in.readLong();
        lost = in.readLong();
        lostAtDay = in.readLong();
        veteransLost = in.readInt();
        fallenFighters = in.readInt();
        readStrings(in, honour);
        trustAtDay = in.readFloat();
        fallenAtDay = in.readInt();
        card = null;
        if (in.readBoolean()) {
            Card c = new Card();
            c.id = in.readInt();
            c.type = in.readInt();
            c.place = in.readInt();
            c.place2 = in.readInt();
            c.arg = in.readInt();
            c.title = in.readUTF();
            c.text = in.readUTF();
            int m = in.readInt();
            c.opts = new String[m];
            c.effects = new String[m];
            for (int k = 0; k < m; k++) {
                c.opts[k] = in.readUTF();
                c.effects[k] = in.readUTF();
            }
            c.at = in.readDouble();
            card = c;
        }
        nextCardId = in.readInt();
        lastCardAt = in.readDouble();
        for (int k = 0; k < seen.length; k++) seen[k] = in.readBoolean();
        quarAsked.clear();
        n = in.readInt();
        for (int k = 0; k < n; k++) quarAsked.add(in.readInt());
        readStrings(in, decisions);
        decided = in.readInt();
        later.clear();
        n = in.readInt();
        for (int k = 0; k < n; k++) {
            Later l = new Later();
            l.at = in.readDouble();
            l.kind = in.readInt();
            l.place = in.readInt();
            l.place2 = in.readInt();
            l.text = in.readUTF();
            later.add(l);
        }
        goals.clear();
        n = in.readInt();
        for (int k = 0; k < n; k++) {
            Goal g = new Goal();
            g.kind = in.readInt();
            g.place = in.readInt();
            g.limit = in.readFloat();
            g.due = in.readDouble();
            g.state = in.readInt();
            g.text = in.readUTF();
            goals.add(g);
        }
        mission = in.readBoolean();
        grade = in.readInt();
        gradeWhy = in.readUTF();
        lowTrustT = in.readFloat();
        resignations = in.readInt();
        riots = in.readInt();
        nextRiotCheck = in.readDouble();
        nextHour = in.readDouble();
        nextScan = in.readDouble();
        dayReported = in.readInt();
        dayReport = in.readUTF();
        startTrust = in.readFloat();
        wave = in.readInt();
        for (int k = 0; k < waveAt.length; k++) waveAt[k] = in.readDouble();
        choices = in.readInt();
        wasContained = in.readBoolean();
        lastResignDay = in.readInt();
    }

    private static void strings(DataOutputStream o, List<String> l) throws IOException {
        o.writeInt(l.size());
        for (String s : l) o.writeUTF(s);
    }

    private static void readStrings(DataInputStream in, List<String> l) throws IOException {
        l.clear();
        int n = in.readInt();
        for (int k = 0; k < n; k++) l.add(in.readUTF());
    }
}
