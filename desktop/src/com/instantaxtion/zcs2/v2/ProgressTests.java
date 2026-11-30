package com.instantaxtion.zcs2.v2;

import java.util.List;

import static com.instantaxtion.zcs2.v2.Tests.check;

/** Progress: stages open in order, unlocks by stages and campaigns cleared, adaptive difficulty, the file. */
final class ProgressTests {
    private ProgressTests() {
    }

    /** A progress with the first n stages of campaign c cleared at this badge. */
    static Progress with(int campaign, int stages, int badge) {
        Progress p = new Progress();
        for (int s = 1; s <= stages; s++) {
            Scenario sc = Campaign.all().get(campaign).stage(campaign, s);
            float share = badge == 6 ? 0.7f : badge == 5 ? 0.45f : badge == 4 ? 0.3f : badge == 3 ? 0.2f : badge == 2 ? 0.1f : 0.05f;
            p.record(sc, true, share);
        }
        return p;
    }

    static void register() {
        Tests.test("progress.unlocks", new Tests.Test() {
            public void run() {
                Progress p = new Progress();
                check(p.stageOpen(0, 1) && !p.stageOpen(0, 2), "stage 1 open, stage 2 not");
                check(p.campaignOpen(0) && p.campaignOpen(1) && !p.campaignOpen(2), "two campaigns open at first");
                check(p.unitOpen(Rules.RIFLEMEN) && p.unitOpen(Rules.MARKSMAN) && p.unitOpen(Rules.AUTOGUN), "the basic units");
                check(!p.unitOpen(Rules.MORTAR) && !p.unitOpen(Rules.LONGGUN), "artillery is earned");
                check(p.abilityOpen(Rules.AB_DROP) && p.abilityOpen(Rules.AB_BOMB), "air drops and bomb runs from the start");
                check(!p.hardOpen() && !p.edgeOpen(1), "no Hard, no edges yet");
                Scenario s1 = Campaign.all().get(0).stage(0, 1);
                List<String> lost = p.record(s1, false, 0.5f);
                check(lost.isEmpty() && !p.stageOpen(0, 2), "a loss opens nothing");
                check(p.get(s1.id).losses == 1, "a loss in a row counts");
                List<String> got = p.record(s1, true, 0.3f);
                check(p.stageOpen(0, 2) && got.contains(Rules.UNIT_NAME[Rules.MORTAR]), "a win opens the next stage and the mortar: " + got);
                check(p.badge(s1.id) == 4 && p.get(s1.id).losses == 0, "badge kept, the losses wound back");
                p.record(s1, true, 0.1f);
                check(p.badge(s1.id) == 4, "the best badge stays");
                Progress all = with(0, 5, 3);
                check(all.campaignCleared(0) && all.campaignsCleared() == 1, "a whole campaign");
                check(all.hardOpen() && all.edgeOpen(1) && all.campaignOpen(2), "Hard, an edge and the next campaign");
                // unranked games change nothing
                Scenario free = new Scenario();
                free.moneyMul = 2;
                check(!free.ranked() && all.record(free, true, 1).isEmpty(), "rule changes: unranked");
                // what a scenario gets
                Scenario sc = Campaign.all().get(0).stage(0, 2);
                new Progress().applyTo(sc);
                check(!sc.units[Rules.MORTAR] && sc.units[Rules.RIFLEMEN], "locked units stay locked in the game");
                sc.difficulty = Rules.BRUTAL;
                new Progress().applyTo(sc);
                check(sc.difficulty == Rules.NORMAL, "no Brutal before a campaign is cleared");
            }
        });
        Tests.test("progress.adaptive", new Tests.Test() {
            public void run() {
                Progress p = new Progress();
                Scenario s = Campaign.all().get(0).stage(0, 1);
                s.adaptive = true;
                for (int k = 0; k < 5; k++) p.record(s, false, 0);
                Scenario next = Campaign.all().get(0).stage(0, 1);
                next.adaptive = true;
                p.applyTo(next);
                check(next.assist == Rules.ASSIST_MAX, "losses raise the assist, to 3 at most: " + next.assist);
                check(next.money(3000) > Rules.money(3000) && next.growth() < Rules.hpGrowth(Rules.NORMAL), "more money, slower zombies");
                Scenario fixed = Campaign.all().get(0).stage(0, 1);
                p.applyTo(fixed);
                check(fixed.assist == 0, "Fixed never eases off");
            }
        });
        Tests.test("progress.file", new Tests.Test() {
            public void run() throws Exception {
                DesktopPlatform pf = new DesktopPlatform(null);
                Progress p = with(0, 3, 5);
                p.save(pf);
                Progress back = Progress.load(pf);
                check(!back.damaged && back.stagesCleared() == 3 && back.badge(Campaign.key(0, 2)) == 5, "read back");
                p.record(Campaign.all().get(0).stage(0, 4), true, 0.5f);
                p.save(pf);
                check(pf.exists(Progress.BACKUP), "the last good file kept as a backup");
                // damage the main file: the backup is read, and says so
                byte[] data = SaveIO.read(pf, Progress.FILE);
                data[data.length / 2] ^= 0x20;
                SaveIO.write(pf, Progress.FILE, data);
                Progress d = Progress.load(pf);
                check(d.damaged && d.stagesCleared() == 3, "the backup, flagged: " + d.stagesCleared());
                boolean refused = false;
                try {
                    Progress.fromBytes(data);
                } catch (java.io.IOException e) {
                    refused = true;
                }
                check(refused, "a damaged file is refused (CRC)");
                Progress.erase(pf);
                check(!pf.exists(Progress.FILE) && !pf.exists(Progress.BACKUP), "erased");
                check(Progress.load(pf).stagesCleared() == 0 && !Progress.load(pf).damaged, "nothing: a fresh start");
            }
        });
    }
}
