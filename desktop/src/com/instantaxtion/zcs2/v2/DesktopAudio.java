package com.instantaxtion.zcs2.v2;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;

/** The game's sound in the desktop window: a thread feeding the mixer's output to the computer's sound line. */
final class DesktopAudio implements Runnable {
    private final Mixer mixer;

    DesktopAudio(Mixer mixer) {
        this.mixer = mixer;
    }

    void start() {
        Thread t = new Thread(this, "audio");
        t.setDaemon(true);
        t.start();
    }

    public void run() {
        try {
            mixer.setBank(Sfx.buildAll());
            AudioFormat f = new AudioFormat(Mixer.RATE, 16, 2, true, false);
            SourceDataLine line = AudioSystem.getSourceDataLine(f);
            int frames = 512;
            line.open(f, frames * 4 * 4);
            line.start();
            short[] buf = new short[frames * 2];
            byte[] bytes = new byte[frames * 4];
            while (true) {
                mixer.render(buf, frames);
                for (int i = 0; i < buf.length; i++) {
                    bytes[i * 2] = (byte) buf[i];
                    bytes[i * 2 + 1] = (byte) (buf[i] >> 8);
                }
                line.write(bytes, 0, bytes.length);
            }
        } catch (Throwable e) {
            System.err.println("No sound: " + e);
        }
    }
}
