package com.instantaxtion.zcs2;

import android.app.Activity;
import android.os.Build;
import android.view.WindowInsets;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * The few calls on newer Android that the app makes, reached by reflection so that the source still compiles
 * against the android-23 platform that Debian packages (build.sh's fallback). Each one does nothing where the phone
 * is too old for it, and never throws.
 */
final class Compat {
    private Compat() {
    }

    /**
     * The display cutout's safe insets (left, top, right, bottom, px) from Android 9: what a camera notch or hole
     * covers. From Android 15 (targetSdk 35+) the app is always drawn edge to edge, cutout included, so the game is
     * kept out of it by this much.
     */
    static int[] cutout(WindowInsets insets) {
        int[] out = new int[4];
        if (Build.VERSION.SDK_INT < 28 || insets == null) return out;
        try {
            Object c = WindowInsets.class.getMethod("getDisplayCutout").invoke(insets);
            if (c == null) return out;
            Class<?> k = Class.forName("android.view.DisplayCutout"); // (the public class, not whatever implements it)
            out[0] = (Integer) k.getMethod("getSafeInsetLeft").invoke(c);
            out[1] = (Integer) k.getMethod("getSafeInsetTop").invoke(c);
            out[2] = (Integer) k.getMethod("getSafeInsetRight").invoke(c);
            out[3] = (Integer) k.getMethod("getSafeInsetBottom").invoke(c);
        } catch (Throwable ignored) {
        }
        return out;
    }

    /**
     * Where the game must keep its bars and buttons clear (left, top, right, bottom, px): the cutout, the system
     * bars where they show, and at the bottom the home gesture's strip (which takes touches even with the bars
     * hidden). From Android 11 by WindowInsets.getInsets(types) (by reflection: android-23 hasn't it); before, the
     * system window insets. Android 15 and newer draw every app edge to edge, so this is what keeps the game usable.
     */
    @SuppressWarnings("deprecation")
    static int[] safeInsets(WindowInsets insets) {
        int[] out = cutout(insets);
        if (insets == null) return out;
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                Class<?> type = Class.forName("android.view.WindowInsets$Type");
                int bars = (Integer) type.getMethod("systemBars").invoke(null) | (Integer) type.getMethod("displayCutout").invoke(null);
                int gestures = (Integer) type.getMethod("mandatorySystemGestures").invoke(null);
                int[] b = insetsOf(insets.getClass().getMethod("getInsets", int.class).invoke(insets, bars));
                int[] g = insetsOf(insets.getClass().getMethod("getInsets", int.class).invoke(insets, gestures));
                for (int k = 0; k < 4; k++) out[k] = Math.max(out[k], b[k]);
                out[3] = Math.max(out[3], g[3]);
            } else {
                out[0] = Math.max(out[0], insets.getSystemWindowInsetLeft());
                out[1] = Math.max(out[1], insets.getSystemWindowInsetTop());
                out[2] = Math.max(out[2], insets.getSystemWindowInsetRight());
                out[3] = Math.max(out[3], insets.getSystemWindowInsetBottom());
            }
        } catch (Throwable ignored) {
            // the cutout alone
        }
        return out;
    }

    private static int[] insetsOf(Object i) throws Exception {
        Class<?> k = Class.forName("android.graphics.Insets");
        return new int[]{k.getField("left").getInt(i), k.getField("top").getInt(i), k.getField("right").getInt(i), k.getField("bottom").getInt(i)};
    }

    /**
     * Android 13 and newer: the back gesture goes to an OnBackInvokedCallback (always from Android 16 for apps
     * targeting it; from 13 with the manifest's enableOnBackInvokedCallback). Registers {@code back} as one, made
     * with a Proxy since the interface isn't in android-23. Returns the callback (to unregister) or null.
     */
    static Object registerBack(Activity act, final Runnable back) {
        if (Build.VERSION.SDK_INT < 33) return null;
        try {
            final Class<?> cb = Class.forName("android.window.OnBackInvokedCallback");
            Object proxy = Proxy.newProxyInstance(Compat.class.getClassLoader(), new Class<?>[]{cb}, new InvocationHandler() {
                public Object invoke(Object p, Method m, Object[] args) {
                    String n = m.getName();
                    if (n.equals("onBackInvoked")) {
                        back.run();
                        return null;
                    }
                    if (n.equals("hashCode")) return System.identityHashCode(p);
                    if (n.equals("equals")) return args != null && args.length == 1 && args[0] == p;
                    if (n.equals("toString")) return "ZombieCity.back";
                    return null; // (any other method the interface grows has a default; nothing to return)
                }
            });
            Object dispatcher = Activity.class.getMethod("getOnBackInvokedDispatcher").invoke(act);
            Class.forName("android.window.OnBackInvokedDispatcher").getMethod("registerOnBackInvokedCallback", int.class, cb).invoke(dispatcher, 0, proxy);
            return proxy;
        } catch (Throwable e) {
            return null;
        }
    }

    static void unregisterBack(Activity act, Object callback) {
        if (callback == null) return;
        try {
            Class<?> cb = Class.forName("android.window.OnBackInvokedCallback");
            Object dispatcher = Activity.class.getMethod("getOnBackInvokedDispatcher").invoke(act);
            Class.forName("android.window.OnBackInvokedDispatcher").getMethod("unregisterOnBackInvokedCallback", cb).invoke(dispatcher, callback);
        } catch (Throwable ignored) {
        }
    }
}
