package app.kusz.wakeprobe;

final class Measurement {
    final long start;
    final int charge;
    boolean usable = true;

    Measurement(long start, int charge) {
        this.start = start;
        this.charge = charge;
    }

    void observe(boolean discharging, boolean screenOn) {
        usable &= discharging && screenOn;
    }

    double current(long now, int end) {
        long duration = now - start;
        if (!usable || charge <= 0 || end <= 0 || end >= charge ||
                duration < 300000 || duration > 301000) return Double.NaN;
        return (charge - end) * 3600.0 / duration;
    }

    static boolean invalid(boolean granted, boolean silenced, long silenceMs) {
        return !granted || silenced || silenceMs >= 2000;
    }
}
