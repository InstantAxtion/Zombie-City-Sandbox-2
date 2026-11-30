package com.instantaxtion.zcs2.v2;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** What the game needs from the phone (or the desktop): pictures, files, settings, vibration. */
public interface Platform {
    /** An off-screen picture; opaque pictures may use less memory. */
    GImage newImage(int w, int h, boolean opaque);

    /** Screen density: 1 on a 160 dpi screen, about 2.5-3.5 on a modern phone. */
    float density();

    InputStream openAsset(String name) throws IOException;

    InputStream openRead(String name) throws IOException;

    OutputStream openWrite(String name) throws IOException;

    boolean exists(String name);

    void delete(String name);

    /** Renames a file in the app's own files, replacing any file already called {@code to}. */
    boolean rename(String from, String to);

    String pref(String key, String def);

    void setPref(String key, String value);

    void vibrate(int ms);

    /** A pattern: off, on, off, on... in milliseconds (the first is the wait before the first buzz). */
    void vibrate(long[] pattern);

    /** Leaves the app. */
    void exit();
}
