package com.movitour.driver.meter;

import android.location.Location;
import android.content.Context;
import android.hardware.*;
import android.os.SystemClock;
import android.os.PowerManager;

// Main looper only. Reuse dispatch GPS permission, notification and lifetime.
public final class TripMeter implements SensorEventListener {
    private static TripMeter current;
    private final String id;
    private final Meter meter = new Meter();
    private final long start = SystemClock.elapsedRealtime();
    private Location previous;
    private PowerManager.WakeLock awake;
    private long renewed;
    private int gaps;
    private void protect() {
        if (awake == null) return;
        long now = SystemClock.elapsedRealtime();
        try {
            if (!awake.isHeld() || now-renewed >= 240000) {
                awake.acquire(300000L);
                renewed=now;
            }
        } catch (SecurityException ignored) { awake=null; }
    }
    public static void heartbeat() { if (current!=null) current.protect(); }
    public static String diagnostics() {
        TripMeter t=current;
        if(t==null)return "Sin carrera en medición";
        return status(t.id)+"\nPausas GPS de más de 5 s: "+t.gaps+
            "\nProtección en segundo plano: "+(t.awake!=null && t.awake.isHeld()?"activa":"inactiva");
    }

    private final Stillness still = new Stillness();
    private final SensorManager sensors;
    public void onAccuracyChanged(Sensor s, int accuracy) {}
    public void onSensorChanged(SensorEvent e) {
        still.add(e.timestamp/1000000,e.values[0],e.values[1],e.values[2]);
    }
    private TripMeter(Context context, String id, boolean recovered) {
        PowerManager pm=context.getSystemService(PowerManager.class);
        if(pm!=null) {
            awake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Movitour:ViperGPS");
            awake.setReferenceCounted(false);
            protect();
        }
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
    public static boolean isMeasuring(String id) { return current != null && current.id.equals(id); }
    public static boolean canBegin(String id) { return current == null || isMeasuring(id); }
    public static void begin(Context context, String id, boolean recovered) {
        if (current == null || !current.id.equals(id)) { reset(); current = new TripMeter(context,id,recovered); }
    }
    public static void cancel(String id) {
        if (current != null && current.id.equals(id)) reset();
    }
    public static void reset() {
        if(current != null && current.sensors != null) current.sensors.unregisterListener(current);
        if(current!=null && current.awake!=null && current.awake.isHeld()) current.awake.release();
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
        if (p.isFromMockProvider() || t < start || !p.hasSpeed() || !p.hasAccuracy() || t>now || now-t>60000
                || !Track.valid(p.getAccuracy(),p.getSpeed(),err)) return;
        if (previous == null) {
            meter.start(t, Track.filtered(p.getSpeed(),err));
            meter.interrupted = recovered || t-start > 5000;
        } else {
            if (t <= meter.high) return;
            long interval=t-meter.high;
            if (meter.last>=0 && meter.speed==0 && still.supported(meter.last,t,p.distanceTo(previous),
                    previous.getAccuracy(),p.getAccuracy(),previous.getSpeed(),p.getSpeed(),
                    previous.hasSpeedAccuracy()?previous.getSpeedAccuracyMetersPerSecond():-1,err))
                meter.stationaryGap(t);
            else Track.accept(meter,t,now,p.getSpeed(),p.getAccuracy(),err,p.distanceTo(previous),previous.getAccuracy());
            if (meter.high != t) return;
            if(interval>5000) gaps++;
        }
        previous = new Location(p);
    }
    public static long[] end(String id) {
        long[] result=snapshot(id);
        if(result!=null)reset();
        return result;
    }
    public static long[] snapshot(String id) {
        TripMeter trip = current;
        if (trip == null || !trip.id.equals(id)) return null;
        Meter m = trip.meter;
        boolean partial = m.interrupted || trip.previous == null || m.elapsed <= 0
                || SystemClock.elapsedRealtime()-m.high > 5000;
        return new long[]{ Math.round(m.metres*1000), m.waitMs/60000, partial ? 1 : 0 };
    }
}
