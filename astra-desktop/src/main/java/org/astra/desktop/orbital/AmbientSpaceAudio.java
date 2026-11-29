package org.astra.desktop.orbital;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Optional, disabled-by-default procedural low-volume ambient space drone synthesizer
 * using pure Java {@code javax.sound.sampled}. Zero external audio assets required.
 */
public class AmbientSpaceAudio {

    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread audioThread;

    public boolean isRunning() {
        return running.get();
    }

    public synchronized void setEnabled(boolean enabled) {
        if (enabled && !running.get()) {
            start();
        } else if (!enabled && running.get()) {
            stop();
        }
    }

    private void start() {
        running.set(true);
        audioThread = new Thread(() -> {
            AudioFormat fmt = new AudioFormat(22050f, 16, 1, true, false);
            try (SourceDataLine line = AudioSystem.getSourceDataLine(fmt)) {
                line.open(fmt, 4096);
                line.start();
                byte[] buf = new byte[2048];
                double phase1 = 0;
                double phase2 = 0;
                double lfo = 0;
                while (running.get()) {
                    for (int i = 0; i < buf.length; i += 2) {
                        double mod = 0.75 + 0.25 * Math.sin(lfo);
                        double sample = (Math.sin(phase1) * 0.55 + Math.sin(phase2) * 0.35) * mod * 0.04;
                        short s = (short) (sample * 32767);
                        buf[i] = (byte) (s & 0xff);
                        buf[i + 1] = (byte) ((s >> 8) & 0xff);
                        phase1 += 2.0 * Math.PI * 65.41 / 22050.0;  // C2
                        phase2 += 2.0 * Math.PI * 98.00 / 22050.0;  // G2
                        lfo += 2.0 * Math.PI * 0.12 / 22050.0;
                    }
                    line.write(buf, 0, buf.length);
                }
                line.drain();
            } catch (Exception ignored) {
                running.set(false);
            }
        }, "astra-orbital-audio");
        audioThread.setDaemon(true);
        audioThread.start();
    }

    public synchronized void stop() {
        running.set(false);
        if (audioThread != null) {
            audioThread.interrupt();
        }
    }
}
