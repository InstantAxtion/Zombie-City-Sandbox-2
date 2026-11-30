package com.instantaxtion.zcs2.v2;

import java.util.List;

import static com.instantaxtion.zcs2.v2.Tests.check;

/** Tests of progress: unlock rules, the progress file, force upgrades in the simulation, and their balance. */
final class ProgressTests {
    private ProgressTests() {
    }

    /** A progress with these stars in the first missions, in order. */
    static Progress with(int... stars) {
        Progress p = new Progress();
        List<Missions.Mission> all = Missions.all();
        for (int k = 0; k < stars.length; k++) p.record(all.get(k).id, stars[k], 1000 * (k + 1));
        return p;
    }

    /** Every star, every upgrade at its top tier. */
    static Progress maxed() {
        Progress p = with(3, 3, 3, 3, 3, 3, 3, 3, 3, 3);
        for (int u = 0; u < Progress.UPGRADES; u++) while (p.buy(u)) ;
        return p;
    }

    /** Words in a brief that mean it counts on a tool (Plan kinds). */
    static final String[][] BRIEF_WORDS = {{"police"}, {"army squad"}, {"roadblock"}, {"safe zone"}, {"checkpoint"},
            {"sniper"}, {"fence"}, {"supply point", "supplies"}};

    static void register() {
        Tests.test("progress.unlocks", new Tests.Test() {
            public void run() throws Exception {
                List<Missions.Mission> all = Missions.all();
                Progress p = new Progress();
                check(p.missionUnlocked(0) && !p.missionUnlocked(1), "only the first mission at the start");
                check(p.totalStars() == 0 && p.pointsFree() == 0, "no stars, no points");
                for (int k : new int[]{Plan.POLICE, Plan.ROADBLOCK, Plan.CHECKPOINT}) check(p.toolUnlocked(k), Plan.NAME[k] + " from the start");
                for (int k : new int[]{Plan.ARMY, Plan.ZONE, Plan.SNIPER, Plan.FENCE, Plan.DEPOT}) check(!p.toolUnlocked(k), Plan.NAME[k] + " locked");
                check(!p.townUnlocked("Mystic") && !p.townUnlocked("Kinsale") && !p.townUnlocked("Lindau"), "real towns locked");
                check(p.townUnlocked("Somewhere imported"), "a town no mission uses is open");
                // a loss opens nothing; a star opens the next mission
                p.record(all.get(0).id, 0, 500);
                check(!p.missionUnlocked(1), "a loss opens nothing");
                Progress before = p.copy();
                p.record(all.get(0).id, 2, 9000);
                check(p.missionUnlocked(1) && !p.missionUnlocked(2), "a star opens the next mission, only that one");
                check(p.toolUnlocked(Plan.ZONE) && p.toolUnlocked(Plan.SNIPER) && !p.toolUnlocked(Plan.ARMY), "two stars: zones and snipers");
                List<String> news = p.unlockedSince(before);
                check(news.size() == 3, "zones, snipers and mission 2: " + news);
                check(p.record(all.get(0).id, 1, 100) == false && p.stars(all.get(0).id) == 2 && p.best(all.get(0).id) == 9000, "the best is kept");
                // missions in order: each needs the one before
                Progress q = with(1, 1, 1);
                check(q.missionUnlocked(3) && !q.missionUnlocked(4), "three wins open the fourth");
                Progress gap = new Progress();
                gap.record(all.get(2).id, 3, 1);
                check(!gap.missionUnlocked(2) && gap.missionUnlocked(3), "unlocking looks only at the mission before");
                // towns follow their missions
                int river = Shots.missionIndex("river-crossing");
                Progress t = with(1, 1, 1);
                check(t.townUnlocked("Mystic") && !t.townUnlocked("Kinsale"), "Mystic opens with River Crossing (mission " + (river + 1) + ")");
                // the thresholds suit the missions: what a brief counts on is there by the time a player can reach it
                // (mission k needs k stars at least: one in each before it)
                for (int k = 0; k < all.size(); k++) {
                    Missions.Mission m = all.get(k);
                    String brief = m.base.brief.toLowerCase();
                    for (int kind = 0; kind < Plan.KINDS; kind++)
                        for (String w : BRIEF_WORDS[kind])
                            if (brief.contains(w)) {
                                check(m.base.allowed[kind], m.id + " mentions " + w + " and has them");
                                check(Progress.TOOL_STARS[kind] <= k, m.id + " counts on " + Plan.NAME[kind] + " (" + Progress.TOOL_STARS[kind]
                                        + " stars) but can be reached with " + k);
                            }
                    // with the fewest stars that reach it, every tool the mission has that unlocks by then is there
                    Progress least = new Progress();
                    for (int j = 0; j < k; j++) least.record(all.get(j).id, 1, 1);
                    check(least.missionUnlocked(k), m.id + " reachable with one star in each before it");
                    Scenario sc = m.scenario();
                    least.applyTo(sc);
                    int n = 0;
                    for (int kind = 0; kind < Plan.KINDS; kind++) if (sc.allowed[kind]) n++;
                    check(n >= 3, m.id + ": at least three tools at the least");
                }
                // every tool unlocks somewhere within the ten missions' stars, and each threshold is distinct past the start
                java.util.Set<Integer> seen = new java.util.HashSet<Integer>();
                for (int kind = 0; kind < Plan.KINDS; kind++) {
                    int s = Progress.TOOL_STARS[kind];
                    check(s <= all.size(), Plan.NAME[kind] + " unlocks within reach");
                    check(s == 0 || seen.add(s), "one unlock at a time: " + s);
                }
                // applying: a mission keeps only its unlocked tools; a quick game gets every unlocked tool
                Scenario fair = Missions.byId("county-fair").scenario();
                with(1, 1).applyTo(fair);
                check(fair.allowed[Plan.POLICE] && fair.allowed[Plan.ZONE] && fair.allowed[Plan.SNIPER] && !fair.allowed[Plan.ARMY]
                        && !fair.allowed[Plan.FENCE], "County Fair with two stars");
                Scenario first = Missions.byId("first-response").scenario();
                maxed().applyTo(first);
                check(!first.allowed[Plan.ARMY], "unlocks don't add tools a mission doesn't have");
                Scenario quick = new Scenario();
                new Progress().applyTo(quick);
                check(quick.allowed[Plan.POLICE] && !quick.allowed[Plan.ARMY], "a quick game: unlocked tools only");
            }
        });
        Tests.test("progress.upgrades", new Tests.Test() {
            public void run() throws Exception {
                Progress p = with(2, 1); // 3 points
                check(p.pointsFree() == 3, "a point a star");
                check(p.buy(Progress.U_AMMO) && p.buy(Progress.U_AMMO), "tiers 1 and 2: 1 + 2 points");
                check(!p.buy(Progress.U_AMMO) && p.pointsFree() == 0, "tier 3 needs 3 more");
                check(!p.buy(Progress.U_BUDGET), "nothing left to spend");
                p.resetUpgrades();
                check(p.pointsFree() == 3 && p.upgrades[Progress.U_AMMO] == 0, "reset: every point back");
                Progress m = maxed();
                check(m.pointsSpent() == 30 && m.pointsFree() == 0, "every upgrade takes all 30 stars: " + m.pointsSpent());
                for (int u = 0; u < Progress.UPGRADES; u++) {
                    check(m.upgrades[u] == Progress.TIERS && !m.buy(u), "three tiers at most");
                    check(Progress.U_STEP[u] * Progress.TIERS <= 30 && Progress.U_STEP[u] <= 15, "modest: " + Progress.U_NAME[u]);
                }
                // fixed in the scenario when it's set up
                Scenario sc = Missions.byId("county-line").scenario();
                int base = sc.budget;
                m.applyTo(sc);
                check(sc.budget == base * 115 / 100, "+15% budget: " + sc.budget);
                check(sc.upgrades[Progress.U_SCREEN] == 3, "kept in the scenario");
                m.resetUpgrades();
                check(sc.upgrades[Progress.U_SCREEN] == 3, "changing upgrades later doesn't touch a game set up");
                Scenario back = SaveIO.header(SaveIO.toBytes(sc, new Plan(), null)).scenario;
                check(java.util.Arrays.equals(back.upgrades, sc.upgrades) && back.budget == sc.budget, "saved with the game");
                // the effects in the simulation
                Town t = sc.buildTown();
                Sim plain = new Sim(t, Missions.byId("county-line").scenario(), new Plan()), up = new Sim(t, sc, new Plan());
                check(plain.ammoMax[Sim.POLICE] == 40 && up.ammoMax[Sim.POLICE] == 52 && up.ammoMax[Sim.ARMY] == 117, "rounds +30%");
                check(plain.roadblockHp == 600 && up.roadblockHp == 780 && up.fenceHp == 1560, "barriers +30%");
                check(plain.reinforceTicks[Plan.ARMY] == 360 && up.reinforceTicks[Plan.ARMY] == 252, "reinforcements 30% sooner");
                check(plain.screenRate == 100 && up.screenRate == 130, "screening 30% faster");
            }
        });
        Tests.test("progress.file", new Tests.Test() {
            public void run() throws Exception {
                DesktopPlatform pf = new DesktopPlatform(null);
                Progress none = Progress.load(pf);
                check(none.totalStars() == 0 && !none.damaged, "a first start (or an install from before 2.2): no progress");
                Progress p = with(3, 2, 1);
                p.record("quick", 1, 4321);
                p.buy(Progress.U_REINFORCE);
                p.buy(Progress.U_BARRIERS);
                p.save(pf);
                Progress back = Progress.load(pf);
                check(!back.damaged && back.totalStars() == 6 && back.best("quick") == 4321, "round trip");
                check(java.util.Arrays.equals(back.upgrades, p.upgrades), "upgrades kept");
                check(java.util.Arrays.equals(back.toBytes(), p.toBytes()), "the same bytes");
                // a second save keeps the first as the backup
                Progress p2 = back.copy();
                p2.record(Missions.all().get(3).id, 1, 50);
                p2.save(pf);
                check(pf.exists(Progress.BACKUP), "a backup");
                check(Progress.load(pf).totalStars() == 7, "the newest");
                // damaged: a flipped byte, then the backup is used
                byte[] b = SaveIO.read(pf, Progress.FILE);
                b[b.length / 2] ^= 0x41;
                SaveIO.write(pf, Progress.FILE, b);
                Progress fb = Progress.load(pf);
                check(fb.damaged && fb.totalStars() == 6, "the backup after damage: " + fb.totalStars());
                // both damaged (and truncated, and nonsense): a fresh start, flagged
                byte[] good = p.toBytes();
                SaveIO.write(pf, Progress.FILE, java.util.Arrays.copyOf(good, good.length - 3));
                SaveIO.write(pf, Progress.BACKUP, "not a progress file at all".getBytes("UTF-8"));
                Progress fresh = Progress.load(pf);
                check(fresh.damaged && fresh.totalStars() == 0, "nothing readable: afresh");
                for (int cut = 0; cut < good.length; cut += 3) {
                    try {
                        Progress.fromBytes(java.util.Arrays.copyOf(good, cut));
                        check(false, "a cut-off file is refused at " + cut);
                    } catch (java.io.IOException expected) {
                        // as it should
                    }
                }
                // the next save over a damaged file doesn't make it the backup
                p.save(pf);
                check(Progress.load(pf).totalStars() == 6 && !Progress.load(pf).damaged, "saved again");
                // the app reads it at start: unlocked missions show
                p.save(pf);
                Driver r = new Driver(540, 1170, 1.4f, pf);
                r.settle();
                check(r.game.progress.totalStars() == 6 && r.game.progress.missionUnlocked(3), "the game picks it up");
                // reset from settings, after asking
                r.mustTap(Game.A_SETTINGS, 0);
                r.mustTap(Game.A_RESET, 0);
                check(r.game.progress.totalStars() == 6, "not before saying yes");
                r.mustTap(Game.A_YES, Game.A_RESET);
                check(r.game.progress.totalStars() == 0 && !pf.exists(Progress.FILE) && !pf.exists(Progress.BACKUP), "reset, on disk too");
            }
        });
        Tests.test("progress.game", new Tests.Test() {
            public void run() throws Exception {
                Driver r = UiTests.driver();
                // locked missions say why and don't open
                r.mustTap(Game.A_MISSIONS, 0);
                r.mustTap(Game.A_MISSION, 1);
                check(r.game.screen == Game.S_MISSIONS, "a locked mission doesn't open");
                // a quick game: locked tools shown with their stars; a locked town can't be played
                r.game.back();
                r.settle();
                r.mustTap(Game.A_QUICK, 0);
                r.mustTap(Game.A_QUICK_ROW, 1); // the next town: a real one
                check(!r.game.quickTownOpen(), "real towns are locked at the start");
                r.mustTap(Game.A_QUICK_PLAN, 0);
                check(r.game.screen == Game.S_QUICK, "a locked town can't be played");
                r.mustTap(Game.A_QUICK_ROW, 0);
                r.mustTap(Game.A_QUICK_PLAN, 0);
                r.settle();
                check(r.game.screen == Game.S_PLAY, "a made-up town is open");
                check(!r.tap(Play.A_TOOL, Plan.ARMY), "army locked");
                r.mustTap(Play.A_LOCKED, Plan.ARMY);
                check(r.game.unhandled == 0, "a locked tool says how many stars it takes");
                // win First Response (two stars): the debrief lists what opened
                r.game.back();
                r.settle();
                Driver w = UiTests.driver();
                UiTests.go(w, "planning");
                Play p = w.game.play;
                Plan good = new Bot(Bot.GOOD, p.sc, p.town).plan();
                p.plan.items.addAll(good.items);
                w.mustTap(Play.A_START, 0);
                Bot bot = new Bot(Bot.GOOD, p.sc, p.town);
                while (p.sim.outcome == Sim.RUNNING) {
                    bot.act(p.sim);
                    p.sim.step();
                }
                w.game.debrief(p);
                w.frame(1 / 60f);
                check(w.game.screen == Game.S_DEBRIEF, "the debrief");
                int stars = w.game.progress.stars("first-response");
                check(stars >= 1, "won First Response: " + stars);
                check(w.game.lastDebrief().newPoints == stars && w.game.lastDebrief().unlocks.size() >= 2, "new: " + w.game.lastDebrief().unlocks);
                check(w.pf.exists(Progress.FILE), "saved");
                check(w.tap(Game.A_NEXT, 1), "on to the next mission");
                // upgrades bought on the progress screen
                w.game.back();
                w.game.back();
                w.settle();
                w.mustTap(Game.A_PROGRESS, 0);
                w.mustTap(Game.A_BUY, Progress.U_BUDGET);
                check(w.game.progress.upgrades[Progress.U_BUDGET] == 1, "bought");
                w.mustTap(Game.A_RESET_UPGRADES, 0);
                check(w.game.progress.upgrades[Progress.U_BUDGET] == 0 && w.game.progress.pointsFree() == stars, "refunded");
                w.mustTap(Game.A_BUY, Progress.U_BUDGET);
                check(Progress.load(w.pf).upgrades[Progress.U_BUDGET] == 1, "kept on disk");
                // and used in the next game
                w.game.back();
                w.settle();
                w.mustTap(Game.A_MISSIONS, 0);
                w.mustTap(Game.A_MISSION, 1);
                w.mustTap(Game.A_PLAN, 1);
                w.settle();
                Scenario sc = w.game.play.sc;
                check(sc.upgrades[Progress.U_BUDGET] == 1 && sc.budget == Missions.all().get(1).base.budget * 105 / 100, "the budget upgrade: " + sc.budget);
                check(sc.allowed[Plan.ZONE], "safe zones unlocked");
            }
        });
        Tests.test("sim.upgrades-determinism", new Tests.Test() {
            public void run() throws Exception {
                Scenario sc = Tests.quick("Kinsale", 2400, 2000, 21);
                sc.id = "quick";
                Progress m = maxed();
                m.applyTo(sc);
                Town t = sc.buildTown();
                Plan p = Tests.somePlan(t);
                Sim a = new Sim(t, sc, p), b = new Sim(t, sc, p);
                Tests.play(a, 1200, true);
                Tests.play(b, 1200, true);
                check(a.hash() == b.hash(), "same upgrades, same game");
                // saved and loaded mid-game, with the player's upgrades changed meanwhile: the same as straight through
                byte[] bytes = SaveIO.toBytes(sc, p, a);
                m.resetUpgrades();
                SaveIO.Loaded l = SaveIO.fromBytes(bytes);
                check(l.sim.hash() == a.hash() && l.sim.ammoMax[Sim.POLICE] == a.ammoMax[Sim.POLICE], "loaded with its own upgrades");
                Tests.play(a, 1200, false);
                Tests.play(l.sim, 1200, false);
                check(l.sim.hash() == a.hash(), "saved, loaded and played on = played straight through");
                Scenario plain = Tests.quick("Kinsale", 2400, 2000, 21);
                plain.budget = sc.budget;
                Sim c = new Sim(t, plain, p);
                Tests.play(c, 2400, true);
                check(c.hash() != a.hash(), "upgrades change the game");

            }
        });
        Tests.test("save.from-2.1", new Tests.Test() {
            public void run() throws Exception {
                // a game saved by 2.1.0 (First Response, the good plan, 1,500 steps in, checkpoints busy) loads with no
                // upgrades and plays on exactly as 2.1 played it on (3,000 more steps)
                byte[] b = java.nio.file.Files.readAllBytes(new java.io.File("desktop/testdata/save-2.1.zcs").toPath());
                SaveIO.Loaded l = SaveIO.fromBytes(b);
                check(l.scenario.id.equals("first-response") && l.sim.tick == 1500, "loaded");
                for (int u = 0; u < Progress.UPGRADES; u++) check(l.scenario.upgrades[u] == 0, "no upgrades");
                for (int k = 0; k < 3000; k++) l.sim.step();
                Sim s = l.sim;
                check(s.evacuated == 1437 && s.breaches == 0 && s.detained == 11 && s.killed == 38,
                        "as 2.1 played on: " + s.evacuated + " " + s.breaches + " " + s.detained + " " + s.killed);
            }
        });
        Tests.test("balance.upgrades", new Tests.Test() {
            public void run() throws Exception {
                // the basic plan (two squads and the alarm) with every upgrade bought mustn't earn three stars on most
                // missions: upgrades help, they don't replace a plan
                final List<Missions.Mission> all = Missions.all();
                java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newFixedThreadPool(
                        Math.max(1, Runtime.getRuntime().availableProcessors()));
                List<java.util.concurrent.Future<int[]>> jobs = new java.util.ArrayList<java.util.concurrent.Future<int[]>>();
                for (final Missions.Mission m : all)
                    jobs.add(ex.submit(() -> {
                        Scenario plain = m.scenario(), up = m.scenario();
                        maxed().applyTo(up);
                        Town t = plain.buildTown();
                        return new int[]{Bot.play(Bot.BASIC, plain, t).stars(), Bot.play(Bot.BASIC, up, t).stars()};
                    }));
                int three = 0, sum0 = 0, sum3 = 0;
                StringBuilder b = new StringBuilder();
                for (int k = 0; k < all.size(); k++) {
                    int[] r = jobs.get(k).get();
                    if (r[1] == 3) three++;
                    sum0 += r[0];
                    sum3 += r[1];
                    b.append(r[0]).append('>').append(r[1]).append(' ');
                }
                ex.shutdown();
                System.out.println("    basic bot, no upgrades > all upgrades: " + b + "(" + sum0 + " > " + sum3 + " stars, " + three + " three-star)");
                check(three * 2 < all.size(), "max upgrades don't give basic play three stars on most missions: " + three);
                check(sum3 <= sum0 + all.size(), "upgrades are modest: " + sum0 + " > " + sum3);
            }
        });
    }
}
