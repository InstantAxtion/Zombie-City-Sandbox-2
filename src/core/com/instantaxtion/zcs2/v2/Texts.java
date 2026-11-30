package com.instantaxtion.zcs2.v2;

/** The game's words: the version, What's new, How to play and the credits. Plain US English, short lines. */
public final class Texts {
    private Texts() {
    }

    /** The one place the version lives: build.sh makes versionName from it and versionCode = major*100+minor*10+patch. */
    public static final String VERSION = "2.3.0";

    public static final String NAME = "Zombie City Sandbox 2";
    public static final String TAGLINE = "Outbreak containment";

    /** What's new (Help, What's new), newest version first: the version, then its lines. */
    public static final String[][] WHATS_NEW = {
            {"2.3",
                    "Sound: gunfire for each kind of unit, groans from the zombies you can see, screams, the alarm siren, engines, warnings, and a tense background that grows with the outbreak. All made by the game itself.",
                    "Volume for everything, the effects and the background, and a sound switch, in Settings.",
                    "Vibration when you place something, lose a unit, on a breach, a warning and a win.",
                    "A clearer map: soft shadows, warmer colors, muzzle flashes, blood that fades, and pulsing rings where the infected get out.",
                    "Infection heat: a red fog where the zombies gather. Turn it on with the flame on the map.",
                    "The map glides after a flick, and zooms smoothly.",
                    "A tour on the first mission shows you the controls. Skip it, or take it again from Help.",
                    "Choose a town on a world map: a pin for each town, with your stars, what's locked, its missions and a quick game there. The list is still a tap away.",
                    "Mission cards show their town; the debrief reveals your stars one by one.",
                    "Larger text and color-blind colors in Settings. Every word fits on a small phone.",
            },
            {"2.2",
                    "Unlocks: the missions open one by one. Win a mission (one star or more) to open the next.",
                    "Tools unlock as you earn stars: police, roadblocks and checkpoints from the start, then safe zones, snipers, army squads, quarantine fences and supply points.",
                    "Quick game towns open as you win the missions played there: Mystic, Kinsale and Lindau.",
                    "Force upgrades: every star is a command point to spend on more ammunition, faster reinforcements, a bigger budget, faster checkpoints or tougher barriers. Three small tiers each, and you can take the points back.",
                    "A Progress screen: your stars, what unlocks next, the upgrades and every mission's best.",
                    "The debrief shows what you just unlocked.",
                    "Your progress is kept in its own file, with a backup copy. Reset progress is at the bottom of Settings, and asks first.",
            },
            {"2.1",
                    "Checkpoints at the town's exits screen everyone leaving: they stop the infected, but the line moves slowly and needs its staff alive.",
                    "Sniper teams on the rooftops: long range, slow fire, out of reach.",
                    "Quarantine fences: draw a line across a street to close it to everyone. A crowd of zombies can break through.",
                    "Ammunition: squads run low. A supply point or a supply truck fills them up again.",
                    "Reinforcements: call in police, soldiers or snipers mid-game. They arrive at an exit after a delay.",
                    "Safe zones are worth it now: three guards with their own rounds, the places left on the map, and a bus that takes people out of town.",
                    "Ten missions, with new towns, goals and events: a bus of infected at 8:05, a drawbridge going up, a road closing, a second outbreak.",
                    "Everyone out but zombies still about? Your squads can hunt them down to end the outbreak.",
                    "Smoother: the slow route updates are spread over several frames.",
            },
            {"2.0",
                    "Version 2.0 is a brand new game, rebuilt from the ground up.",
                    "One clear goal: contain the outbreak and save as many people as you can.",
                    "Real towns from OpenStreetMap: Mystic (Connecticut), Kinsale (Ireland) and Lindau (Germany), plus made-up towns from any seed.",
                    "Plan first: place police, soldiers, roadblocks and safe zones on a budget, then start the outbreak.",
                    "Then react live: pause, 1x, 2x or 4x, move your squads, sound the alarm and add roadblocks.",
                    "A debrief scores you on lives saved and evacuated, with up to three stars.",
                    "Thousands of people on screen, smooth on a mid-range phone.",
                    "Your game is saved when you leave and picks up where you left off.",
            },
    };

    /** How to play, as headed paragraphs: heading, then text. */
    public static final String[][] HOW_TO_PLAY = {
            {"The goal", "An outbreak is about to start in town. Keep people alive: get them out through the exits at the edge "
                    + "of the map, or into safe zones you set up. Stop the infection before it gets out of town."},
            {"1. Plan", "Before the outbreak, the clock is stopped. Pick something from the bottom bar, then tap the map to "
                    + "place it. Tap something you placed to remove it and get your money back. In a quick game you also pick "
                    + "where patient zero is. Read the brief: some missions say what's coming. Tap Start when you're ready."},
            {"Police and army", "Squads hold their post and shoot zombies in range. Police are cheap but easy to overrun. "
                    + "Soldiers shoot farther and more accurately. Gunfire is loud: it draws zombies in and scares people away."},
            {"Snipers", "A sniper team goes on a rooftop near a street. From up there they see over the roofs and hit at 90 m, "
                    + "but they fire slowly and can't be moved."},
            {"Ammunition", "Every officer, soldier and marksman carries a few dozen rounds; a squad's card shows how much is left. "
                    + "Units near a supply point refill on their own. Anywhere else, tap Resupply on the squad's card and a "
                    + "truck drives in from the nearest exit."},
            {"Checkpoints", "A checkpoint at an exit screens everyone who leaves there: the infected are stopped, so they "
                    + "can't spread it beyond town. Screening takes time, so lines form, and the staff have to survive the "
                    + "crowd. Put them on the exits nearest the outbreak."},
            {"Roadblocks and fences", "A roadblock closes a street to zombies, but lets people through. Zombies go around it "
                    + "if they can, and break it down if they can't. A quarantine fence is a line you draw with two taps: it "
                    + "closes the way to everyone. One or two zombies can't harm it, but a crowd pushing on it will."},
            {"Safe zones", "A safe zone shelters up to 250 people, guarded by three officers. People run to the nearest exit "
                    + "or open safe zone. Its bus takes people out of town, a busload at a time, which makes room for more. "
                    + "If zombies get in while nobody guards it, the people inside are in danger."},
            {"2. Watch and react", "Pause, 1x, 2x and 4x are in the bottom bar. Tap a squad, then tap the map to send it "
                    + "somewhere. Once the outbreak is confirmed (three minutes in), you can sound the alarm to tell everyone "
                    + "to leave town. With the money left you can add roadblocks, fences and checkpoints, and call in "
                    + "reinforcements: they arrive at an exit after a delay and walk to where you sent them."},
            {"Bites", "A bitten person turns into a zombie a minute or so later. Until then they look like everyone else, "
                    + "and they keep running: into crowds, into safe zones and out of town. An infected person who gets out "
                    + "of town is a breach."},
            {"Mission events", "Some missions bring trouble on a timetable: a bus of sick passengers, a bridge raised, a road "
                    + "closed, new cases somewhere else, help or money arriving. The brief lists them, and a warning shows at "
                    + "the top of the map two minutes before each one."},
            {"3. Debrief", "The game ends when the outbreak is contained, when the mission clock runs out, or when nobody is "
                    + "left to save and no squad is left to fight. If everyone is out but zombies are still about, hunt them "
                    + "down to end the outbreak, or end the operation from the menu. You score 10 points for each life "
                    + "saved, a bonus for containing the outbreak and for money left, and lose points for breaches and units "
                    + "lost. Each mission sets its targets for the stars; too many breaches and you can't earn more than one."},
            {"Unlocks and upgrades", "The first mission is open from the start; win one (a star or more) to open the "
                    + "next. Some tools unlock as your stars add up: a tool you don't have yet shows its stars in the "
                    + "planning bar. Each star is also a command point: spend them in Progress on force upgrades, three "
                    + "tiers each. A game keeps the upgrades it was planned with; Reset upgrades gives every point back."},
            {"Infection heat", "The flame button on the map shows a red fog where the zombies gather, so you can see at a "
                    + "glance where the outbreak is worst. The bitten who haven't turned yet don't show."},
            {"Controls", "Drag to move the map (a flick keeps it gliding), pinch to zoom, double tap to zoom in. The back "
                    + "button pauses the game."},
            {"Settings", "Sound and its volumes, vibration, larger text, color-blind colors (the infected in orange with a "
                    + "dark ring) and the infection heat are in Settings."},
    };

    /** Shown while a town loads, one every few seconds. */
    public static final String[] TIPS = {
            "Checkpoints at the exits stop the infected from leaving town.",
            "Gunfire draws zombies in: a squad is also bait.",
            "The bitten look like everyone else for a minute or so.",
            "Pause any time: orders can be given while paused.",
            "Squads low on ammo show an amber dot. Send a supply truck.",
            "Turn on the infection heat to see where the zombies gather.",
            "The alarm empties the town, but the infected leave with everyone.",
    };

    public static final String[][] CREDITS = {
            {"Zombie City Sandbox 2", "Version " + VERSION + ". An outbreak containment game."},
            {"Map data", "Real towns are made from OpenStreetMap data. Map data © OpenStreetMap contributors, available under "
                    + "the Open Database License (ODbL) 1.0. See openstreetmap.org/copyright."},
            {"Towns", "Mystic, Connecticut, USA. Kinsale, County Cork, Ireland. Lindau (Bodensee), Bavaria, Germany. "
                    + "Generated towns are made up: any likeness to a real place is chance."},
            {"World map", "Made with Natural Earth: free vector and raster map data at naturalearthdata.com (public domain). "
                    + "The made-up towns' places on it are made up too."},
            {"Privacy", "The game works offline. It doesn't collect or send anything."},
    };
}
