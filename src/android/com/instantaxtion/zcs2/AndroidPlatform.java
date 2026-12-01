package com.instantaxtion.zcs2;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Vibrator;

import com.instantaxtion.zcs2.v2.GImage;
import com.instantaxtion.zcs2.v2.Platform;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * The phone: assets, the app's own files, settings and vibration. It holds the application's context, not the
 * activity's (the game and its static map list outlive an activity that's recreated), and the activity only weakly,
 * to leave the app.
 */
final class AndroidPlatform implements Platform {
    private final Context app;
    private final java.lang.ref.WeakReference<Activity> act;
    private final SharedPreferences prefs;
    private final File files;

    AndroidPlatform(Activity act) {
        this.app = act.getApplicationContext();
        this.act = new java.lang.ref.WeakReference<Activity>(act);
        prefs = app.getSharedPreferences("zcs2v2", Context.MODE_PRIVATE);
        files = app.getFilesDir();
    }

    public GImage newImage(int w, int h, boolean opaque) { return new AndroidImage(w, h, opaque); }

    public float density() { return app.getResources().getDisplayMetrics().density; }

    public InputStream openAsset(String name) throws IOException { return app.getAssets().open(name); }

    public InputStream openRead(String name) throws IOException { return new FileInputStream(new File(files, name)); }

    public OutputStream openWrite(String name) throws IOException {
        File f = new File(files, name);
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory()) dir.mkdirs();
        return new FileOutputStream(f);
    }

    public boolean exists(String name) { return new File(files, name).exists(); }

    public void delete(String name) { new File(files, name).delete(); }

    /** rename(2): replaces {@code to} in one step, so there's never a moment with neither file (nothing deleted first). */
    public boolean rename(String from, String to) {
        File t = new File(files, to);
        File dir = t.getParentFile();
        if (dir != null && !dir.isDirectory()) dir.mkdirs();
        return new File(files, from).renameTo(t);
    }

    public String pref(String key, String def) { return prefs.getString(key, def); }

    public void setPref(String key, String value) { prefs.edit().putString(key, value).apply(); }

    @SuppressWarnings("deprecation")
    public void vibrate(int ms) {
        try {
            Vibrator v = (Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(ms);
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    public void vibrate(long[] pattern) {
        try {
            Vibrator v = (Vibrator) app.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(pattern, -1);
        } catch (Throwable ignored) {
        }
    }

    public void exit() {
        Activity a = act.get();
        if (a != null) a.finish();
    }
}
