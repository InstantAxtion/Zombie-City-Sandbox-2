package com.instantaxtion.zcs2.v2;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;
import java.util.Map;

/** The desktop: files in a folder, settings in memory (or a properties file), assets from ./assets. */
public final class DesktopPlatform implements Platform {
    final File dir;
    float density = 1;
    final Map<String, String> prefs = new HashMap<String, String>();
    public int vibrations;

    /** dir: where the game's own files go (null: an in-memory-only temp folder). */
    public DesktopPlatform(File dir) {
        if (dir == null) {
            try {
                dir = File.createTempFile("zcs2", "");
                dir.delete();
            } catch (IOException e) {
                dir = new File("build/tmp-zcs2");
            }
        }
        dir.mkdirs();
        this.dir = dir;
    }

    public GImage newImage(int w, int h, boolean opaque) {
        return new DesktopGfx.Img(w, h);
    }

    public float density() {
        return density;
    }

    public InputStream openAsset(String name) throws IOException {
        File f = new File("assets", name);
        if (!f.isFile()) f = new File(System.getProperty("zcs2.assets", "assets"), name);
        return new FileInputStream(f);
    }

    public InputStream openRead(String name) throws IOException {
        return new FileInputStream(new File(dir, name));
    }

    public OutputStream openWrite(String name) throws IOException {
        File f = new File(dir, name);
        f.getParentFile().mkdirs();
        return new FileOutputStream(f);
    }

    public boolean exists(String name) {
        return new File(dir, name).exists();
    }

    public void delete(String name) {
        new File(dir, name).delete();
    }

    public boolean rename(String from, String to) {
        File t = new File(dir, to);
        t.getParentFile().mkdirs();
        if (new File(dir, from).renameTo(t)) return true;
        t.delete(); // (Windows won't rename over a file)
        return new File(dir, from).renameTo(t);
    }

    public String pref(String key, String def) {
        String v = prefs.get(key);
        return v == null ? def : v;
    }

    public void setPref(String key, String value) {
        prefs.put(key, value);
    }

    public void vibrate(int ms) {
        vibrations++;
    }

    public void vibrate(long[] pattern) {
        vibrations++;
        patterns++;
    }

    public int patterns;

    public void exit() {
        System.exit(0);
    }
}
