package com.instantaxtion.zcs2;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A Gfx that times each drawing call (thread CPU) and adds it up by the call and the game method (file:line) that
 * made it: where a frame's drawing time goes, for the benches (StreetBench -Dzcs2.calls=true).
 */
final class TimingGfx implements InvocationHandler {
    final Gfx g;
    final Map<String, long[]> cost = new HashMap<String, long[]>();
    static final java.lang.management.ThreadMXBean MX = java.lang.management.ManagementFactory.getThreadMXBean();

    private TimingGfx(Gfx g) {
        this.g = g;
    }

    static TimingGfx wrap(Gfx g) {
        return new TimingGfx(g);
    }

    Gfx gfx() {
        return (Gfx) Proxy.newProxyInstance(Gfx.class.getClassLoader(), new Class<?>[] {Gfx.class}, this);
    }

    public Object invoke(Object proxy, Method m, Object[] args) throws Throwable {
        long t0 = MX.getCurrentThreadCpuTime();
        Object r = m.invoke(g, args);
        long dt = MX.getCurrentThreadCpuTime() - t0;
        StackTraceElement[] st = new Throwable().getStackTrace();
        String at = "?";
        int depth = 0;
        for (StackTraceElement e : st) {
            String c = e.getClassName();
            if (c.startsWith("com.instantaxtion.zcs2.") && !c.contains("TimingGfx") && !c.contains("$Proxy")) {
                String here = e.getFileName() + ":" + e.getLineNumber() + " " + e.getMethodName();
                at = depth == 0 ? here : at + " < " + here;
                // a small helper (a glow, a sprite): name who called it too
                if (depth++ > 0 || !(e.getMethodName().equals("glow") || c.endsWith("SpriteAtlas") || e.getMethodName().equals("rr"))) break;
            }
        }
        String k = m.getName() + " @ " + at;
        long[] v = cost.get(k);
        if (v == null) cost.put(k, v = new long[2]);
        v[0] += dt;
        v[1]++;
        return r;
    }

    String top(int n, int frames) {
        List<Map.Entry<String, long[]>> l = new ArrayList<Map.Entry<String, long[]>>(cost.entrySet());
        java.util.Collections.sort(l, new java.util.Comparator<Map.Entry<String, long[]>>() {
            public int compare(Map.Entry<String, long[]> a, Map.Entry<String, long[]> b) {
                return Long.compare(b.getValue()[0], a.getValue()[0]);
            }
        });
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(n, l.size()); i++)
            sb.append(String.format("    %7.2f ms %6d calls  %s%n", l.get(i).getValue()[0] / 1e6 / frames, l.get(i).getValue()[1] / frames, l.get(i).getKey()));
        return sb.toString();
    }
}
