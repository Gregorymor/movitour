package com.movitour.driver.meter;

import java.util.Locale;

// Independent diagnostic counters. No reference to the fare accumulator.
final class Compare {
    static final class Pulse {
        final int limit;
        double metres,ms;
        long blocks;
        Pulse(int limit){this.limit=limit;}
        void gap(){metres=ms=0;}
        // Approximate a uniform speed over each accepted GPS interval.
        void add(long dt,double distance){
            double rate=distance/dt,left=dt;
            while(left>1e-8){
                double t=60000-ms;
                double d=rate==0?Double.POSITIVE_INFINITY:(limit-metres)/rate;
                if(t<=left+1e-8&&t<=d+1e-8){blocks++;left-=t;gap();}
                else if(d<=left+1e-8){left-=d;gap();}
                else {ms+=left;metres+=rate*left;return;}
            }
        }
    }
    final Pulse old=new Pulse(25),recent=new Pulse(20);
    // Pending movement is bridged only if the next fix returns to zero.
    long rest,pending,minutes,bridges;
    java.math.BigDecimal pendingPath=java.math.BigDecimal.ZERO;
    void stationary(long dt, double before,double after,java.math.BigDecimal path){
        if(before==0 && after>0 && rest>0){
            pending=dt;pendingPath=path;return;
        }
        if(pending>0 && after==0 && pending+dt<=2500 &&
            pendingPath.add(path).compareTo(java.math.BigDecimal.ONE)<=0){
            dt+=pending;bridges++;
        } else if(before!=0 || after!=0){
            rest=pending=0;return;
        }
        pending=0;
        minutes+=(rest+dt)/60000-rest/60000;
        rest+=dt;
    }
    boolean partial;
    void gap(){rest=pending=0;partial=true;old.gap();recent.gap();}
    void add(long dt,double path){old.add(dt,path);recent.add(dt,path);}
    String report(){
        return "Ensayo de pulsos sin cargo"+(partial?" (parcial)":"")+"\nMinutos completos estimados\n25 m / 60 s: "+old.blocks+" · 20 m / 60 s: "+recent.blocks+"\n";
    }
    static int parse(String reply){
        int found=-1;
        for(String line:reply.toUpperCase(Locale.ROOT).split("[\\r\\n]+")){
            String s=line.replace(" ","").trim();
            if(s.isEmpty()||s.equals("010D")||s.equals("SEARCHING..."))continue;
            if(!s.matches("410D[0-9A-F]{2}"))return -1;
            int speed=Integer.parseInt(s.substring(4),16);
            if(speed>198||(found>=0&&speed!=found))return -1;
            found=speed;
        }
        return found;
    }
    long last=-1,pairedAt=-1,count,pairs,covered;
    double distance,totalDiff;
    int previous;
    boolean enabled;
    void disconnect(){last=-1;}
    void accept(long now,int k,long fix,double gps){
        if(k<0||k>198||now<=last)return;
        long dt=now-last;
        if(last>=0&&dt<=2000){
            distance+=(k+previous)*dt/7200.;
            covered+=dt;
        }
        previous=k;last=now;count++;
        if(fix>=0&&fix>pairedAt&&now>=fix&&now-fix<=1000){
            totalDiff+=Math.abs(gps*3.6-k);pairs++;pairedAt=fix;
        }
    }
    String obd(){
        if(!enabled)return "";
        if(count==0)return "OBD sin lecturas válidas\n";
        return String.format(Locale.US,"OBD auxiliar sin cargo · %d lecturas\n%.3f km en %.1f s observados\n",count,distance/1000,covered/1000.)+
            (pairs==0?"Sin pares GPS/OBD\n":String.format(Locale.US,"Diferencia media absoluta %.2f km/h (%d pares)\n",totalDiff/pairs));
    }
}
