package com.instantaxtion.zcs2;

/**
 * Names for places and people, from content.ini's [names] lists (Data). People's names come from their id and the
 * seed, so they never need saving.
 */
public final class Names {
    private static String[] pre() {
        return Data.names("placePrefixes");
    }

    public static String place(Rng rng, int kind) {
        String[] PRE = pre(), SUF = Data.names("placeSuffixes");
        String base = PRE[rng.nextInt(PRE.length)] + SUF[rng.nextInt(SUF.length)];
        switch (kind) {
            case Region.S_CITY: return (rng.chance(0.4f) ? "New " : rng.chance(0.3f) ? "Port " : "") + base;
            case Region.S_BASE: return "Fort " + PRE[rng.nextInt(PRE.length)] + (rng.chance(0.5f) ? "e" : "");
            case Region.S_PRISON: return PRE[rng.nextInt(PRE.length)] + " County Prison";
            case Region.S_AIRBASE: return PRE[rng.nextInt(PRE.length)] + " Air Force Base";
            case Region.S_NAVAL: return "Naval Station " + PRE[rng.nextInt(PRE.length)] + SUF[rng.nextInt(SUF.length)];
            case Region.S_AIRPORT: return base + " International Airport";
            case Region.S_CAMP: return base + " Camp";
            case Region.S_HOLDOUT: return base + " Holdout";
            default: return base;
        }
    }

    public static String state(Rng rng) {
        String[] PRE = pre(), STATE_SUF = Data.names("stateSuffixes");
        String p = PRE[rng.nextInt(PRE.length)];
        return p + STATE_SUF[rng.nextInt(STATE_SUF.length)];
    }

    public static String country(Rng rng) {
        String[] f = Data.names("countryForms");
        return f[rng.nextInt(f.length)] + " " + state(rng);
    }

    public static String person(long seed, int id) {
        String[] first = Data.names("first"), last = Data.names("last");
        return first[Rng.hashInt(seed, id, 1, first.length)] + " " + last[Rng.hashInt(seed, id, 2, last.length)];
    }

    public static String surname(long seed, int id) {
        String[] last = Data.names("last");
        return last[Rng.hashInt(seed, id, 2, last.length)];
    }

    // the police radio alphabet, for the callsigns as the player reads them
    private static final String[] COP_WORDS = {"Adam", "Boy", "Charles", "David", "Edward", "Frank", "George", "Henry", "Ida", "John", "King",
            "Lincoln", "Mary", "Nora", "Ocean", "Paul", "Queen", "Robert", "Sam", "Tom", "Union", "Victor", "William", "X-ray", "Young", "Zebra"};

    /**
     * A text as the player reads it: the police callsigns ("Unit 12-A", which read like placeholders) said the way
     * a dispatcher would ("Adam 12"). Display only: the names kept in the game don't change.
     */
    private static final java.util.regex.Pattern OF_DEAD = java.util.regex.Pattern.compile(
            "\\b(masse?s?|thousands|hundreds|dozens|numbers?|pack|full|clear|free|short|street|middle|nest|count|sums|share|strain|kind|arms|horde|crowd|wave|swarm|lot) of the dead");

    public static String readable(String s) {
        if (s == null) return s;
        if (s.indexOf("dead") >= 0) {
            // one word for them everywhere the player reads: zombies
            // (a word that needs its "of": "a mass of zombies", "clear of zombies"; "none"/"each" read differently)
            if (s.indexOf(" of the dead") >= 0) {
                s = OF_DEAD.matcher(s).replaceAll("$1 of zombies");
                s = s.replace("None of the dead", "No zombies").replace("none of the dead", "no zombies")
                        .replace("Each of the dead", "Each zombie").replace("each of the dead", "each zombie").replace("One of the dead", "A zombie");
            }
            s = s.replace("one of the dead", "a zombie").replace("of the dead", "zombies").replace("The dead", "Zombies").replace("the dead", "zombies").replace("zombies round ", "zombies around ");
        }
        if (s.indexOf("Unit ") < 0) return s;
        StringBuilder b = new StringBuilder(s.length());
        int i = 0, n = s.length();
        while (i < n) {
            int k = s.indexOf("Unit ", i);
            // "Unit " then two digits, a dash and a capital letter, standing alone
            if (k < 0 || k + 9 > n || !Character.isDigit(s.charAt(k + 5)) || !Character.isDigit(s.charAt(k + 6)) || s.charAt(k + 7) != '-'
                    || s.charAt(k + 8) < 'A' || s.charAt(k + 8) > 'Z' || (k + 9 < n && Character.isLetterOrDigit(s.charAt(k + 9)))
                    || (k > 0 && Character.isLetterOrDigit(s.charAt(k - 1)))) {
                int e = k < 0 ? n : k + 5;
                b.append(s, i, e);
                i = e;
                continue;
            }
            b.append(s, i, k).append(COP_WORDS[s.charAt(k + 8) - 'A']).append(' ').append(s, k + 5, k + 7);
            i = k + 9;
        }
        return b.toString();
    }

    /** A radio callsign for a squad or vehicle. */
    public static String callsign(int faction, int id) {
        if (faction == Content.COP) return "Unit " + (10 + id % 90) + "-" + (char) ('A' + (id / 90) % 26);
        String[] alpha = Data.names("callsigns");
        return alpha[id % alpha.length] + " " + (1 + id / alpha.length);
    }
}
