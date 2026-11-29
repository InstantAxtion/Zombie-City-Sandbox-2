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
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Arrays;

/**
 * The app: one activity holding the game's view. It keeps the game full screen and out of a camera cutout, saves
 * when the app is paused, passes the back button on, gives memory back when the phone asks, writes down a crash to
 * offer next time, and after the app was closed with a game open offers to carry on with it.
 */
public class MainActivity extends Activity implements GLGameView.Fallback {
    private static final int NIGHT = 0xFF0A0D12; // res/values/colors.xml "night"

    private Game game;
    /** The view in use: the GPU one, or the Canvas one (one of these is null). */
    private GLGameView glView;
    private GameView view;
    /** Holds the game's view, padded out of a display cutout. */
    private FrameLayout frame;
    private AndroidPlatform platform;
    private boolean resumed;
    private Object backCallback;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        recordCrashes(getApplicationContext());
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        platform = new AndroidPlatform(this);
        game = new Game(platform);
        frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.BLACK);
        frame.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                // edge to edge (always, from Android 15): the bars come and go over the game, but a notch or a
                // camera hole stays, so the game is kept out of it
                int[] c = Compat.cutout(insets);
                v.setPadding(c[0], c[1], c[2], c[3]);
                return insets;
            }
        });
        setContentView(frame);
        // Canvas unless the player opted into the GPU renderer in Settings (and it hasn't failed on this phone before)
        boolean gpu = game.settings.gpu && !Boolean.parseBoolean(platform.pref("gpuFailed", "false"));
        if (gpu) {
            glView = new GLGameView(this, game, this);
            frame.addView(glView);
        } else {
            view = new GameView(this, game);
            frame.addView(view);
        }
        // the launch screen was the window's background: from here the game covers it, so a plain colour is enough
        getWindow().setBackgroundDrawable(new ColorDrawable(NIGHT));
        immersive();
        backCallback = Compat.registerBack(this, new Runnable() {
            public void run() {
                back();
            }
        });
        if (!offerCrashReport()) offerContinue();
    }

    private View current() {
        return glView != null ? glView : view;
    }

    /** The GPU renderer failed (on the GL thread): remember it, and carry on with Canvas. */
    @Override
    public void gpuFailed(final String why) {
        platform.setPref("gpuFailed", "true");
        platform.setPref("gpuOptIn", "false");
        runOnUiThread(new Runnable() {
            public void run() {
                if (glView == null) return;
                GLGameView old = glView;
                glView = null;
                // stop the GL thread before the game moves to this one
                old.onPause();
                frame.removeView(old);
                view = new GameView(MainActivity.this, game);
                frame.addView(view);
                immersive();
                if (resumed) view.resume();
                game.settings.gpu = false;
                game.toast("Switched to the Canvas renderer (" + (why.length() > 40 ? why.substring(0, 40) : why) + ")");
            }
        });
    }

    @SuppressWarnings("deprecation")
    private void immersive() {
        if (Build.VERSION.SDK_INT >= 19) {
            int flags = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
            frame.setSystemUiVisibility(flags);
            current().setSystemUiVisibility(flags);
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
        resumed = false;
        // if the app is closed or killed from here, the next start offers to continue this game
        platform.setPref("session.inGame", "" + game.inGame());
        if (glView != null) glView.pauseGame(); // saves on the GL thread, then pauses it
        else {
            view.pause();
            game.onPause();
        }
        platform.stopAudio();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        game.watch.reset(); // (the first frames back are slow on any phone: not the watchdog's business)
        if (glView != null) glView.resumeGame();
        else view.resume();
        platform.startAudio();
        immersive();
    }

    @Override
    protected void onDestroy() {
        Compat.unregisterBack(this, backCallback);
        backCallback = null;
        super.onDestroy();
    }

    /** A file picked for the game (a content.ini to import) comes back here. */
    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        platform.onPicked(requestCode, resultCode, data);
    }

    /** The storage permission (Android 6-9, to save to Pictures) was answered. */
    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (requestCode != AndroidPlatform.ASK_STORAGE) return;
        boolean ok = results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        Toast.makeText(this, ok ? "Allowed: tap Save to Pictures again" : "Without it the clip stays in the game: use Share instead",
                Toast.LENGTH_LONG).show();
    }

    // ------------------------------------------------------------------ back

    /** Before Android 13 (and on 13-15 without the callback): the back button. */
    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        back();
    }

    /** The game decides what back means on its screen (close a sheet, pause, go up a screen); on the menu it leaves. */
    private void back() {
        if (glView != null) {
            glView.back(new Runnable() {
                public void run() {
                    finish();
                }
            });
        } else if (!game.back()) finish();
    }

    // ------------------------------------------------------------------ memory

    /**
     * The phone is short of memory. While the game is on screen the caches go on the game's own thread before the
     * next frame; once it's in the background (no frames running, the GL thread paused) right away, which makes the
     * app less likely to be killed there.
     */
    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level < ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) return;
        final boolean hard = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL && level < ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
                || level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE;
        if (!resumed) {
            try {
                game.trimMemory(hard);
            } catch (Throwable ignored) {
            }
        } else {
            game.post(new Runnable() {
                public void run() {
                    game.trimMemory(hard);
                }
            });
        }
    }

    @Override
    public void onLowMemory() {
        super.onLowMemory();
        onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE);
    }

    // ------------------------------------------------------------------ continue after the app was closed

    /** The app was closed (or killed by the phone) with a game open: offer to pick it up from the autosave. */
    private void offerContinue() {
        if (!Boolean.parseBoolean(platform.pref("session.inGame", "false"))) return;
        platform.setPref("session.inGame", "false");
        String info = game.autosaveInfo();
        if (info == null) return;
        new AlertDialog.Builder(this)
                .setTitle("Continue your game?")
                .setMessage((info.isEmpty() ? "" : info + "\n\n") + "It was saved when the app was closed.")
                .setPositiveButton("Continue", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        game.post(new Runnable() {
                            public void run() {
                                game.continueAutosave();
                            }
                        });
                    }
                })
                .setNegativeButton("Not now", null)
                .show();
    }

    // ------------------------------------------------------------------ crashes

    private static boolean crashHandlerSet;
    /** Crash reports kept, newest last. */
    private static final int KEEP_REPORTS = 5;

    private static File crashDir(Context ctx) {
        return new File(ctx.getFilesDir(), "crash");
    }

    /**
     * If the app is ever closed by an error, what went wrong is written to the app's own files (crash/), to show
     * next time with an offer to share it. Nothing leaves the phone unless the player sends it.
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
                    pw.println("Zombie City Sandbox 2 " + Texts.VERSION);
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

    /** The newest crash report not yet shown, offered for reading, copying or sharing. Returns true if shown. */
    private boolean offerCrashReport() {
        File old = new File(getFilesDir(), "last_crash.txt"); // (where 1.4 kept it)
        if (old.isFile()) {
            File dir = crashDir(this);
            if (dir.isDirectory() || dir.mkdirs()) old.renameTo(new File(dir, "crash-" + old.lastModified() + ".txt"));
        }
        File[] all = crashDir(this).listFiles();
        if (all == null || all.length == 0) return false;
        Arrays.sort(all);
        final File file = all[all.length - 1];
        StringBuilder sb = new StringBuilder();
        try {
            java.io.BufferedReader in = new java.io.BufferedReader(new FileReader(file));
            String line;
            for (int n = 0; (line = in.readLine()) != null && n < 200; n++) sb.append(line).append('\n');
            in.close();
        } catch (java.io.IOException ignored) {
        }
        // shown once: the reports stay in crash/ until there are more than five, but aren't offered again
        for (File f : all) f.renameTo(new File(f.getParentFile(), f.getName().replace(".txt", ".seen")));
        if (sb.length() == 0) return false;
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
                            send.putExtra(Intent.EXTRA_SUBJECT, "Zombie City Sandbox 2 " + Texts.VERSION + " crash report");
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
                .setOnDismissListener(new DialogInterface.OnDismissListener() {
                    public void onDismiss(DialogInterface d) {
                        offerContinue();
                    }
                })
                .show();
        return true;
    }
}
