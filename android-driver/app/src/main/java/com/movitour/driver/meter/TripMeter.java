package com.movitour.driver.meter;

import android.location.*;
import android.os.*;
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
    private final LocationManager manager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final FixWindow<Location> pending = new FixWindow<>();
    private final LocationListener backup = new LocationListener() {
        public void onProviderEnabled(String provider) {}
        public void onProviderDisabled(String provider) {}
        public void onStatusChanged(String provider,int status,Bundle extras) {}
        public void onLocationChanged(Location p) {
            if (current == TripMeter.this && "fused".equals(p.getProvider())) receive(p);
        }
    };
    private long primary=start, rejected=-1, retryAt, probeAt;
    private int backups, retries, probes;
    private final Runnable drain = () -> {
        Location p;
        while((p=pending.next())!=null) sample(p);
    };
    private void subscribe() {
        try { manager.requestLocationUpdates("fused",1000L,0f,backup,Looper.getMainLooper()); }
        catch(RuntimeException unavailable) { /* GPS remains registered by Dispatch. */ }
    }
    private void probe(String provider) {
        if(Build.VERSION.SDK_INT<30)return;
        CancellationSignal token=new CancellationSignal();
        handler.postDelayed(token::cancel,4000);
        try {
            manager.getCurrentLocation(provider,token,handler::post,p -> {
                if(current==this && !token.isCanceled() && p!=null && provider.equals(p.getProvider())
                    && p.hasSpeedAccuracy() && FixHealth.freshProbe(p.getElapsedRealtimeNanos()/1000000,
                        SystemClock.elapsedRealtime(),meter.high)) receive(p);
            });
        } catch(RuntimeException unavailable) { token.cancel(); }
    }
    // Return true only when Dispatch should renew its own GPS subscription.
    public static boolean heartbeat() {
        TripMeter t=current;
        if(t==null)return false;
        t.protect();
        if(t.pending.waiting())return false;
        long now=SystemClock.elapsedRealtime();
        long accepted=t.previous==null?-1:t.meter.high;
        if(Build.VERSION.SDK_INT>=30 && FixHealth.shouldProbe(now,t.primary,t.rejected,accepted,t.probeAt)){
            t.probeAt=now+15000;
            t.probes++;
            t.probe("gps");
            t.probe("fused");
        }
        boolean early=FixHealth.earlyRetry(now,t.primary,t.rejected,accepted);
        if(now<t.retryAt || (!early && now-t.primary<=5000))return false;
        t.retryAt=now+15000;
        t.retries++;
        if(early || accepted<0 || now-accepted>5000)t.subscribe();
        return true;
    }
    public static void flush(String id){
        if(isMeasuring(id)){
            current.handler.removeCallbacks(current.drain);
            current.drain.run();
        }
    }
    private void receive(Location p){
        long t=p.getElapsedRealtimeNanos()/1000000, now=SystemClock.elapsedRealtime();
        boolean fused="fused".equals(p.getProvider());
        if(t<start || t<=meter.high || t>now || now-t>60000 || p.isFromMockProvider())return;
        double err=p.hasSpeedAccuracy()?p.getSpeedAccuracyMetersPerSecond():-1;
        if(!p.hasSpeed() || !p.hasAccuracy() || !(Math.abs(p.getLatitude())<=90 && Math.abs(p.getLongitude())<=180)
            || !Track.valid(p.getAccuracy(),p.getSpeed(),err) || (fused && !p.hasSpeedAccuracy())){
            if(!fused)rejected=Math.max(t,rejected);
            return;
        }
        boolean first=!pending.waiting();
        if(first && (previous==null || t-meter.high<=5000)){ sample(p); return; }
        if(fused)pending.offerFallback(t,new Location(p));else pending.offer(t,new Location(p));
        if(first){
            handler.postDelayed(drain,1500);
            if(Build.VERSION.SDK_INT>=31)try{manager.requestFlush("fused",backup,1);}
            catch(RuntimeException unavailable){ /* Drain ordered fixes on timeout. */ }
        }
    }

    public static String diagnostics() {
        TripMeter t=current;
        if(t==null)return "Sin carrera en medición";
        return "Taxímetro Viper 3.9.21\n"+status(t.id)+"\nRespaldo: "+t.backups+" · Sondeos: "+t.probes+" · Reintentos: "+t.retries+"\nPausas GPS de más de 5 s: "+t.gaps+
            "\nProtección en segundo plano: "+(t.awake!=null && t.awake.isHeld()?"activa":"inactiva");
    }

    private final Stillness still = new Stillness();
    private final SensorManager sensors;
    public void onAccuracyChanged(Sensor s, int accuracy) {}
    public void onSensorChanged(SensorEvent e) {
        still.add(e.timestamp/1000000,e.values[0],e.values[1],e.values[2]);
    }
    private TripMeter(Context context, String id, boolean recovered) {
        manager=context.getSystemService(LocationManager.class);
        subscribe();
        PowerManager pm=context.getSystemService(PowerManager.class);
        if(pm!=null) {
            awake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Movitour:ViperGPS");
            awake.setReferenceCounted(false);
            protect();
        }
        sensors = context.getSystemService(SensorManager.class);
        if (sensors != null) try {
            Sensor sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER,true);
            if(sensor==null) sensor=sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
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
        if(current!=null){
            current.handler.removeCallbacks(current.drain);
            current.pending.clear();
            try{current.manager.removeUpdates(current.backup);}catch(RuntimeException ignored){}
        }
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
        if (current != null) current.receive(fix);
    }
    private void sample(Location p) {
        long t = p.getElapsedRealtimeNanos()/1000000, now = SystemClock.elapsedRealtime();
        double err = p.hasSpeedAccuracy() ? p.getSpeedAccuracyMetersPerSecond() : -1;
        boolean fused="fused".equals(p.getProvider());
        if(fused && t-primary<=2000)return;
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
            if (meter.high != t) { if(!fused)rejected=Math.max(t,rejected); return; }
            if(interval>5000) gaps++;
        }
        if(fused)backups++;else primary=t;
        previous = new Location(p);
    }
    public static long[] end(String id) {
        flush(id);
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
