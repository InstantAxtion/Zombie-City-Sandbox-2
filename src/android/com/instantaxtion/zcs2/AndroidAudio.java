package com.instantaxtion.zcs2;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.Process;

import com.instantaxtion.zcs2.v2.Mixer;
import com.instantaxtion.zcs2.v2.Sfx;

/**
 * The game's sound on the phone: a thread that pulls 16-bit stereo from the game's {@link Mixer} and writes it to an
 * AudioTrack (streaming, the music stream, so the volume buttons work).
 *
 * <p>Each start makes a new thread with its own stop flag, and only one thread at a time may render (a lock), so a
 * quick pause and resume never leaves two playing, however long the old one takes to notice. The sounds are made
 * once, under a lock, on the first thread (the game starts without waiting for them). Sound plays only while the app
 * is in front and holds the audio focus: a call or another app's music pauses it, and so does unplugging headphones
 * (until the app next comes back to the front).
 */
final class AndroidAudio {
    private final Mixer mixer;
    private final AudioManager am;
    private final Context ctx;
    /** The thread playing now (null: none). */
    private Worker worker;
    /** In front (between start and stop)? */
    private boolean wanted;
    private boolean focused, receiverOn;
    private static final Object BANK_LOCK = new Object();
    private static short[][] bank;
    private final Object renderLock = new Object();

    AndroidAudio(Context ctx, Mixer mixer) {
        this.ctx = ctx.getApplicationContext();
        this.mixer = mixer;
        this.am = (AudioManager) this.ctx.getSystemService(Context.AUDIO_SERVICE);
    }

    private final AudioManager.OnAudioFocusChangeListener focusListener = new AudioManager.OnAudioFocusChangeListener() {
        public void onAudioFocusChange(int change) {
            synchronized (AndroidAudio.this) {
                if (change == AudioManager.AUDIOFOCUS_GAIN) {
                    focused = true;
                    if (wanted) play();
                } else if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    if (change == AudioManager.AUDIOFOCUS_LOSS) focused = false;
                    halt();
                }
                // (LOSS_TRANSIENT_CAN_DUCK: the system lowers the game's volume itself)
            }
        }
    };

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(i.getAction())) {
                synchronized (AndroidAudio.this) {
                    halt(); // headphones out: quiet until the app comes back to the front
                }
            }
        }
    };

    /** The app came to the front. */
    @SuppressWarnings("deprecation")
    synchronized void start() {
        wanted = true;
        if (!receiverOn) {
            try {
                ctx.registerReceiver(noisy, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
                receiverOn = true;
            } catch (Throwable ignored) {
            }
        }
        try {
            focused = am == null || am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        } catch (Throwable e) {
            focused = true;
        }
        if (focused) play();
    }

    /** The app went to the background: silent at once. */
    @SuppressWarnings("deprecation")
    synchronized void stop() {
        wanted = false;
        halt();
        if (receiverOn) {
            try {
                ctx.unregisterReceiver(noisy);
            } catch (Throwable ignored) {
            }
            receiverOn = false;
        }
        try {
            if (am != null) am.abandonAudioFocus(focusListener);
        } catch (Throwable ignored) {
        }
        focused = false;
    }

    private void play() {
        if (worker != null) return;
        worker = new Worker();
        worker.start();
    }

    private void halt() {
        if (worker == null) return;
        worker.stopped = true; // (it ends on its own: no waiting on the UI thread)
        worker = null;
    }

    private final class Worker extends Thread {
        volatile boolean stopped;

        Worker() {
            super("audio");
            setDaemon(true);
        }

        @Override
        @SuppressWarnings("deprecation")
        public void run() {
            AudioTrack track = null;
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
                short[][] b;
                synchronized (BANK_LOCK) {
                    if (bank == null) bank = Sfx.buildAll();
                    b = bank;
                }
                if (stopped) return;
                mixer.setBank(b);
                int min = AudioTrack.getMinBufferSize(Mixer.RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
                int frames = 512; // about 23 ms a write
                int bytes = Math.max(min, frames * 4 * 3);
                track = new AudioTrack(AudioManager.STREAM_MUSIC, Mixer.RATE, AudioFormat.CHANNEL_OUT_STEREO,
                        AudioFormat.ENCODING_PCM_16BIT, bytes, AudioTrack.MODE_STREAM);
                if (track.getState() != AudioTrack.STATE_INITIALIZED) return;
                short[] buf = new short[frames * 2];
                track.play();
                while (!stopped) {
                    synchronized (renderLock) {
                        if (stopped) break;
                        mixer.render(buf, frames);
                    }
                    int off = 0;
                    while (off < buf.length && !stopped) {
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
}
