package com.movitour.driver.meter;

import android.location.Location;
import android.os.SystemClock;

// Main looper only. Reuse dispatch GPS permission, notification and lifetime.
public final class TripMeter {
    private static TripMeter current;
    private final String id;
    private final Meter meter = new Meter();
    private final long start = SystemClock.elapsedRealtime();
    private Location previous;

    private TripMeter(String id) {
        this.id = id;
        meter.minuteMode = meter.pulse25 = true;
    }
    public static void begin(String id) {
        if (current == null || !current.id.equals(id)) current = new TripMeter(id);
    }
    public static void cancel(String id) {
        if (current != null && current.id.equals(id)) current = null;
    }
    public static void reset() { current = null; }
    public static void record(Location fix) {
        if (current != null) current.sample(fix);
    }
    private void sample(Location p) {
        long t = p.getElapsedRealtimeNanos()/1000000, now = SystemClock.elapsedRealtime();
        double err = p.hasSpeedAccuracy() ? p.getSpeedAccuracyMetersPerSecond() : -1;
        if (t < start || !p.hasSpeed() || !p.hasAccuracy() || !Track.fresh(t,now)
                || !Track.valid(p.getAccuracy(),p.getSpeed(),err)) return;
        if (previous == null) {
            meter.start(t, Track.filtered(p.getSpeed(),err));
            meter.interrupted = t-start > 5000;
        } else {
            if (t <= meter.high) return;
            Track.accept(meter,t,now,p.getSpeed(),p.getAccuracy(),err,p.distanceTo(previous),previous.getAccuracy());
            if (meter.high != t) return;
        }
        previous = new Location(p);
    }
    public static long[] end(String id) {
        TripMeter trip = current;
        if (trip == null || !trip.id.equals(id)) return null;
        current = null;
        Meter m = trip.meter;
        boolean partial = m.interrupted || trip.previous == null || m.elapsed <= 0
                || SystemClock.elapsedRealtime()-m.high > 5000;
        return new long[]{ Math.round(m.metres*1000), m.waitMs/60000, partial ? 1 : 0 };
    }
}
