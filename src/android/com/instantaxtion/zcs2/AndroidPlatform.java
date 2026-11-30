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

/** The phone: assets, the app's own files, settings and vibration. */
final class AndroidPlatform implements Platform {
    private final Activity act;
    private final SharedPreferences prefs;

    AndroidPlatform(Activity act) {
        this.act = act;
        prefs = act.getSharedPreferences("zcs2v2", Context.MODE_PRIVATE);
    }

    public GImage newImage(int w, int h, boolean opaque) { return new AndroidImage(w, h, opaque); }

    public float density() { return act.getResources().getDisplayMetrics().density; }

    public InputStream openAsset(String name) throws IOException { return act.getAssets().open(name); }

    public InputStream openRead(String name) throws IOException { return new FileInputStream(new File(act.getFilesDir(), name)); }

    public OutputStream openWrite(String name) throws IOException { return new FileOutputStream(new File(act.getFilesDir(), name)); }

    public boolean exists(String name) { return new File(act.getFilesDir(), name).exists(); }

    public void delete(String name) { new File(act.getFilesDir(), name).delete(); }

    public boolean rename(String from, String to) {
        File t = new File(act.getFilesDir(), to);
        t.delete();
        return new File(act.getFilesDir(), from).renameTo(t);
    }

    public String pref(String key, String def) { return prefs.getString(key, def); }

    public void setPref(String key, String value) { prefs.edit().putString(key, value).apply(); }

    @SuppressWarnings("deprecation")
    public void vibrate(int ms) {
        try {
            Vibrator v = (Vibrator) act.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(ms);
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    public void vibrate(long[] pattern) {
        try {
            Vibrator v = (Vibrator) act.getSystemService(Context.VIBRATOR_SERVICE);
            if (v != null) v.vibrate(pattern, -1);
        } catch (Throwable ignored) {
        }
    }

    public void exit() {
        act.finish();
    }
}
