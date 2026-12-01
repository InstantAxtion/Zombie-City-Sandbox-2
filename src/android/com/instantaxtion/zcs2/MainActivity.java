package com.instantaxtion.zcs2;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.media.AudioManager;

import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.instantaxtion.zcs2.v2.Game;
import com.instantaxtion.zcs2.v2.Texts;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Arrays;

/**
 * The app: one activity holding the game's view. It keeps the game full screen and out of a camera cutout, saves
 * when the app is put away, passes the back button on, and writes down a crash to offer next time. (Its class name
 * is the same as in 1.x, so home-screen shortcuts keep working after the update.)
 */
public class MainActivity extends Activity {
    private static final int NIGHT = 0xFF0A0D12; // res/values/colors.xml "night"

    private Game game;
    private GameView view;
    private FrameLayout frame;
    private Object backCallback;
    private AndroidAudio audio;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        recordCrashes(getApplicationContext());
        // (the screen is kept on only in planning and battles: GameView asks the game each frame)
        game = new Game(new AndroidPlatform(this));
        frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.BLACK);
        frame.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                // edge to edge (always, from Android 15): the map is drawn under a notch, a camera hole and the
                // system bars, and the game keeps its bars and buttons clear of them and of the home gesture's strip
                // (the safe area); at the sides (a landscape cutout or navigation bar) the view is inset
                int[] c = Compat.safeInsets(insets);
                v.setPadding(c[0], 0, c[2], 0);
                game.setInsets(c[1], c[3]);
                return insets;
            }
        });
        setContentView(frame);
        view = new GameView(this, game);
        frame.addView(view);
        getWindow().setBackgroundDrawable(new ColorDrawable(NIGHT));
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        audio = new AndroidAudio(this, game.mixer);
        immersive();
        backCallback = Compat.registerBack(this, new Runnable() {
            public void run() {
                back();
            }
        });
        offerCrashReport();
    }

    @SuppressWarnings("deprecation")
    private void immersive() {
        if (Build.VERSION.SDK_INT >= 19) {
            int flags = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
            frame.setSystemUiVisibility(flags);
            view.setSystemUiVisibility(flags);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus) immersive();
    }

    @Override
    protected void onPause() {
        super.onPause();
        view.pause();
        game.onPause();
        audio.stop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        view.resume();
        audio.start();
        immersive();
    }

    @Override
    protected void onDestroy() {
        Compat.unregisterBack(this, backCallback);
        backCallback = null;
        super.onDestroy();
    }

    /** Before Android 13 (and on 13-15 without the callback): the back button. */
    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        back();
    }

    /** The game decides what back means on its screen (close a sheet, pause, go up a screen); on the menu it leaves. */
    private void back() {
        if (!game.back()) finish();
    }

    /** Short of memory in the background: the game's saved, so the map's tiles can go. */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) game.trimMemory();
    }

    // ------------------------------------------------------------------ crashes

    private static boolean crashHandlerSet;
    private static final int KEEP_REPORTS = 5;

    private static File crashDir(Context ctx) {
        return new File(ctx.getFilesDir(), "crash");
    }

    /**
     * If the app is ever closed by an error, what went wrong is written to the app's own files (crash/), to show next
     * time with an offer to share it. Nothing leaves the phone unless the player sends it.
     */
    private static void recordCrashes(final Context ctx) {
        if (crashHandlerSet) return;
        crashHandlerSet = true;
        final Thread.UncaughtExceptionHandler before = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override
            public void uncaughtException(Thread t, Throwable e) {
                try {
                    StringWriter sw = new StringWriter();
                    PrintWriter pw = new PrintWriter(sw);
                    pw.println(Texts.NAME + " " + Texts.VERSION);
                    pw.println("Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + "), " + Build.MANUFACTURER + " " + Build.MODEL);
                    Runtime r = Runtime.getRuntime();
                    pw.println("Memory: " + ((r.totalMemory() - r.freeMemory()) >> 20) + " of " + (r.maxMemory() >> 20) + " MB");
                    pw.println("Time: " + new java.util.Date());
                    pw.println("Thread: " + t.getName());
                    e.printStackTrace(pw);
                    pw.flush();
                    File dir = crashDir(ctx);
                    if (dir.isDirectory() || dir.mkdirs()) {
                        FileWriter out = new FileWriter(new File(dir, "crash-" + System.currentTimeMillis() + ".txt"));
                        out.write(sw.toString());
                        out.close();
                        File[] all = dir.listFiles();
                        if (all != null && all.length > KEEP_REPORTS) {
                            Arrays.sort(all);
                            for (int i = 0; i < all.length - KEEP_REPORTS; i++) all[i].delete();
                        }
                    }
                } catch (Throwable ignored) {
                }
                if (before != null) before.uncaughtException(t, e);
            }
        });
    }

    /** The newest crash report not yet shown, offered for reading, copying or sharing. */
    private void offerCrashReport() {
        File[] all = crashDir(this).listFiles();
        if (all == null || all.length == 0) return;
        Arrays.sort(all);
        File file = all[all.length - 1];
        if (!file.getName().endsWith(".txt")) return;
        StringBuilder sb = new StringBuilder();
        try {
            java.io.BufferedReader in = new java.io.BufferedReader(new FileReader(file));
            String line;
            for (int n = 0; (line = in.readLine()) != null && n < 200; n++) sb.append(line).append('\n');
            in.close();
        } catch (java.io.IOException ignored) {
        }
        for (File f : all) f.renameTo(new File(f.getParentFile(), f.getName().replace(".txt", ".seen")));
        if (sb.length() == 0) return;
        final String report = sb.toString();
        TextView text = new TextView(this);
        text.setText(report);
        text.setTextIsSelectable(true);
        text.setTextSize(11);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        text.setPadding(pad, pad / 2, pad, pad / 2);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(text);
        new AlertDialog.Builder(this)
                .setTitle("The game closed unexpectedly last time")
                .setMessage("Sorry. This is what went wrong. Nothing was sent anywhere: share it with the developer if you'd like it fixed.")
                .setView(scroll)
                .setPositiveButton("Share", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        try {
                            Intent send = new Intent(Intent.ACTION_SEND);
                            send.setType("text/plain");
                            send.putExtra(Intent.EXTRA_SUBJECT, Texts.NAME + " " + Texts.VERSION + " crash report");
                            send.putExtra(Intent.EXTRA_TEXT, report);
                            startActivity(Intent.createChooser(send, "Share the crash report"));
                        } catch (Throwable e) {
                            Toast.makeText(MainActivity.this, "There's no app here to share it with", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNeutralButton("Copy", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        ClipboardManager cb = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cb != null) cb.setPrimaryClip(ClipData.newPlainText("Zombie City 2 crash report", report));
                    }
                })
                .setNegativeButton("Close", null)
                .show();
    }
}
