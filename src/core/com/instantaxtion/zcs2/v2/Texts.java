package com.instantaxtion.zcs2.v2;

/** The game's words: the version, What's new, How to play and the credits. Plain US English, short lines. */
public final class Texts {
    private Texts() {
    }

    /** The one place the version lives: build.sh makes versionName from it and versionCode = major*100+minor*10+patch. */
    public static final String VERSION = "2.0.0";

    public static final String NAME = "Zombie City Sandbox 2";
    public static final String TAGLINE = "Outbreak containment";

    /** What's new in this version (Help, What's new). */
    public static final String[] WHATS_NEW = {
            "Version 2.0 is a brand new game, rebuilt from the ground up.",
            "One clear goal: contain the outbreak and save as many people as you can.",
            "Real towns from OpenStreetMap: Mystic (Connecticut), Kinsale (Ireland) and Lindau (Germany), plus made-up towns from any seed.",
            "Plan first: place police, soldiers, roadblocks and safe zones on a budget, then start the outbreak.",
            "Then react live: pause, 1x, 2x or 4x, move your squads, sound the alarm and add roadblocks.",
            "A debrief scores you on lives saved and evacuated, with up to three stars.",
            "Four missions and a quick game on any town.",
            "Thousands of people on screen, smooth on a mid-range phone.",
            "Your game is saved when you leave and picks up where you left off.",
    };

    /** How to play, as headed paragraphs: heading, then text. */
    public static final String[][] HOW_TO_PLAY = {
            {"The goal", "An outbreak is about to start in town. Keep people alive: get them out through the exits at the edge "
                    + "of the map, or into safe zones you set up. Stop the infection before it gets out of town."},
            {"1. Plan", "Before the outbreak, the clock is stopped. Pick something from the bottom bar, then tap the map to "
                    + "place it. Tap something you placed to remove it and get your money back. In a quick game you also pick "
                    + "where patient zero is. Tap Start when you're ready."},
            {"Police and army", "Squads hold their post and shoot zombies in range. Police are cheap but easy to overrun. "
                    + "Soldiers shoot farther and more accurately. Gunfire is loud: it draws zombies in and scares people away."},
            {"Roadblocks", "A roadblock closes a street to zombies, but lets people through. Zombies go around it if they can, "
                    + "and break it down if they can't. Use them to shape where the outbreak goes."},
            {"Safe zones", "A safe zone shelters up to 250 people. People run to the nearest exit or open safe zone. Keep "
                    + "a squad close: if zombies get in with nobody guarding it, the people inside are in danger."},
            {"2. Watch and react", "Pause, 1x, 2x and 4x are in the bottom bar. Tap a squad, then tap the map to send it "
                    + "somewhere. Once the outbreak is confirmed (three minutes in), you can sound the alarm to tell everyone "
                    + "to leave town. You can add roadblocks and squads with the money you have left."},
            {"Bites", "A bitten person turns into a zombie a minute or so later. Until then they look like everyone else, "
                    + "and they keep running: into crowds, into safe zones and out of town. An infected person who gets out "
                    + "of town is a breach."},
            {"3. Debrief", "The game ends when the outbreak is contained, when nobody is left in town to save, or when the "
                    + "mission clock runs out. You score 10 points for each life saved, a bonus for containing the "
                    + "outbreak and for money left, and lose points for breaches and units lost. Too many breaches and "
                    + "you can't earn more than one star."},
            {"Controls", "Drag to move the map, pinch to zoom, double tap to zoom in. The back button pauses the game."},
    };

    public static final String[][] CREDITS = {
            {"Zombie City Sandbox 2", "Version " + VERSION + ". An outbreak containment game."},
            {"Map data", "Real towns are made from OpenStreetMap data. Map data © OpenStreetMap contributors, available under "
                    + "the Open Database License (ODbL) 1.0. See openstreetmap.org/copyright."},
            {"Towns", "Mystic, Connecticut, USA. Kinsale, County Cork, Ireland. Lindau (Bodensee), Bavaria, Germany. "
                    + "Generated towns are made up: any likeness to a real place is chance."},
            {"Privacy", "The game works offline. It doesn't collect or send anything."},
    };
}
