package com.lancast.tv;

import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** 把手机传来的 PCM(16bit) 直接写进 AudioTrack。 */
final class PcmPlayer implements Runnable {
    private final LinkedBlockingQueue<byte[]> queue = new LinkedBlockingQueue<byte[]>();
    private AudioTrack track;
    private Thread thread;
    private volatile boolean running;

    synchronized void start(int rate, int channels) {
        stop();
        try {
            int ch = channels >= 2 ? AudioFormat.CHANNEL_OUT_STEREO : AudioFormat.CHANNEL_OUT_MONO;
            int min = AudioTrack.getMinBufferSize(rate, ch, AudioFormat.ENCODING_PCM_16BIT);
            int want = rate * Math.max(1, channels) * 2 / 5; // 约 200ms
            int buf = Math.max(min * 2, want);
            track = new AudioTrack(AudioManager.STREAM_MUSIC, rate, ch, AudioFormat.ENCODING_PCM_16BIT,
                    buf, AudioTrack.MODE_STREAM);
            track.play();
            queue.clear();
            running = true;
            thread = new Thread(this, "pcm-play");
            thread.start();
        } catch (Throwable t) {
            running = false;
            track = null;
        }
    }

    void write(byte[] pcm) {
        if (!running) {
            return;
        }
        if (queue.size() > 60) {
            queue.clear(); // 积压过多就丢掉，保证声音不越拖越晚
        }
        queue.offer(pcm);
    }

    synchronized void stop() {
        running = false;
        Thread t = thread;
        thread = null;
        if (t != null) {
            t.interrupt();
            try {
                t.join(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        AudioTrack a = track;
        track = null;
        if (a != null) {
            try {
                a.stop();
            } catch (Throwable ignored) {
            }
            try {
                a.release();
            } catch (Throwable ignored) {
            }
        }
        queue.clear();
    }

    @Override
    public void run() {
        AudioTrack a = track;
        while (running && a != null) {
            byte[] b;
            try {
                b = queue.poll(100, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                break;
            }
            if (b != null) {
                try {
                    a.write(b, 0, b.length);
                } catch (Throwable t) {
                    break;
                }
            }
        }
    }
}
