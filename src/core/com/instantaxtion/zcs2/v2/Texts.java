package com.instantaxtion.zcs2.v2;

/** The game's words: the version, What's new, How to play and the credits. Plain US English, short lines. */
public final class Texts {
    private Texts() {
    }

    /** The one place the version lives: build.sh makes versionName from it and versionCode = major*100+minor*10+patch. */
    public static final String VERSION = "3.0.2";

    public static final String NAME = "Zombie City Sandbox 2";
    public static final String TAGLINE = "Wall in, hold out, save the town";

    /** What's new (Help, What's new), newest version first: the version, then its lines. */
    public static final String[][] WHATS_NEW = {
            {"3.0.2",
                    "No limit on what you place: as many havens, lanes, rally points, units, hazards and gates as your money buys, and every precinct and loudspeaker you wall in works.",
                    "Havens look like walled safe zones: the loop you draw becomes a clean shape that follows the streets, with a light tint inside and a solid wall line round it, thicker as it gets stronger. Gates show as gaps with a sign; hurt walls crack and turn amber, then red; a fallen stretch shows a warning.",
                    "While you draw a haven you see the shape it makes and what it costs before you lift your finger.",
                    "People and zombies are easy to see at every zoom: bigger, solid dots in a dark outline, zombies a bright red and bigger, the panicked amber, the safe green.",
                    "The Extra havens edge is now Free havens: havens after the first cost no extra $100.",
            },
            {"3.0.1",
                    "Battles end on their own, mostly in 8 to 20 minutes: a broken horde collapses, and when every haven has fallen the stage is decided at once.",
                    "The outbreak spreads faster: zombies fan out to people who haven't seen them yet, and people who ran tire for a few seconds.",
                    "Fairer later stages: more money on the bigger maps, stronger walls (500 to 8,000 HP), only ten zombies can batter one stretch of wall at a time, and swarm knots sized to the crowd.",
                    "Covering the whole town with guns no longer starts the outbreak under them: it starts where they reach least.",
                    "Clearer screens: the stage card says what you need to save, the loadout's lines fit, and the countdown says when the horde is broken.",
            },
            {"3.0",
                    "A new way to play. Plan with the clock stopped: draw havens with your finger, give them gates, put riflemen, marksmen and autoguns on real buildings, lay hazards in the streets. Then press Ready and hold out.",
                    "Havens: walls with strength you can raise, gates people use to get in. Lose one wall and the whole haven falls.",
                    "Buildings matter: bigger ones reach farther, taller ones let marksmen and mortars see farther, and special buildings (precincts, loudspeakers, armories, relay masts, airlifts and more) work when a haven closes round them.",
                    "Abilities bought with skill points before the battle: air drops, bomb runs, choppers, a gunship and more. There's no money in battle.",
                    "Zombies grow tougher by the minute, cross water only on bridges (which you can bring down), and mutate from stage 2.",
                    "Campaigns: five stages on one town, each a bigger piece of it. Badges from Grit to Legend by the share you save.",
                    "Free play anywhere in the world: tap the world map and the game fetches the place from OpenStreetMap, then plays it offline. Change the rules if you like.",
                    "Difficulty: Fixed or Adaptive, and Normal, Hard or Brutal.",
                    "Sound made by the game itself, vibration, a world map, a guided first stage, larger text and color-blind colors.",
                    "Saves and progress from version 2 don't carry over: it's a different game.",
            },
            {"2.2",
                    "Unlocks: missions opened one by one, tools unlocked by stars, force upgrades bought with command points.",
                    "A Progress screen, and a progress file with a backup copy.",
            },
            {"2.1",
                    "Checkpoints, snipers, quarantine fences, ammunition and supply, reinforcements, safe zones with buses, and ten missions.",
            },
            {"2.0",
                    "A brand new game: real towns from OpenStreetMap, planning on a budget, then the outbreak in real time.",
            },
    };

    /** How to play, as headed paragraphs: heading, then text. */
    public static final String[][] HOW_TO_PLAY = {
            {"The goal", "An outbreak is about to start somewhere in town. When it does, zombies bite people and every bite "
                    + "makes a new zombie. Kill every zombie and save as many people as you can. People count as saved if "
                    + "they're inside a haven that holds, or were flown or lifted out. Fall under the stage's minimum and the "
                    + "stage is lost."},
            {"Planning", "The clock is stopped while you plan. Money comes with the town: more people, more money. Pick a "
                    + "tool at the bottom and use it on the map. Undo takes back the last change; Remove takes anything "
                    + "back for its full price."},
            {"Havens", "Pick Haven and drag a loop round an area with your finger: it becomes a clean shape that follows "
                    + "the streets, and you see it and its price before you let go. Walls cost $2 a plot. Build as many "
                    + "havens as you can pay for: each after the first costs $100 more. People living inside start safe. "
                    + "Add gates (tap a wall) or nobody outside can get in. Zombies "
                    + "attack walls, the weakest first: if any part falls, the whole haven is breached and its people "
                    + "scatter. Level up the sides they'll hit. A haven inside another is a last line."},
            {"Units", "Riflemen, marksmen and autoguns go on buildings. Bigger buildings reach farther; taller ones help "
                    + "marksmen and mortars. A unit on a building at least half inside a haven reloads for free; outside "
                    + "it costs 20% more, gets 3 reloads and needs 12 s to set up. Autoguns never reload. Drag to aim a "
                    + "marksman's cone."},
            {"Special buildings", "Turn on Classes (the tiles button) to see them. A class building works only when a "
                    + "haven closes all the way round it: precincts send out officers, loudspeakers call people to your "
                    + "gates, relay masts extend reach, markets and surplus houses make units cheaper, workshops mend "
                    + "walls, airlifts fly people out, armories arm people if their haven falls."},
            {"People", "Calm people (white) mill about; seeing a zombie or gunfire makes them wary, then panicked (amber): "
                    + "they run, and head for a gate if one is near. The safe are green; zombies are the bigger red dots. "
                    + "Lanes and rally points lead calm people along the streets to where you want them. There's no limit "
                    + "on how many you place, or on anything else: only money."},
            {"Skill points", "Open Loadout to buy ability levels: they're the only thing you can call on in battle. "
                    + "Points left unspent are lost."},
            {"The battle", "Press Ready. Pause and ½× to 4× are at the bottom. Tap an ability, then the map. Tap a unit "
                    + "to look at it; tap officers to switch Guard and Pursue. Charges go off with Detonate, after 15 s."},
            {"Zombies", "They follow the streets toward people and walls, cross water only on bridges, and grow tougher "
                    + "every minute (to 30 hp on Normal). From stage 2 swarm knots turn them into bloaters (burst on "
                    + "walls), plated (shrug off bullets) and divers (swim)."},
            {"The end", "When every zombie is dead you win. If things go quiet for 10 s, the stragglers collapse 30 s "
                    + "later; once the horde is broken (a twentieth of it left), they collapse 40 s later whatever they do. "
                    + "If the zombies left can't reach anyone (a fallen bridge), you win after a minute. If every haven "
                    + "falls, it's over: won only if enough were flown out first."},
    };

    /** Shown while a town loads, one every few seconds. */
    public static final String[] TIPS = {
            "A haven with no gate keeps everyone outside out.",
            "Zombies go for the weakest stretch of wall: level up the sides that face them.",
            "Big buildings make long-reaching riflemen posts.",
            "Marksmen shoot only inside their cone: drag to aim it.",
            "Bring a bridge down and the horde has to go round.",
            "Zombies get tougher every minute: the first minutes count most.",
            "Lanes lead calm people to your gates; panicked people don't listen.",
            "Turn on Classes to find special buildings worth walling in.",
    };

    public static final String[][] CREDITS = {
            {"Zombie City Sandbox 2", "Version " + VERSION + ". A plan-then-hold-out outbreak game."},
            {"Map data", "Real towns are made from OpenStreetMap data. Map data © OpenStreetMap contributors, available under "
                    + "the Open Database License (ODbL) 1.0. See openstreetmap.org/copyright."},
            {"Places you pick", "Fetched once from the Overpass API (overpass-api.de) over the internet, then kept on your "
                    + "phone. Nothing about you is sent: only the map box asked for."},
            {"Towns", "Mystic, Connecticut, USA. Kinsale, County Cork, Ireland. Lindau (Bodensee), Bavaria, Germany. "
                    + "Made-up towns are made up: any likeness to a real place is chance."},
            {"World map", "Made with Natural Earth: free vector and raster map data at naturalearthdata.com (public domain). "
                    + "The made-up towns' places on it are made up too."},
            {"Privacy", "The game collects nothing. It goes online only when you ask it to fetch a place."},
    };
}
