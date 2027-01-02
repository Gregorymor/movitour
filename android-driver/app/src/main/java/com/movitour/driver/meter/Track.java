package com.movitour.driver.meter;
final class Track {
    static boolean relayCandidate(Meter m,long t,long now){
        return m.state==Meter.RUN && t>m.high && t<=now && t>=0;
    }
    static boolean cacheCandidate(long t,long now,long last){
        return t>last && fresh(t,now);
    }
    static boolean fresh(long t,long now){return t>=0&&t<=now&&now-t<=2000;}
    static String startIssue(long t,long now,double accuracy,boolean speed,double error,boolean fused){
        if(!fresh(t,now))return "Lectura atrasada · Esperando señal";
        if(!(accuracy>=0))return "Sin precisión de ubicación";
        if(accuracy>20)return "Precisión ±"+(long)Math.ceil(accuracy)+" m · Requiere ≤20 m";
        if(!speed)return "GPS sin dato de velocidad";
        if(fused&&error==-1)return "Respaldo sin precisión de velocidad";
        if(error!=-1&&!(error>=0&&error<=2))return "Velocidad poco precisa";
        return null;
    }
    static double filtered(double v,double error){
        return v<0.7 && (error<0||v<=error) ? 0 : v;
    }
    static boolean valid(double accuracy,double v,double error){
        return accuracy>=0&&accuracy<=20&&v>=0&&v<=55&&(error==-1||error>=0&&error<=2);
    }
    static String accept(Meter m,long t,long arrival,double v,double acc,double err,double chord,double previousAcc){
        if(t<=m.high)return "ORDEN";
        if(t>arrival)return "FUTURO";
        if(!valid(acc,v,err))return "CALIDAD";
        double speed=filtered(v,err);
        if(m.last>=0&&t-m.last<=5000){
            double seconds=(t-m.last)/1000.;
            if(chord>55*seconds+acc+previousAcc)return "SALTO";
            if(Math.abs(speed-m.speed)>12*seconds+Math.max(0,err)+2)return "ACELERACION";
        }
        // Preserve only measured fractions, never the unknown interval.
        long dt=t-m.last;
        boolean paused=m.last>=0 && dt>5000 && dt<=180000 && m.pulse25 && m.minuteMode
            && m.speed==0 && speed==0 && previousAcc>0 && previousAcc<=15 && acc>0 && acc<=15
            && chord>=0 && chord<=Math.min(8,previousAcc+acc);
        if(!paused)return m.sample(t,speed);
        Compare.Pulse pulse=m.compare.old;
        double ms=pulse.ms,metres=pulse.metres;
        String result=m.sample(t,speed);
        if("RECUPERACION".equals(result)){
            pulse.ms=ms;
            // Retain progress toward 25 m too. No distance added to the fare.
            pulse.metres=metres;
        }
        return result;
    }
}
