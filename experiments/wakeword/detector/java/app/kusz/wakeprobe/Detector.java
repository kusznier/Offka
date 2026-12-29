package app.kusz.wakeprobe;

import android.content.res.AssetManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.tensorflow.lite.Interpreter;

/** Debug diagnostics only. Single caller thread; never emits an activation. */
public final class Detector implements AutoCloseable {
    private final Interpreter interpreter;
    private final float[][] output = new float[1][1];
    private final Stream stream;
    private boolean closed;

    public Detector(Context context) throws IOException {
        this(context, false);
    }

    public Detector(Context context, boolean balanced) throws IOException {
        if ((context.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0)
            throw new SecurityException("debug diagnostics only");
        AssetManager assets = context.getAssets();
        byte[] data;
        float threshold;
        int consecutive;
        try (InputStream weights = assets.open("offka.tflite");
             DataInputStream rule = new DataInputStream(assets.open("offka.rule"));
             InputStream hash = assets.open("offka.sha256")) {
            data = weights.readAllBytes();
            Stream.verify(data, new String(hash.readAllBytes(), java.nio.charset.StandardCharsets.US_ASCII));
            threshold = rule.readFloat();
            consecutive = rule.readInt();
            if (balanced) {
                Stream.verify(data, "ddd6a503610ec75f0920fe994477b52b03aa4b2b2190280b233e24a432680492");
                if (threshold != .75f || consecutive != 20) throw new IOException("balanced rule");
            } else if (consecutive == 20) throw new IOException("unexpected frontend");
            if (rule.read() != -1) throw new IOException("invalid rule");
        }
        ByteBuffer model = ByteBuffer.allocateDirect(data.length).order(ByteOrder.nativeOrder());
        model.put(data).rewind();
        interpreter = new Interpreter(model, new Interpreter.Options().setUseXNNPACK(balanced));
        Stream candidate = null;
        try (InputStream fixture = assets.open("offka.check")) {
            stream = candidate = new Stream(input -> {
                interpreter.run(input, output);
                return output[0][0];
            }, threshold, consecutive);
            stream.check(fixture);
            stream.reset();
        } catch (IOException | RuntimeException | LinkageError e) {
            if (candidate != null) candidate.close();
            interpreter.close();
            throw e;
        }
    }

    public String diagnostics() { return stream.result; }

    public void feed(short[] pcm, int count) {
        if (closed) throw new IllegalStateException("closed");
        stream.feed(pcm, count);
    }

    public void reset() { stream.reset(); }
    public void configure(float threshold, Stream.Observer observer) {
        stream.configure(threshold, observer);
    }
    public int windows() { return stream.windows; }
    public int hits() { return stream.hits; }
    public float score() { return stream.last; }
    public boolean phraseCleared() { return stream.phraseCleared(); }

    @Override public void close() {
        if (closed) return;
        closed = true;
        stream.close();
        interpreter.close();
    }
}
