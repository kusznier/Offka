package app.kusz.wakeprobe;

import android.app.Activity;
import android.media.*;
import android.os.*;
import android.view.WindowManager;
import android.view.WindowInsets;
import android.widget.*;
import static android.Manifest.permission.RECORD_AUDIO;

public class Listen extends Activity {
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final short[] frame = new short[320];
    private AudioRecord mic;
    private TextView status;
    private Button start, idle;
    private Spinner mode;
    private Detector detector;
    private String source;
    private Measurement run;
    private double idleMA = Double.NaN;
    private BatteryManager battery;
    private int displayed;
    private long deadline, samples, lastSignal;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        battery = getSystemService(BatteryManager.class);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        int gap = Math.round(16 * getResources().getDisplayMetrics().density);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets safe = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(safe.left + gap, safe.top + gap,
                    safe.right + gap, safe.bottom + gap);
            return insets;
        });
        status = new TextView(this);
        status.setText("Idle • no model or phrase detection");
        start = new Button(this);
        mode = new Spinner(this);
        mode.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"MIC • PCM only", "MIC • Hej, Offka", "VOICE_RECOGNITION • Hej, Offka"}));
        start.setText("Start microphone • 5 minutes");
        start.setFilterTouchesWhenObscured(true);
        start.setOnClickListener(v -> {
            if (checkSelfPermission(RECORD_AUDIO) != 0)
                requestPermissions(new String[]{RECORD_AUDIO}, 1);
            else begin(true);
        });
        idle = new Button(this);
        idle.setText("Measure idle • 5 minutes");
        idle.setOnClickListener(v -> begin(false));
        Button stop = new Button(this);
        stop.setText("Stop");
        stop.setOnClickListener(v -> finishRun("Stopped"));
        layout.addView(mode);
        layout.addView(start);
        layout.addView(idle);
        layout.addView(stop);
        layout.addView(status);
        scroll.addView(layout);
        setContentView(scroll);
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] grants) {
        super.onRequestPermissionsResult(code, names, grants);
        status.setText(checkSelfPermission(RECORD_AUDIO) == 0 ?
                "Granted • tap Start again" : "Invalid • microphone denied");
    }

    private int charge() {
        return battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
    }

    private void begin(boolean listen) {
        if (run != null) return;
        start.setEnabled(false);
        mode.setEnabled(false);
        source = listen ? mode.getSelectedItem().toString() : "Idle";
        idle.setEnabled(false);
        displayed = -1;
        samples = 0;
        run = new Measurement(SystemClock.elapsedRealtime(), charge());
        deadline = run.start + 300000;
        if (!listen) {
            idleMA = Double.NaN;
            tick();
            return;
        }
        try {
            int choice = mode.getSelectedItemPosition();
            if (choice != 0) detector = new Detector(this);
            mic = new AudioRecord(choice == 2 ? MediaRecorder.AudioSource.VOICE_RECOGNITION
                    : MediaRecorder.AudioSource.MIC, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 32000);
            mic.startRecording();
            lastSignal = SystemClock.elapsedRealtime();
            tick();
        } catch (java.io.IOException | RuntimeException | LinkageError e) {
            finishRun("Invalid • " + e.getClass().getSimpleName());
        }
    }

    private String counters() {
        if (detector == null) return "no inference";
        return "windows " + detector.windows() + " • score " + detector.score()
                + " • hits " + detector.hits();
    }

    private void tick() {
        long now = SystemClock.elapsedRealtime();
        try {
            int seconds = (int) ((deadline - now + 999) / 1000);
            if (displayed != seconds) {
                displayed = seconds;
                android.content.Intent power = registerReceiver(null, new android.content.IntentFilter(
                        android.content.Intent.ACTION_BATTERY_CHANGED));
                run.observe(power != null && power.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1) == 0
                        && battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_STATUS)
                        == BatteryManager.BATTERY_STATUS_DISCHARGING,
                        getSystemService(PowerManager.class).isInteractive());
                status.setText(source + " • " + seconds + " s remaining • " + counters());
            }
            if (mic == null) {
                if (now >= deadline) finishRun("Timeout");
                else timer.postDelayed(this::tick, 250);
                return;
            }
            AudioRecordingConfiguration config = mic.getActiveRecordingConfiguration();
            if (Measurement.invalid(checkSelfPermission(RECORD_AUDIO) == 0,
                    config != null && config.isClientSilenced(), now - lastSignal) ||
                    mic.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                finishRun("Invalid • microphone unavailable");
                return;
            }
            int n = mic.read(frame, 0, frame.length, AudioRecord.READ_NON_BLOCKING);
            if (n < 0) throw new IllegalStateException();
            samples += n;
            if (detector != null) detector.feed(frame, n);
            for (int i = 0; i < n; i++) {
                if (frame[i] != 0) lastSignal = now;
                frame[i] = 0;
            }
            if (now >= deadline) finishRun("Timeout");
            else timer.postDelayed(this::tick, 15);
        } catch (RuntimeException | LinkageError e) {
            finishRun("Invalid • " + e.getClass().getSimpleName());
        }
    }

    private void finishRun(String result) {
        if (run == null) return;
        timer.removeCallbacksAndMessages(null);
        boolean listening = mic != null;
        if (mic != null) mic.release();
        mic = null;
        String summary = source + " • " + counters();
        if (detector != null) detector.close();
        detector = null;
        mode.setEnabled(true);
        java.util.Arrays.fill(frame, (short) 0);
        start.setEnabled(true);
        idle.setEnabled(true);
        long now = SystemClock.elapsedRealtime();
        int end = charge();
        double ma = result.equals("Timeout") ? run.current(now, end) : Double.NaN;
        String energy = "\nEnergy comparison unavailable";
        if (Double.isFinite(ma)) {
            energy += "\nInterval: " + ma + " mA";
            if (!listening) idleMA = ma;
            else if (Double.isFinite(idleMA))
                energy = "\nListening minus idle: " + (ma - idleMA) + " mA";
        }
        if (listening) idleMA = Double.NaN;
        status.setText(result + " • mic off • " + samples + " samples • " + summary
                + "\n" + (now - run.start) + " ms; µAh " + run.charge + " → " + end + energy);
        run = null;
    }

    @Override protected void onPause() {
        idleMA = Double.NaN;
        if (run != null) finishRun("Interrupted");
        super.onPause();
    }
}
