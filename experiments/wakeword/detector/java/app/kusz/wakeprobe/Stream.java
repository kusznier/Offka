package app.kusz.wakeprobe;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

public final class Stream {
    public interface Observer {
        void frame(float score, double rms, boolean hit, boolean armed);
    }
    private Observer observer;
    interface Model { float score(float[][][] history); }
    private final Model model;
    private final short[] frame;
    private final float[][][] input;
    private final boolean balanced;
    private long frontend;
    private int warmup;
    private static native long createFrontend();
    private static native void resetFrontend(long handle, boolean close);
    private static native int process(long handle, short[] frame, float[] row);
    private int used, high, low;
    private boolean armed = true;
    int windows, hits;
    float last;

    private float threshold;
    void configure(float value, Observer listener) {
        if (!(value > .3f && value <= 1)) throw new IllegalArgumentException();
        int oldWindows = windows, oldHits = hits;
        reset();
        windows = oldWindows;
        hits = oldHits;
        threshold = value;
        observer = listener;
    }
    private final int consecutive;

    Stream(Model model, float threshold, int consecutive) {
        balanced = consecutive == 20;
        if (!(threshold > .3f && threshold <= 1) || consecutive < 2 || (!balanced && consecutive > 8))
            throw new IllegalArgumentException("invalid decision rule");
        frame = new short[balanced ? 160 : 320];
        input = balanced ? new float[1][126][40] : new float[1][64][32];
        if (balanced) {
            System.loadLibrary("balanced");
            frontend = createFrontend();
            if (frontend == 0) throw new IllegalStateException("frontend initialization");
            warmup = 2;
        }
        this.model = model;
        this.threshold = threshold;
        this.consecutive = consecutive;
    }

    static void verify(byte[] bytes, String expected) throws IOException {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(64);
            for (byte b : hash) {
                hex.append(Character.forDigit((b & 255) >>> 4, 16));
                hex.append(Character.forDigit(b & 15, 16));
            }
            if (bytes.length == 0 || !hex.toString().equals(expected))
                throw new IOException("model checksum");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    private static final int[][] BASIS = new int[64][320];
    static {
        for (int k = 0; k < 32; k++) {
            for (int t = 0; t < 320; t++) {
                double phase = t * (k + 1) * 4 * (2 * Math.PI / 320);
                BASIS[2*k][t] = (int)Math.rint(256 * StrictMath.cos(phase));
                BASIS[2*k+1][t] = (int)Math.rint(256 * StrictMath.sin(phase));
            }
        }
    }

    private long projection(int[] weights) {
        long sum = 0;
        for (int i = 0; i < frame.length; i++) sum += frame[i] * weights[i];
        return Math.abs(sum);
    }

    void feed(short[] pcm, int count) {
        if (count < 0 || count > pcm.length) throw new IllegalArgumentException();
        for (int i = 0; i < count; i++) {
            frame[used++] = pcm[i];
            if (used != frame.length) continue;
            used = 0;
            float[][] history = input[0];
            float[] next = history[0];
            if (balanced) {
                if (frontend == 0) throw new IllegalStateException("closed");
                int size = process(frontend, frame, next);
                if (size != (warmup > 0 ? 0 : 40)) throw new IllegalStateException("frontend cadence");
                if (warmup > 0) {
                    warmup--;
                    continue;
                }
            } else dft(next);
            System.arraycopy(history, 1, history, 0, history.length - 1);
            history[history.length - 1] = next;
            long energy = 0;
            if (observer != null) for (short sample : frame) energy += sample * sample;
            Arrays.fill(frame, (short)0);
            last = model.score(input);
            if (!(last >= 0 && last <= 1)) throw new IllegalStateException();
            windows++;
            high = last >= threshold ? high + 1 : 0;
            low = last < .3f ? low + 1 : 0;
            boolean hit = armed && high >= consecutive;
            if (hit) {
                hits++;
                armed = false;
            }
            if (low >= (balanced ? 50 : 25)) armed = true;
            if (observer != null) observer.frame(last, Math.sqrt((double)energy / frame.length), hit, armed);
        }
    }

    private void dft(float[] next) {
        float sum = 0;
        for (int k = 0; k < 32; k++) {
            long m = projection(BASIS[2*k]) + projection(BASIS[2*k+1]);
            next[k] = 64 - Long.numberOfLeadingZeros(m);
            sum += next[k];
        }
        for (int k = 0; k < 32; k++) next[k] = (next[k] - sum/32f)/8f;
    }

    /** Armed again and the latest window is well below the phrase. */
    boolean phraseCleared() { return armed && last < .3f; }

    void reset() {
        if (frontend != 0) resetFrontend(frontend, false);
        warmup = 2;
        Arrays.fill(frame, (short)0);
        for (float[] row : input[0]) Arrays.fill(row, 0);
        used = high = low = windows = hits = 0;
        last = 0;
        armed = true;
    }

    void close() {
        reset();
        if (frontend != 0) resetFrontend(frontend, true);
        frontend = 0;
    }

    String result;
    private void checkBalanced(java.io.DataInputStream in) throws IOException {
        short[] pcm = new short[80173];
        for (int i = 0; i < pcm.length; i++) pcm[i] = in.readShort();
        int frames = pcm.length / 160 - 2;
        short[][] features = new short[frames][40];
        float[] scores = new float[frames];
        boolean[] events = new boolean[frames], ready = new boolean[frames];
        for (int i = 0; i < frames; i++) {
            for (int k = 0; k < 40; k++) features[i][k] = in.readShort();
            scores[i] = in.readFloat();
            events[i] = in.readBoolean();
            ready[i] = in.readBoolean();
        }
        if (in.read() != -1) throw new IOException("fixture length");
        float[] error = {0};
        int[] mismatches = new int[3];
        observer = (score, rms, hit, armedNow) -> {
            int i = windows - 1;
            for (int k = 0; k < 40; k++)
                if (input[0][125][k]*256 != (features[i][k] & 65535))
                    mismatches[0]++;
            error[0] = Math.max(error[0], Math.abs(score - scores[i]));
            if (hit != events[i] || armedNow != ready[i]) mismatches[1]++;
            if (score != scores[i]) mismatches[2]++;
        };
        short[] chunk = new short[1600];
        for (int[] pattern : new int[][]{{1, 158, 320, 1, 777, 1600}, {1600}}) {
            reset();
            for (int pos = 0, j = 0; pos < pcm.length; j++) {
                int count = Math.min(pattern[j % pattern.length], pcm.length - pos);
                System.arraycopy(pcm, pos, chunk, 0, count);
                feed(chunk, count);
                pos += count;
                if (windows != Math.max(0, pos/160 - 2)) throw new IOException("cadence");
            }
        }
        observer = null;
        result = "frames=" + windows + " passes=2 hits=" + hits + " mismatches(features,decision,score)=" +
            Arrays.toString(mismatches) + " maxScoreError=" + error[0];
        // Host TFLite and Android LiteRT can differ in intermediate quantized
        // scores on this model; require identical features and decisions, and
        // bound the observed score drift to 1/8 (v5 max on Pixel 9: 0.05078,
        // v7b: 0.09766 with and without XNNPACK, decisions still identical).
        if (mismatches[0] != 0 || mismatches[1] != 0 || !(error[0] <= 1f/8))
            throw new IOException(result);
        int previousHits = hits;
        configure(threshold, null);
        feed(chunk, 479);
        if (windows != frames || hits != previousHits) throw new IOException("reset counters");
        feed(chunk, 1);
        if (windows != frames + 1) throw new IOException("reset warmup");
    }

    // Synthetic only. Run before opening the microphone.
    void check(java.io.InputStream fixture) throws IOException {
        java.io.DataInputStream in = new java.io.DataInputStream(new java.io.BufferedInputStream(fixture));
        if (balanced) {
            checkBalanced(in);
            return;
        }
        if (in.readInt() != 80173) throw new IOException("fixture size");
        short[] pcm = new short[80173];
        for (int i = 0; i < pcm.length; i++) pcm[i] = in.readShort();
        int expected = 0;
        for (int i = 0; i < pcm.length / 320; i++) {
            feed(Arrays.copyOfRange(pcm, i*320, i*320+320), 320);
            for (float value : input[0][63])
                if (value * 256 != in.readShort()) throw new IOException("frontend parity");
            float reference = in.readFloat();
            if (in.readBoolean()) expected++;
            if (hits != expected || !(Math.abs(last-reference) <= 1f/256))
                throw new IOException("inference parity");
        }
        if (in.read() != -1) throw new IOException("fixture length");
    }
}
