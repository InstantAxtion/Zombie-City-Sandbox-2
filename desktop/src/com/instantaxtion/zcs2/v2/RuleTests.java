package com.instantaxtion.zcs2.v2;

import static com.instantaxtion.zcs2.v2.Tests.check;

/** The formulas and the plan's layout: money, skill points, badges, zombie hp, prices, walls, havens, classes. */
final class RuleTests {
    private RuleTests() {
    }

    static void register() {
        Tests.test("rules.money", new Tests.Test() {
            public void run() {
                // the reference's worked examples: 1000 + 6000 C / (C + 15000)
                check(Rules.money(5000) == 2500, "5,000 people: $2,500, not " + Rules.money(5000));
                check(Rules.money(15000) == 4000, "15,000: $4,000");
                check(Rules.money(60000) == 5800, "60,000: $5,800");
                check(Rules.money(0) == 1000, "no one: $1,000");
                check(Rules.money(100000000) <= 7000 && Rules.money(100000000) > 6990, "the limit is $7,000");
                for (int c = 0; c < 20000; c += 500) check(Rules.money(c + 500) >= Rules.money(c), "more people, more money");
                Scenario s = new Scenario();
                // a stage 1 square: each person counts once
                s.areaM = Rules.STAGE_SIDE[0];
                s.people = Rules.STAGE_PEOPLE[0];
                check(s.crowd(5000) == 5000 && s.money(5000) == 2500, "stage 1: the people on the map");
                s.moneyMul = 2;
                check(s.money(5000) == 5000, "a rule change doubles it");
                s.moneyMul = 1;
                s.assist = 2;
                check(s.money(5000) == 3000, "adaptive assist: +10% a level");
                s.assist = 0;
                // bigger stages: each person stands for the crowd stage 1's density would put on the ground
                int prevMoney = 0;
                for (int st = 1; st <= Rules.STAGES; st++) {
                    s.areaM = Rules.STAGE_SIDE[st - 1];
                    s.people = Rules.STAGE_PEOPLE[st - 1];
                    float side = Rules.STAGE_SIDE[st - 1] / (float) Rules.STAGE_SIDE[0];
                    float want = Math.max(1, side * side * Rules.STAGE_PEOPLE[0] / Rules.STAGE_PEOPLE[st - 1]);
                    check(Math.abs(s.crowd(s.people) - s.people * want) <= 1, "stage " + st + ": the crowd counted " + s.crowd(s.people));
                    check(s.money(s.people) == Rules.money(s.crowd(s.people)), "the formula on the crowd");
                    check(s.money(s.people) > prevMoney, "more money each stage: " + s.money(s.people));
                    prevMoney = s.money(s.people);
                }
                check(prevMoney > 4500, "stage 5 buys walls round a bigger town: " + prevMoney);
                s.stage = Rules.STAGES;
                check(s.skillPoints(s.people) == Rules.skillPoints(s.people, Rules.STAGES), "skill points count the people on the map");
            }
        });
        Tests.test("rules.skill-points", new Tests.Test() {
            public void run() {
                int prev = 0;
                for (int c = 0; c <= 40000; c += 1000) {
                    int sp = Rules.skillPoints(c, 1);
                    check(sp >= prev, "SP never falls with more people");
                    prev = sp;
                }
                check(Rules.skillPoints(0, 1) == 1, "the base point");
                // 1 + sqrt(C/10k) up to the shift, rounded up
                check(Rules.skillPoints(2500, 1) == (int) Math.ceil(1 + Math.sqrt(0.25)), "below the shift");
                double v = 1 + Math.sqrt(0.4) + 9 * (Math.sqrt(4.0) - Math.sqrt(0.4));
                check(Rules.skillPoints(40000, 1) == (int) Math.ceil(v), "past the shift, 9 a root");
                check(Rules.skillPoints(3000, 3) == Rules.skillPoints(3000, 1) + 2, "one more each stage");
                for (int st = 1; st <= Rules.STAGES; st++)
                    check(Rules.skillPoints(Rules.STAGE_PEOPLE[st - 1], st) >= 2, "every stage affords an ability: stage " + st);
            }
        });
        Tests.test("rules.badges", new Tests.Test() {
            public void run() {
                check(Rules.badge(0) == 0, "none at 0%");
                check(Rules.badge(0.001f) == 1, "Grit over 0%");
                check(Rules.badge(0.0799f) == 1 && Rules.badge(0.08f) == 2, "Steel at 8%");
                check(Rules.badge(0.17f) == 2 && Rules.badge(0.1701f) == 3, "Honor over 17%");
                check(Rules.badge(0.25f) == 3 && Rules.badge(0.2501f) == 4, "Valor over 25%");
                check(Rules.badge(0.40f) == 5 && Rules.badge(0.60f) == 6, "Laurel and Legend");
                for (int b = 1; b < Rules.BADGE.length; b++) check(Rules.badgeRange(b).length() > 0, "a range for each");
            }
        });
        Tests.test("rules.zombie-hp", new Tests.Test() {
            public void run() {
                check(Rules.zombieHp(0, 3, 30) == 1, "1 hp at the start");
                check(Math.abs(Rules.zombieHp(60, 3, 30) - 4) < 1e-4, "+3 a minute");
                check(Rules.zombieHp(60 * 60, 3, 30) == 30, "capped at 30 on Normal");
                check(Rules.hpCap(Rules.NORMAL) == 30 && Rules.hpGrowth(Rules.NORMAL) == 3, "Normal");
                check(Rules.hpCap(Rules.HARD) > 30 && Rules.hpCap(Rules.BRUTAL) > Rules.hpCap(Rules.HARD), "harder caps");
                check(Rules.mutantHp(10) == 30 && Rules.mutantHp(40) == 90, "mutants 3x, at most 90");
            }
        });
        Tests.test("rules.prices", new Tests.Test() {
            public void run() {
                check(Rules.basePrice(Rules.RIFLEMEN, 100, 0) == 16, "riflemen $15 + area/100");
                check(Rules.basePrice(Rules.RIFLEMEN, 5000, 0) == 65, "a big building costs more");
                check(Rules.basePrice(Rules.MARKSMAN, 9999, 0) == 36, "a marksman $36 anywhere");
                check(Rules.basePrice(Rules.AUTOGUN, 0, 0) == 90, "an autogun from $90");
                check(Rules.basePrice(Rules.MORTAR, 0, 0) == 270 && Rules.basePrice(Rules.MORTAR, 0, 2) == 330, "mortars rise with each");
                check(Rules.basePrice(Rules.LONGGUN, 0, 1) > Rules.basePrice(Rules.LONGGUN, 0, 0), "long guns rise");
                check(Rules.price(90, true, false, false) == 108, "outside a haven: 20% more ($90 to $108)");
                check(Rules.price(100, false, true, false) == 80, "market: 20% off");
                check(Rules.price(100, false, false, true) == 40, "surplus: 60% off");
                check(Rules.laneCost(300, 40) == 60, "a 300 m lane: $60");
                check(Math.abs(Rules.laneCost(1000, 40) - 135) <= 5, "a 1 km lane: about $135");
                check(Rules.rallyCost(200) > Rules.rallyCost(100), "rally points cost by their size");
                check(Rules.range(Rules.RIFLEMEN, 2000, 4) > Rules.range(Rules.RIFLEMEN, 100, 4), "footprint sets reach");
                check(Rules.range(Rules.RIFLEMEN, 500, 40) == Rules.range(Rules.RIFLEMEN, 500, 4), "height doesn't, for riflemen");
                check(Rules.range(Rules.AUTOGUN, 500, 40) == Rules.range(Rules.AUTOGUN, 500, 4), "nor for autoguns");
                check(Rules.range(Rules.MARKSMAN, 500, 40) > Rules.range(Rules.MARKSMAN, 500, 4), "height sets a marksman's reach");
                check(Rules.range(Rules.MORTAR, 500, 40) > Rules.range(Rules.MORTAR, 500, 4), "and a mortar's");
                check(Rules.magazine(Rules.AUTOGUN, 1) == 1000 && Rules.magazine(Rules.AUTOGUN, 2) == 2000, "autogun rounds by level");
                check(Rules.wallMaxHp(1) == 500 && Rules.wallMaxHp(5) == 8000, "walls 500 to 8,000 HP");
            }
        });
        Tests.test("layout.haven", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 2);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Plan p = Tests.squareHaven(t, pop, 20, false);
                Layout l = new Layout(t, p, pop);
                check(l.hN == 1 && l.wN == 160, "a 40-plot square has 160 wall plots: " + l.wN);
                check(l.costWalls == 160 * Rules.WALL_COST, "walls priced by the plot");
                check(l.hInterior[0] == 39 * 39, "its interior: " + l.hInterior[0]);
                // closed: no 4-connected way from inside to outside without crossing a wall
                int c = l.PW / 2;
                boolean[] seen = new boolean[l.PW * l.PH];
                java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<Integer>();
                q.add(c * l.PW + c);
                seen[c * l.PW + c] = true;
                boolean out = false;
                while (!q.isEmpty()) {
                    int v = q.poll(), x = v % l.PW, y = v / l.PW;
                    if (x == 0 || y == 0 || x == l.PW - 1 || y == l.PH - 1) out = true;
                    int[] nb = {v - 1, v + 1, v - l.PW, v + l.PW};
                    for (int n : nb) if (n >= 0 && n < seen.length && !seen[n] && l.wallAt[n] == 0) {
                        seen[n] = true;
                        q.add(n);
                    }
                }
                check(!out, "the walls close it");
                // a lasso snaps to the same kind of thing
                float[] xy = {100, 100, 300, 104, 304, 300, 98, 296, 101, 110};
                int[] poly = Layout.snapLasso(xy, 5, l.PW, l.PH);
                check(poly != null && poly.length >= 6, "a lasso becomes an outline");
                check(Layout.snapLasso(new float[]{10, 10, 12, 10, 11, 12}, 3, l.PW, l.PH) == null, "a scribble is too small");
                // gates
                Plan g = Tests.squareHaven(t, pop, 20, true);
                Layout lg = new Layout(t, g, pop);
                check(lg.hGates[0] >= 1, "gates go in its wall");
                check(lg.costGates == lg.hGates[0] * Rules.GATE_COST, "$15 a gate");
            }
        });
        Tests.test("layout.nesting", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 3);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                Plan p = Tests.squareHaven(t, pop, 30, false);
                Layout l = new Layout(t, p, pop);
                int c = l.PW / 2;
                int[] inner = {c - 8, c - 8, c + 8, c - 8, c + 8, c + 8, c - 8, c + 8};
                check(l.canAddHaven(inner) == null, "a haven inside another is allowed");
                p.havens.add(inner);
                l = new Layout(t, p, pop);
                check(l.hParent[1] == 0 && l.hParent[0] == -1, "it's the inner one");
                check(l.havenAt[c * l.PW + c] == 2, "the middle belongs to the inner haven");
                int[] across = {c + 20, c - 5, c + 45, c - 5, c + 45, c + 5, c + 20, c + 5};
                check(l.canAddHaven(across) != null, "overlapping walls are refused");
                int[] apart = {2, 2, 8, 2, 8, 8, 2, 8};
                check(l.canAddHaven(apart) == null, "a third haven: no limit on how many (3.0.2)");
                check(l.costHavens == Rules.HAVEN_EXTRA_COST, "$100 for each haven after the first");
                p.edge = Rules.EDGE_HAVENS;
                l = new Layout(t, p, pop);
                check(l.costHavens == 0, "the Free havens edge (once Extra havens): no $100");
            }
        });
        Tests.test("layout.buildings", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.scenario(null, 7, 3);
                Town t = sc.buildTown();
                int[] pop = Layout.spread(t, sc.people);
                int total = 0;
                for (int v : pop) total += v;
                check(total == sc.people, "everyone has a home: " + total);
                Plan p = Tests.squareHaven(t, pop, 25, true);
                Layout l = new Layout(t, p, pop);
                int full = 0, half = 0, inside = 0;
                for (int b = 0; b < t.bN; b++) {
                    if (l.bFull[b] >= 0) full++;
                    if (l.bSupply[b] >= 0) half++;
                    if (l.bFull[b] >= 0) check(l.bSupply[b] >= 0, "wholly inside is at least half inside");
                    if (l.bSupply[b] >= 0) inside += pop[b];
                }
                check(full > 0 && half >= full, "buildings inside: " + full + " wholly, " + half + " half");
                check(inside == l.protectedPop && l.protectedPop > 0, "their people start protected");
                // a building cut by the wall: more than half inside counts for reloads, not for its class
                int cut = -1;
                for (int b = 0; b < t.bN; b++) if (l.bSupply[b] >= 0 && l.bFull[b] < 0) cut = b;
                if (cut >= 0) check(!l.classWorks(cut) || t.bClass[cut] == 0, "a class building must be wholly inside");
                // prices follow: a unit outside costs 20% more
                int b0 = -1, b1 = -1;
                for (int b = 0; b < t.bN; b++) {
                    if (t.bClass[b] != 0 || t.bCellN[b] < 2) continue;
                    if (l.bSupply[b] >= 0 && b0 < 0 && !l.nearMarket(b)) b0 = b;
                    if (l.bSupply[b] < 0 && b1 < 0 && !l.nearMarket(b)) b1 = b;
                }
                check(b0 >= 0 && b1 >= 0, "buildings to compare");
                int in = l.unitPrice(b0, Rules.AUTOGUN, 0, 1), outP = l.unitPrice(b1, Rules.AUTOGUN, 0, 1);
                check(outP == Rules.price(Rules.basePrice(Rules.AUTOGUN, t.bArea[b1], 0), true, false, false), "outside: +20%");
                check(in == Rules.price(Rules.basePrice(Rules.AUTOGUN, t.bArea[b0], 0), false, false, false), "inside: the base price");
            }
        });
        Tests.test("town.classes", new Tests.Test() {
            public void run() throws Exception {
                for (String name : new String[]{"Mystic", "Kinsale", "Lindau", null}) {
                    Scenario sc = Tests.scenario(name, 7, 4);
                    Town a = sc.buildTown(), b = sc.buildTown();
                    int[] n = new int[Rules.CLASSES];
                    for (int k = 0; k < a.bN; k++) {
                        check(a.bClass[k] == b.bClass[k], "classes are the same every time");
                        n[a.bClass[k]]++;
                    }
                    check(n[Rules.CL_PRECINCT] + n[Rules.CL_CIVIC] > 0, (name == null ? "made-up" : name) + " has a precinct");
                    check(n[Rules.CL_RELAY] > 0 && n[Rules.CL_MARKET] > 0, "relay masts and markets");
                    int classed = 0;
                    for (int c = 1; c < Rules.CLASSES; c++) classed += n[c];
                    check(classed < a.bN / 5 + 10, "class buildings stay special: " + classed + " of " + a.bN);
                    check(a.bridges > 0, (name == null ? "made-up" : name) + " has bridges");
                }
            }
        });
        Tests.test("town.bundled", new Tests.Test() {
            public void run() throws Exception {
                check(Maps.list().size() >= 3, "three bundled towns");
                for (Maps.Entry e : Maps.list()) {
                    check(!Places.blocked(e.lat, e.lon), e.name + " isn't in the United Kingdom");
                    for (int st = 1; st <= Rules.STAGES; st++) {
                        Scenario sc = new Scenario();
                        sc.mapId = e.id;
                        sc.areaM = Rules.STAGE_SIDE[st - 1];
                        Town t = sc.buildTown();
                        check(t.bN > 50, e.name + " stage " + st + " has buildings");
                    }
                }
            }
        });
        Tests.test("campaign.all", new Tests.Test() {
            public void run() throws Exception {
                check(Campaign.all().size() >= 4, "campaigns");
                for (int c = 0; c < Campaign.all().size(); c++)
                    for (int st = 1; st <= Rules.STAGES; st++) {
                        Scenario sc = Campaign.all().get(c).stage(c, st);
                        check(sc != null, "stage " + c + "/" + st + " has its town");
                        check(sc.areaM == Rules.STAGE_SIDE[st - 1], "growing maps");
                        if (st > 1) check(Rules.STAGE_SIDE[st - 1] > Rules.STAGE_SIDE[st - 2], "each stage bigger");
                        check(sc.title.length() > 0 && sc.brief.length() > 0, "words for every stage");
                        check(sc.ranked(), "campaigns are ranked");
                    }
                check(Campaign.all().get(0).stage(0, 1).tutorial, "the very first stage has the tour");
            }
        });
    }
}
