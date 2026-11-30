package com.instantaxtion.zcs2;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/** 1.7: the new dead, units, vehicles, tools and world events (Arsenal). Names start "arsenal" (./test.sh arsenal). */
final class ArsenalTests {
    private ArsenalTests() {
    }

    static void check(boolean ok, String what) {
        Tests.check(ok, what);
    }

    static final String[] DEAD = {"sprinter", "bloater", "screamer", "riotgear", "crawler", "swimmer"};
    static final String[] UNITS = {"flametrooper", "sharpshooter", "hazmat", "volunteer"};
    static final String[] VEHICLES = {"attack_heli", "rescue_heli", "river_patrol", "mrap", "rocket_artillery"};
    static final String[] SQUADS = {"flame_squad", "sniper_team", "hazmat_team", "combat_engineers", "national_guard", "convoy", "medevac"};

    /** A small sandbox looked at round its capital, a second in. */
    static World world(long seed) {
        return world(seed, Roles.GOD);
    }

    static World world(long seed, int role) {
        Content c = Tests.content();
        World w = Setup.newGame(c, 768, RegionGen.COAST, seed, c.scenario("sandbox"), 2, role, 60000);
        float[] p = spot(w);
        Tests.camOver(w, p[0], p[1]);
        Tests.steps(w, 1);
        return w;
    }

    /** Open ground near the capital's middle. */
    static float[] spot(World w) {
        Region.Settlement c = w.r.city();
        return Setup.landNear(w, c.cx * 16f, c.cy * 16f, 80, 0x7E57);
    }

    /** Clears a block of tiles to grass (no buildings, nobody) and returns its top-left corner in px. */
    static float[] clearing(World w, int tw, int th) {
        float[] p = spot(w);
        int tx0 = (int) (p[0] / 16) - tw / 2, ty0 = (int) (p[1] / 16) - th / 2;
        for (int y = 0; y < th; y++) for (int x = 0; x < tw; x++) w.r.set(tx0 + x, ty0 + y, Tile.GRASS);
        Ents e = w.e;
        for (int i = 0; i < e.top; i++) {
            if (e.loc[i] != Ents.FREE || i == w.playerEnt) continue;
            if (e.x[i] > tx0 * 16 - 400 && e.x[i] < (tx0 + tw) * 16 + 400 && e.y[i] > ty0 * 16 - 400 && e.y[i] < (ty0 + th) * 16 + 400) w.retire(i);
        }
        return new float[]{tx0 * 16f, ty0 * 16f};
    }

    static int zombies(World w) {
        int n = 0;
        for (int i = 0; i < w.e.top; i++) if (w.e.loc[i] == Ents.FREE && w.e.kind[i] == Ents.ZOMBIE) n++;
        return n;
    }

    static int zombiesNear(World w, float x, float y, float r) {
        int n = 0;
        Ents e = w.e;
        for (int i = 0; i < e.top; i++)
            if (e.loc[i] == Ents.FREE && e.kind[i] == Ents.ZOMBIE && (e.x[i] - x) * (e.x[i] - x) + (e.y[i] - y) * (e.y[i] - y) < r * r) n++;
        return n;
    }

    static void define() {
        Tests.add("arsenal: the new dead, people, vehicles and squads load, with true sizes, art and sounds", new Tests.T() {
            public void run() {
                Content c = Tests.content();
                for (String id : DEAD) check(c.ztype(id) != null && c.ztype(id).weight == 0, "zombie " + id);
                check(c.ztype("bloater").burst && c.ztype("screamer").scream && c.ztype("crawler").hides && c.ztype("riotgear").plated
                        && c.ztype("swimmer").wade && c.ztype("sprinter").sprint && c.ztype("sprinter").pack, "the new dead's ways");
                for (String id : UNITS) check(c.unit(id) != null && c.unit(id).weapon != null, "unit " + id);
                check(c.weapon("flamer").fire && c.weapon("heavy_rifle").pierce, "flamer and heavy rifle");
                for (String id : VEHICLES) {
                    Content.VType t = c.vtype(id);
                    check(t != null, "vehicle " + id);
                    check(VehicleArt.style(id) != VehicleArt.GENERIC, id + " has no art of its own");
                    float[] m = WorldView.realSize(id, t.length, t.width);
                    check(m[0] >= 6 && m[0] <= 20 && m[1] >= 2.4f && m[1] <= 17, id + " real size " + m[0] + " x " + m[1]);
                }
                check(VehicleArt.aircraft(VehicleArt.style("attack_heli")) && VehicleArt.boat(VehicleArt.style("river_patrol")), "art kinds");
                check(c.vtype("river_patrol").boat && c.vtype("rocket_artillery").kind.equals("artillery"), "fleet kinds");
                for (String id : SQUADS) {
                    Content.SquadT t = c.squadT(id);
                    check(t != null && t.units.length >= 2, "squad " + id);
                    // never sent by the AI from a station: kept at none
                    for (String h : t.homes) check(!h.equals("") && !h.equals("police") && !h.equals("base") && !h.equals("prison") && !h.equals("armory") && !h.equals("formation"), id + " has a home");
                }
                Synth sy = Tests.synth();
                for (String n : new String[]{"flame", "shriek", "burst", "emp", "flare", "rocket", "nuke", "gas"}) {
                    short[] b = sy.get(n);
                    check(b != null && b.length > 200 && !Synth.isLoop(Synth.id(n)), "sound " + n);
                }
                check(Synth.isLoop(Synth.L_BATTLE) && !Synth.isLoop(Synth.GAS), "loops end where they did");
            }
        });

        Tests.add("arsenal: the new dead join outbreaks only after a mutation wave", new Tests.T() {
            public void run() {
                World w = world(71);
                for (String id : DEAD) check(w.ecology.weight(w.c.ztype(id), -1) == 0, id + " comes out before any mutation");
                check(!w.modules.contains(w.arsenal), "the arsenal is a module before it's used");
                float[] p = spot(w);
                w.spawnZombie(p[0], p[1], w.c.ztype("walker"));
                for (int k = 0; k < 30; k++) w.spawnZombie(p[0] + k, p[1], w.c.ztype("walker"));
                check(Actions.event(w, Arsenal.E_MUTATION, p[0], p[1]), "no mutation");
                check(w.arsenal.mutated && w.modules.contains(w.arsenal), "not mutated");
                for (String id : DEAD) check(w.ecology.weight(w.c.ztype(id), -1) > 0, id + " doesn't come out after it");
                int changed = 0;
                for (int i = 0; i < w.e.top; i++) if (w.e.loc[i] == Ents.FREE && w.e.kind[i] == Ents.ZOMBIE && w.ztypeOf(i).weight == 0 && !w.ztypeOf(i).placedOnly) changed++;
                check(changed > 0, "none of the dead nearby changed");
                w.shutdown();
            }
        });

        Tests.add("arsenal: sprinters close on someone far faster than walkers", new Tests.T() {
            public void run() {
                World w = world(70);
                float[] o = clearing(w, 30, 30);
                float x = o[0] + 240, y = o[1] + 240;
                int s = w.spawnZombie(x - 110, y - 20, w.c.ztype("sprinter")), k = w.spawnZombie(x - 110, y + 20, w.c.ztype("walker"));
                int t = w.spawnUnit(w.c.unit("guard"), x, y);
                w.e.ammo[t] = 0;
                Tests.steps(w, 1.5f);
                float ds = Math.abs(w.e.x[s] - (x - 110)), dk = Math.abs(w.e.x[k] - (x - 110));
                check(w.e.loc[s] != Ents.FREE || ds > dk * 1.8f, "the sprinter wasn't faster: " + ds + " against " + dk);
                w.shutdown();
            }
        });

        Tests.add("arsenal: a bloater bursts and infects those close, never a hazmat trooper", new Tests.T() {
            public void run() {
                World w = world(72);
                float[] o = clearing(w, 20, 20);
                float x = o[0] + 160, y = o[1] + 160;
                int z = w.spawnZombie(x, y, w.c.ztype("bloater"));
                int civ = w.spawnCiv(x + 14, y, w.c.unit("civilian"));
                int hz = w.spawnUnit(w.c.unit("hazmat"), x - 14, y);
                w.combat.killZombie(z, -1, Ents.SOLDIER, Combat.CAUSE_GUN);
                check((w.e.flags[civ] & Ents.F_INFECTED) != 0 || w.e.loc[civ] == Ents.BODY, "the civilian beside it came through clean");
                check((w.e.flags[hz] & Ents.F_INFECTED) == 0 && w.e.hp[hz] == w.e.maxHp[hz], "the hazmat trooper was touched");
                int far = w.spawnCiv(x + 100, y, w.c.unit("civilian"));
                int z2 = w.spawnZombie(x, y + 60, w.c.ztype("bloater"));
                w.combat.killZombie(z2, -1, Ents.SOLDIER, Combat.CAUSE_GUN);
                check((w.e.flags[far] & Ents.F_INFECTED) == 0, "a burst reached 100 px");
                w.shutdown();
            }
        });

        Tests.add("arsenal: a screamer shrieks when it sees someone, and the dead near it frenzy", new Tests.T() {
            public void run() {
                World w = world(73);
                w.enableArsenal();
                float[] o = clearing(w, 24, 24);
                float x = o[0] + 190, y = o[1] + 190;
                w.spawnZombie(x, y, w.c.ztype("screamer"));
                int walker = w.spawnZombie(x - 60, y - 60, w.c.ztype("walker"));
                w.spawnCiv(x + 70, y, w.c.unit("civilian"));
                boolean frenzy = false;
                for (int k = 0; k < 20 * 6 && w.arsenal.screams == 0; k++) w.step();
                check(w.arsenal.screams > 0, "it never shrieked");
                frenzy = w.undead.has(walker) && w.undead.frenzyUntil[walker] > w.time;
                boolean loud = false;
                for (int k = 0; k < w.fx.noiseN; k++) if (w.fx.noiseLoud[k] >= 64) loud = true;
                check(loud, "the shriek wasn't loud");
                check(frenzy || w.e.loc[walker] != Ents.FREE, "the walker beside it didn't frenzy");
                w.shutdown();
            }
        });

        Tests.add("arsenal: riot-gear zombies shrug off pistols; a heavy rifle and a flamethrower don't care", new Tests.T() {
            public void run() {
                World w = world(74);
                float[] o = clearing(w, 30, 20);
                float x = o[0] + 120, y = o[1] + 160;
                int cop = w.spawnUnit(w.c.unit("patrol"), x, y);
                int riot = w.spawnZombie(x + 40, y, w.c.ztype("riotgear")), walker = w.spawnZombie(x + 40, y + 30, w.c.ztype("walker"));
                float rh = w.e.hp[riot];
                for (int k = 0; k < 4; k++) w.combat.shoot(cop, riot, false);
                check(w.e.loc[riot] == Ents.FREE && w.e.hp[riot] > rh * 0.85f, "four pistol rounds hurt riot gear badly: " + w.e.hp[riot] + " of " + rh);
                int snip = w.spawnUnit(w.c.unit("sharpshooter"), x, y + 10);
                for (int k = 0; k < 8 && w.e.loc[riot] == Ents.FREE; k++) w.combat.shoot(snip, riot, false);
                check(w.e.loc[riot] != Ents.FREE, "the heavy rifle didn't kill it in eight");
                int riot2 = w.spawnZombie(x + 30, y - 20, w.c.ztype("riotgear"));
                int fl = w.spawnUnit(w.c.unit("flametrooper"), x, y - 20);
                for (int k = 0; k < 8 && w.e.loc[riot2] == Ents.FREE; k++) w.combat.shoot(fl, riot2, false);
                check(w.e.loc[riot2] != Ents.FREE, "the flamethrower didn't burn it in eight");
                w.shutdown();
            }
        });

        Tests.add("arsenal: a crawler lies still with nobody about and can't be hit from afar", new Tests.T() {
            public void run() {
                World w = world(75);
                float[] o = clearing(w, 30, 30);
                float x = o[0] + 240, y = o[1] + 240;
                int cr = w.spawnZombie(x, y, w.c.ztype("crawler"));
                float x0 = w.e.x[cr], y0 = w.e.y[cr];
                Tests.steps(w, 4);
                check(Math.abs(w.e.x[cr] - x0) + Math.abs(w.e.y[cr] - y0) < 6, "the crawler wandered off");
                check(Arsenal.hidden(w, cr), "the crawler isn't hidden");
                int s = w.spawnUnit(w.c.unit("sniper"), x - 140, y);
                float hp = w.e.hp[cr];
                for (int k = 0; k < 10; k++) w.combat.shoot(s, cr, false);
                check(w.e.loc[cr] == Ents.FREE && w.e.hp[cr] == hp, "a hidden crawler was hit from 140 px");
                w.shutdown();
            }
        });

        Tests.add("arsenal: swimmers wade across shallow water but never deep; walkers never wade", new Tests.T() {
            public void run() {
                for (int deep = 0; deep < 2; deep++)
                    for (int kind = 0; kind < 2; kind++) {
                        World w = world(76);
                        float[] o = clearing(w, 26, 50);
                        int tx0 = (int) (o[0] / 16), ty0 = (int) (o[1] / 16);
                        for (int y = 0; y < 50; y++) for (int x = 11; x <= 13; x++) w.r.set(tx0 + x, ty0 + y, deep == 1 ? Tile.DEEP : Tile.WATER);
                        float y = o[1] + 25 * 16;
                        int z = w.spawnZombie(o[0] + 8.5f * 16, y, w.c.ztype(kind == 0 ? "swimmer" : "walker"));
                        w.spawnCiv(o[0] + 15.5f * 16, y, w.c.unit("civilian"));
                        boolean wet = false, across = false, inDeep = false;
                        for (int k = 0; k < 20 * 25; k++) {
                            w.step();
                            if (w.e.loc[z] != Ents.FREE) break;
                            int t = w.r.tileAtPx(w.e.x[z], w.e.y[z]);
                            if (t == Tile.WATER) wet = true;
                            if (t == Tile.DEEP) inDeep = true;
                            if (w.e.x[z] > o[0] + 14 * 16 && Math.abs(w.e.y[z] - y) < 20 * 16) across = true;
                        }
                        String who = (kind == 0 ? "a swimmer" : "a walker") + (deep == 1 ? " at deep water" : " at a ford");
                        check(!inDeep, who + " went into deep water");
                        if (kind == 1) check(!wet, who + " waded");
                        if (kind == 0 && deep == 0) check(wet && across, who + " didn't cross (wet " + wet + ", across " + across + ")");
                        if (kind == 0 && deep == 1) check(!across, who + " crossed deep water");
                        w.shutdown();
                    }
            }
        });

        Tests.add("arsenal: a nuke wipes out the dead, with fallout, fires and lost trust", new Tests.T() {
            public void run() {
                World w = world(77);
                float[] p = spot(w);
                Tools.paintZombies(w, p[0], p[1], 200, 200, -1);
                Tests.steps(w, 0.2f);
                int before = zombiesNear(w, p[0], p[1], 300);
                float trust = w.gov.trust;
                int lost = w.stats.buildingsLost;
                check(before > 100, "the dead weren't painted");
                check(Actions.tool(w, Arsenal.T_NUKE, p[0], p[1]), "the nuke didn't go");
                check(zombiesNear(w, p[0], p[1], 300) == 0, "the dead lived through a nuke");
                check(w.gov.trust < trust - 10, "trust didn't fall");
                check(w.stats.buildingsLost > lost, "no buildings came down");
                check(w.arsenal.status() != null, "no fallout");
                int civ = w.spawnCiv(p[0] + 20, p[1], w.c.unit("civilian"));
                int hz = w.spawnUnit(w.c.unit("hazmat"), p[0] - 20, p[1]);
                float hp = w.e.hp[civ];
                Tests.steps(w, 1.5f);
                check(w.e.loc[civ] != Ents.FREE || w.e.hp[civ] < hp, "fallout didn't hurt a civilian: " + w.e.loc[civ] + " " + w.e.hp[civ] + " " + hp + " uid " + w.e.uid[civ] + " zones " + w.arsenal.zones.size() + " " + w.modules.contains(w.arsenal) + " at " + (w.e.x[civ] - p[0]));
                check(w.e.loc[hz] != Ents.FREE || w.e.hp[hz] >= w.e.maxHp[hz] - 1, "fallout hurt a hazmat trooper");
                w.shutdown();
            }
        });

        Tests.add("arsenal: carpet bombs fall in a line, one a second", new Tests.T() {
            public void run() {
                // (the dead's 1.8 finer behaviour off: this counts the bombs' kills on a painted crowd, at the edge of
                // its threshold, and the dead milling by the camera move that crowd by chance either way)
                Tests.content().setRule("lifelike", 0);
                World w;
                try {
                    w = world(78);
                } finally {
                    Tests.content().setRule("lifelike", 1);
                }
                float[] p = spot(w);
                Tools.paintZombies(w, p[0], p[1], 120, 300, -1);
                int before = zombies(w);
                long shots = w.stats.zombieKills;
                check(Actions.tool(w, Arsenal.T_CARPET, p[0], p[1]), "no carpet bombing");
                Tests.steps(w, 1.2f);
                int mid = zombies(w);
                Tests.steps(w, 9);
                check(zombies(w) < mid && mid <= before, "the bombs didn't keep falling: " + before + " -> " + mid + " -> " + zombies(w));
                check(w.stats.zombieKills - shots > 8, "carpet bombing killed only " + (w.stats.zombieKills - shots));
                w.shutdown();
            }
        });

        Tests.add("arsenal: gas kills the dead slowly, hurts civilians and spares hazmat troopers", new Tests.T() {
            public void run() {
                World w = world(79);
                float[] o = clearing(w, 30, 30);
                float x = o[0] + 240, y = o[1] + 240;
                for (int k = 0; k < 10; k++) w.spawnZombie(x + k * 6 - 30, y + 40, w.c.ztype("walker"));
                int civ = w.spawnCiv(x, y - 30, w.c.unit("civilian"));
                int hz = w.spawnUnit(w.c.unit("hazmat"), x + 30, y - 30);
                check(Actions.tool(w, Arsenal.T_GAS, x, y), "no gas");
                Tests.steps(w, 2);
                check(zombiesNear(w, x, y, 400) > 0, "gas killed at once");
                Tests.steps(w, 20);
                check(w.arsenal.gassed >= 3, "gas killed only " + w.arsenal.gassed);
                check(w.e.loc[civ] != Ents.FREE || w.e.hp[civ] < w.e.maxHp[civ], "gas didn't touch the civilian");
                check(w.e.loc[hz] != Ents.FREE || (w.e.hp[hz] >= w.e.maxHp[hz] - 30), "gas hurt the hazmat trooper");
                w.shutdown();
            }
        });

        Tests.add("arsenal: an EMP stops vehicles; a supply drop refills ammo and heals", new Tests.T() {
            public void run() {
                World w = world(80);
                float[] p = spot(w);
                int v = Tools.placeVehicle(w, "humvee", p[0], p[1]);
                check(v >= 0, "no humvee");
                w.veh.driveTo(v, p[0] + 2000, p[1], 0);
                Tests.steps(w, 1);
                float vx = w.veh.x[v], vy = w.veh.y[v];
                check(Actions.tool(w, Arsenal.T_EMP, vx, vy), "no EMP");
                Tests.steps(w, 10);
                check(Math.abs(w.veh.x[v] - vx) + Math.abs(w.veh.y[v] - vy) < 30, "the humvee drove through an EMP");
                check(w.arsenal.empAt(vx, vy), "the EMP wore off at once");
                int s = w.spawnUnit(w.c.unit("rifleman"), p[0] + 10, p[1] + 10);
                w.e.ammo[s] = 1;
                w.e.hp[s] = 40;
                check(Actions.tool(w, Arsenal.T_SUPPLY, p[0], p[1]), "no supply drop");
                Tests.steps(w, 3);
                check(w.e.ammo[s] >= w.c.unit("rifleman").weapon.ammo - 20, "ammo not refilled: " + w.e.ammo[s]);
                check(w.e.hp[s] > 40, "not healed");
                w.shutdown();
            }
        });

        Tests.add("arsenal: a rescue helicopter flies people out; a flare pulls the dead", new Tests.T() {
            public void run() {
                World w = world(81);
                float[] o = clearing(w, 30, 30);
                float x = o[0] + 240, y = o[1] + 240;
                for (int k = 0; k < 8; k++) w.spawnCiv(x + k * 5, y, w.c.unit("civilian"));
                int out = w.strat.evacuatedOut;
                check(Actions.tool(w, Arsenal.T_EXTRACT, x, y), "no helicopter");
                for (int k = 0; k < 20 * 120 && w.arsenal.extracted == 0; k++) w.step();
                check(w.arsenal.extracted >= 4, "lifted out only " + w.arsenal.extracted);
                check(w.strat.evacuatedOut >= out + w.arsenal.extracted, "not counted as evacuated");
                int heli = 0;
                for (int v = 0; v < w.veh.top; v++) if (w.veh.state[v] != Vehicles.V_NONE && w.veh.type(v).id.equals("rescue_heli")) heli++;
                check(heli == 0, "the helicopter stayed");
                check(Actions.tool(w, Arsenal.T_DECOY, x, y), "no flare");
                Tests.steps(w, 2);
                boolean loud = false;
                for (int k = 0; k < w.fx.noiseN; k++)
                    if (w.fx.noiseLoud[k] >= 70 && Math.abs(w.fx.noiseX[k] - x) < 200 && Math.abs(w.fx.noiseY[k] - y) < 200) loud = true;
                check(loud, "the flare made no noise");
                w.shutdown();
            }
        });

        Tests.add("arsenal: roles have only so many big tools; with stakes they're paid for", new Tests.T() {
            public void run() {
                World w = world(82, Roles.MILITARY);
                float[] p = spot(w);
                check(w.arsenal.left(Arsenal.T_NUKE) == 1, "a commander should have one nuke");
                check(Actions.tool(w, Arsenal.T_NUKE, p[0], p[1]), "the first nuke didn't go");
                check(!Actions.tool(w, Arsenal.T_NUKE, p[0], p[1]) && w.arsenal.whyNot != null, "a second nuke went");
                w.shutdown();
                World g = world(82);
                for (int k = 0; k < 4; k++) check(Actions.tool(g, Arsenal.T_DECOY, p[0], p[1]), "God ran out");
                check(g.arsenal.left(Arsenal.T_NUKE) < 0, "God has a limit");
                g.shutdown();
                World s = Tests.stakesGame(Roles.PRESIDENT, Stakes.NORMAL);
                float money = s.stakes.money, trust = s.gov.trust;
                check(Actions.tool(s, Arsenal.T_GAS, Setup.originX, Setup.originY), "gas refused with money in hand");
                check(s.stakes.money < money && s.gov.trust < trust, "gas wasn't paid for");
                s.stakes.money = 0;
                check(!Actions.tool(s, Arsenal.T_NUKE, Setup.originX, Setup.originY), "a nuke went with no money");
                s.shutdown();
            }
        });

        Tests.add("arsenal: each world event happens where it should", new Tests.T() {
            public void run() {
                for (int ev = 0; ev < Arsenal.EVENTS; ev++) {
                    if (ev == Arsenal.E_MUTATION) continue;
                    World w = world(83 + ev);
                    float[] p = spot(w);
                    int z0 = zombies(w), live0 = w.e.live;
                    int news = w.news.version;
                    check(Actions.event(w, ev, p[0], p[1]), Arsenal.EVENT_NAMES[ev] + " didn't happen");
                    check(zombies(w) > z0 + 10, Arsenal.EVENT_NAMES[ev] + ": no dead came: " + z0 + " -> " + zombies(w));
                    check(w.e.live > live0 + 20, Arsenal.EVENT_NAMES[ev] + ": nobody came");
                    check(w.news.version > news, Arsenal.EVENT_NAMES[ev] + ": no headline");
                    Tests.steps(w, 5);
                    w.shutdown();
                }
            }
        });

        Tests.add("arsenal: every new squad and vehicle can be placed; the rocket launcher fires a ripple", new Tests.T() {
            public void run() {
                World w = world(90);
                float[] p = spot(w);
                for (String id : SQUADS) check(Actions.template(w, id, p[0], p[1]) != null, "squad " + id + " couldn't be placed");
                for (String id : VEHICLES) {
                    Content.VType t = w.c.vtype(id);
                    if (t.boat) continue; // (boats go on water: VehicleTests place those)
                    check(Actions.vehicle(w, id, p[0] + 40, p[1]) >= 0, "vehicle " + id + " couldn't be placed");
                }
                for (String id : UNITS)
                    if (w.c.unit(id).kind == Content.CIV) check(Tools.placePeople(w, w.c.unit(id), 3, p[0], p[1] + 30) > 0, "unit " + id);
                    else check(Actions.squad(w, id, 3, p[0], p[1] + 30) != null, "unit " + id);
                Tests.steps(w, 3);
                int ra = -1;
                for (int v = 0; v < w.veh.top; v++) if (w.veh.state[v] != Vehicles.V_NONE && w.veh.type(v).id.equals("rocket_artillery")) ra = v;
                check(ra >= 0, "no rocket launcher");
                float tx = w.veh.x[ra] + 900, ty = w.veh.y[ra];
                Tools.paintZombies(w, tx, ty, 80, 200, -1);
                int kills = w.stats.zombieKills;
                check(w.fleet.order(ra, Orders.VO_FIRE, tx, ty), "the rocket launcher took no fire order");
                Tests.steps(w, 40);
                check(w.stats.zombieKills > kills, "the rockets killed nothing");
                w.shutdown();
            }
        });

        Tests.add("arsenal: tools and events replay exactly and come back from a save", new Tests.T() {
            public void run() throws Exception {
                World w = world(91);
                float[] p = spot(w);
                Actions.paint(w, p[0], p[1], 60, 200, w.c.ztype("bloater").index);
                Actions.paint(w, p[0] + 100, p[1], 20, 60, w.c.ztype("screamer").index);
                Actions.tool(w, Arsenal.T_GAS, p[0], p[1]);
                Actions.tool(w, Arsenal.T_DECOY, p[0] + 300, p[1]);
                Actions.event(w, Arsenal.E_MUTATION, p[0], p[1]);
                Actions.tool(w, Arsenal.T_EXTRACT, p[0] - 200, p[1]);
                Tests.steps(w, 5);
                Replay r = Replay.of(Tests.content(), w, 1);
                r.runTo(w.tick);
                check(Audit.hash(r.w) == Audit.hash(w), "the replay came out different");
                check(r.w.arsenal.mutated && r.w.arsenal.zones.size() == w.arsenal.zones.size(), "the replay's arsenal differs");
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                SaveIO.save(w, bo);
                World l = SaveIO.load(Tests.content(), new ByteArrayInputStream(bo.toByteArray()), 2);
                check(l.modules.contains(l.arsenal) && l.arsenal.mutated && l.arsenal.zones.size() == w.arsenal.zones.size(), "the arsenal didn't come back");
                for (int k = 0; k < 20 * 20; k++) {
                    w.step();
                    l.step();
                }
                check(Audit.hash(l) == Audit.hash(w), "diverged after loading");
                r.w.shutdown();
                l.shutdown();
                w.shutdown();
            }
        });
    }
}
