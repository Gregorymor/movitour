package com.movitour.driver.meter;

import android.location.Location;
import android.content.Context;
import android.hardware.*;
import android.os.SystemClock;

// Main looper only. Reuse dispatch GPS permission, notification and lifetime.
public final class TripMeter implements SensorEventListener {
    private static TripMeter current;
    private final String id;
    private final Meter meter = new Meter();
    private final long start = SystemClock.elapsedRealtime();
    private Location previous;

    private final Stillness still = new Stillness();
    private final SensorManager sensors;
    public void onAccuracyChanged(Sensor s, int accuracy) {}
    public void onSensorChanged(SensorEvent e) {
        still.add(e.timestamp/1000000,e.values[0],e.values[1],e.values[2]);
    }
    private TripMeter(Context context, String id, boolean recovered) {
        sensors = context.getSystemService(SensorManager.class);
        if (sensors != null) try {
            Sensor sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if(sensor != null) sensors.registerListener(this,sensor,100000);
        } catch(RuntimeException ignored) { }
        this.recovered = recovered;
        this.id = id;
        meter.minuteMode = meter.pulse25 = true;
    }
    private final boolean recovered;
    public static void begin(Context context, String id, boolean recovered) {
        if (current == null || !current.id.equals(id)) { reset(); current = new TripMeter(context,id,recovered); }
    }
    public static void cancel(String id) {
        if (current != null && current.id.equals(id)) reset();
    }
    public static void reset() {
        if(current != null && current.sensors != null) current.sensors.unregisterListener(current);
        current = null;
    }
    public static String status(String id) {
        if(current == null || !current.id.equals(id)) return "Sin medición";
        Meter m = current.meter;
        if(current.previous == null || SystemClock.elapsedRealtime()-m.high>5000) return "Esperando GPS";
        return String.format(java.util.Locale.US,"%.3f km · Espera %d min%s",m.metres/1000,m.waitMs/60000,m.interrupted?" · Parcial":"");
    }
    public static void record(Location fix) {
        if (current != null) current.sample(fix);
    }
    private void sample(Location p) {
        long t = p.getElapsedRealtimeNanos()/1000000, now = SystemClock.elapsedRealtime();
        double err = p.hasSpeedAccuracy() ? p.getSpeedAccuracyMetersPerSecond() : -1;
        if (p.isFromMockProvider() || t < start || !p.hasSpeed() || !p.hasAccuracy() || !Track.fresh(t,now)
                || !Track.valid(p.getAccuracy(),p.getSpeed(),err)) return;
        if (previous == null) {
            meter.start(t, Track.filtered(p.getSpeed(),err));
            meter.interrupted = recovered || t-start > 5000;
        } else {
            if (t <= meter.high) return;
            if (meter.last>=0 && meter.speed==0 && still.supported(meter.last,t,p.distanceTo(previous),
                    previous.getAccuracy(),p.getAccuracy(),previous.getSpeed(),p.getSpeed(),
                    previous.hasSpeedAccuracy()?previous.getSpeedAccuracyMetersPerSecond():-1,err))
                meter.stationaryGap(t);
            else Track.accept(meter,t,now,p.getSpeed(),p.getAccuracy(),err,p.distanceTo(previous),previous.getAccuracy());
            if (meter.high != t) return;
        }
        previous = new Location(p);
    }
    public static long[] end(String id) {
        TripMeter trip = current;
        if (trip == null || !trip.id.equals(id)) return null;
        reset();
        Meter m = trip.meter;
        boolean partial = m.interrupted || trip.previous == null || m.elapsed <= 0
                || SystemClock.elapsedRealtime()-m.high > 5000;
        return new long[]{ Math.round(m.metres*1000), m.waitMs/60000, partial ? 1 : 0 };
    }
}
