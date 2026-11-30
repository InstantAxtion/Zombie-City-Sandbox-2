package com.instantaxtion.zcs2;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Process;

import com.instantaxtion.zcs2.v2.Mixer;
import com.instantaxtion.zcs2.v2.Sfx;

/**
 * The game's sound on the phone: a thread that pulls 16-bit stereo from the game's {@link Mixer} and writes it to an
 * AudioTrack (streaming, the music stream, so the volume buttons work). The sounds are made on this thread the first
 * time, so the game starts without waiting for them. It stops when the app is put away and starts again on return.
 */
final class AndroidAudio implements Runnable {
    private final Mixer mixer;
    private volatile boolean running;
    private Thread thread;
    private static short[][] bank;

    AndroidAudio(Mixer mixer) {
        this.mixer = mixer;
    }

    synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(this, "audio");
        thread.start();
    }

    synchronized void stop() {
        running = false;
        if (thread != null) {
            try {
                thread.join(500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            thread = null;
        }
    }

    @SuppressWarnings("deprecation")
    public void run() {
        AudioTrack track = null;
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
            if (bank == null) bank = Sfx.buildAll();
            mixer.setBank(bank);
            int min = AudioTrack.getMinBufferSize(Mixer.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            int frames = 512; // about 23 ms a write
            int bytes = Math.max(min, frames * 4 * 3);
            track = new AudioTrack(AudioManager.STREAM_MUSIC, Mixer.RATE, AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT, bytes, AudioTrack.MODE_STREAM);
            if (track.getState() != AudioTrack.STATE_INITIALIZED) return;
            short[] buf = new short[frames * 2];
            track.play();
            while (running) {
                mixer.render(buf, frames);
                int off = 0;
                while (off < buf.length && running) {
                    int n = track.write(buf, off, buf.length - off);
                    if (n <= 0) break;
                    off += n;
                }
            }
        } catch (Throwable ignored) {
            // no sound on this phone: the game plays on silently
        } finally {
            if (track != null) {
                try {
                    track.pause();
                    track.flush();
                    track.release();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
