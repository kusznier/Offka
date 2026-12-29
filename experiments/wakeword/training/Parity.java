package app.kusz.wakeprobe;

import java.io.*;
import java.util.Arrays;

class Parity {
    public static void main(String[] args) throws IOException {
        for (int[] chunks : new int[][]{{320}, {1600}, {1, 481, 37, 1599, 2}}) {
            try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(args[0])))) {
                short[] pcm = new short[in.readInt()];
                for (int i = 0; i < pcm.length; i++) pcm[i] = in.readShort();
                int n = pcm.length / 320;
                float[][] rows = new float[n][32];
                float[] scores = new float[n];
                boolean[] hits = new boolean[n];
                for (int i = 0; i < n; i++) {
                    for (int j = 0; j < 32; j++) rows[i][j] = in.readShort()/256f;
                    scores[i] = in.readFloat();
                    hits[i] = in.readBoolean();
                }
                int[] index = {0};
                Stream stream = new Stream(input -> {
                    int i = index[0]++;
                    for (int j = 0; j < 64; j++) {
                        int t = i - 63 + j;
                        assert Arrays.equals(input[0][j], t < 0 ? new float[32] : rows[t]);
                    }
                    return scores[i];
                }, Float.parseFloat(args[1]), Integer.parseInt(args[2]));
                int expected = 0;
                for (int pos = 0, c = 0; pos < pcm.length; c++) {
                    int size = Math.min(chunks[c % chunks.length], pcm.length-pos);
                    int previous = stream.windows;
                    stream.feed(Arrays.copyOfRange(pcm, pos, pos+size), size);
                    pos += size;
                    assert stream.windows == pos/320;
                    for (int i = previous; i < stream.windows; i++) if (hits[i]) expected++;
                    assert stream.hits == expected;
                }
                assert index[0] == n;
                stream.reset();
                index[0] = 0;
                try (InputStream fixture = new FileInputStream(args[0])) {
                    stream.check(fixture);
                }
                System.out.println("Parity passed: " + n + " frames, " + expected + " hits");
            }
        }
    }
}
