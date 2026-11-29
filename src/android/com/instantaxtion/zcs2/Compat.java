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
