package com.movitour.driver.meter;

import java.math.*;
final class Meter {
    static final int FREE=0, RUN=1, END=2;
    // A locked fleet must have the complete tariff stored by a validated sync.
    static boolean savedRate(long version,boolean locked,int base,int km,int minute,int minimum){
        return version>0 && (!locked || (base>=0 && base<=99999 && km>0 && km<=99999
            && minute>0 && minute<=99999 && minimum>=0 && minimum<=99999));
    }
    volatile int state;
    String trace;
    int base=50,km=50,minute=6,minimum=250;
    double threshold(){return minute*1000.0/(60*km);}
    static int parse(String value,boolean positive){
        String text=value.trim().replace(',','.');
        if(!text.matches("[0-9]{1,3}([.][0-9]{1,2})?"))throw new IllegalArgumentException();
        int cents=new java.math.BigDecimal(text).movePointRight(2).intValueExact();
        if(positive && cents==0)throw new IllegalArgumentException();
        return cents;
    }
    static final MathContext MC=MathContext.DECIMAL128;
    static final BigDecimal MIN=BigDecimal.valueOf(60000);
    volatile double metres,speed,billable,estimated;
    volatile long waitMs,elapsed,last=-1;
    volatile boolean interrupted;
    Compare compare=new Compare();
    long high=-1,covered;
    // Only intervals with two filtered zero endpoints count as stationary.
    long zeroMs, switches;
    boolean splitKnown;
    long stopped,blocks,graceMs,longest;
    boolean minuteMode, pulse25;
    long supportedMs;
    volatile long refStart=-1,refTotal;
    synchronized long reference(long now){return refTotal+(refStart<0?0:Math.max(0,now-refStart));}
    synchronized void toggleReference(long now){
        if(state!=RUN)return;
        if(refStart<0)refStart=now;
        else{refTotal=reference(now);refStart=-1;}
    }
    // The reference and legacy simulations still reset on every GPS gap.
    synchronized String stationaryGap(long now){
        long dt=now-last;
        if(!pulse25||!minuteMode||state!=RUN||last<0||now<=high||dt<=5000||dt>60000||speed!=0)
            throw new IllegalStateException();
        interrupted=true;
        stopped=0;
        compare.rest=compare.pending=0;compare.partial=true;compare.recent.gap();
        compare.old.add(dt,0);
        supportedMs+=dt;
        elapsed+=dt;
        last=high=now;
        publish();
        return "RECUPERACION";
    }
    long paidMinutes(){return pulse25?compare.old.blocks:blocks;}
    BigDecimal billedDistance(){return minuteMode?distance:charged;}
    BigDecimal billedTime(){return minuteMode?MIN.multiply(BigDecimal.valueOf(paidMinutes())):waiting;}
    boolean atStop(){return minuteMode?(pulse25?speed<=25.0/60:speed==0):speed<threshold();}
    private String estimate(String name,long minutes){
        BigDecimal total=amount(distance,MIN.multiply(BigDecimal.valueOf(minutes)));
        if(state==END)total=total.max(BigDecimal.valueOf(minimum));
        return name+" · "+minutes+" min · USD "+total.movePointLeft(2).setScale(2,RoundingMode.HALF_UP).toPlainString()+"\n";
    }
    private String alternatives(){
        if(state==FREE||!minuteMode)return "";
        return (pulse25?"COMPARACIÓN · SIN SUMAR AL TOTAL":"ENSAYOS SIN CARGO")+(interrupted?" · PARCIAL":"")+"\nMisma distancia y tarifa. Solo cambia la espera.\n"+
            estimate("Cero continuo",blocks)+estimate("Cero con tolerancia",compare.minutes)+
            "Picos aislados admitidos: "+compare.bridges+" (máx. 1 m en 2,5 s)\n"+
            estimate(pulse25?"Principal 25 m o 60 s + sensor":"25 m o 60 s",compare.old.blocks)+estimate("20 m o 60 s",compare.recent.blocks);
    }
    private String comparison(){
        if(state==FREE)return "";
        if(!minuteMode)return "Método S activo\n";
        BigDecimal old=amount(charged,waiting);
        if(state==END)old=old.max(BigDecimal.valueOf(minimum));
        return (interrupted?"Registro incompleto · solo datos válidos\n":"")+
            (refTotal>0?"Cronómetro manual sin cargo: "+refTotal/1000.+" s\n":"")+(pulse25?"Espera asistida por sensor: "+supportedMs/1000.+" s (incluida)\nEspera · minutos por 25 m o 60 s: ":"Espera · minutos completos por parada: ")+paidMinutes()+
            "\nParada máxima registrada: "+longest/1000.+" s"+
            "\nComparación sin cargo · S: USD "+old.movePointLeft(2).setScale(2,RoundingMode.HALF_UP).toPlainString()+"\n";
    }
    synchronized String diagnostic(){return alternatives()+comparison()+audit()+compare.obd();}
    synchronized String audit(){
        BigDecimal slow=waiting.subtract(BigDecimal.valueOf(zeroMs)).movePointLeft(3);
        BigDecimal seconds=waiting.movePointLeft(3);
        String split=splitKnown?String.format(java.util.Locale.US,
            "Velocidad filtrada cero: %.3f s%nEspera con movimiento estimado: %.3f s%nCambios de modalidad: %d%n",
            zeroMs/1000.,slow,switches):"Desglose de espera no disponible\n";
        return String.format(java.util.Locale.US,
            "Método S · cruce %.3f km/h%nEspera total: %.3f s%n%sDistancia sin cargo por km: %.1f m%n",
            threshold()*3.6,seconds,split,distance.subtract(charged));
    }
    BigDecimal distance=BigDecimal.ZERO, charged=BigDecimal.ZERO, waiting=BigDecimal.ZERO;
    synchronized void restore(String d,String b,String w,long duration){
        stopped=longest=blocks=0;compare=new Compare();compare.gap();splitKnown=false;distance=new BigDecimal(d);charged=new BigDecimal(b);waiting=new BigDecimal(w);
        elapsed=duration;publish();last=high=-1;interrupted=true;state=RUN;
    }
    void publish(){
        metres=distance.doubleValue();billable=charged.doubleValue();waitMs=billedTime().longValue();
    }
    synchronized void gap(){if(state==RUN){stopped=0;interrupted=true;compare.gap();last=-1;}}
    synchronized void start(long now,double velocity){
        continued=false;refStart=-1;refTotal=supportedMs=0;compare=new Compare();stopped=blocks=graceMs=longest=zeroMs=switches=0;splitKnown=true;distance=charged=waiting=BigDecimal.ZERO;covered=0;estimated=elapsed=0;publish();
        interrupted=false;last=high=now;speed=velocity;state=RUN;
    }
    // Integrate linear speed. Below the crossover only time contributes.
    synchronized String sample(long now,double v){
        if(state!=RUN||now<=high)return "ORDEN";
        if(!Double.isFinite(v)||v<0||v>55){gap();return "VELOCIDAD_INVALIDA";}
        long dt=now-last;
        boolean lost=last<0||dt>5000;
        if(lost){stopped=0;interrupted=true;compare.gap();}
        else {
            BigDecimal a=BigDecimal.valueOf(speed),b=BigDecimal.valueOf(v);
            BigDecimal lo=a.min(b),hi=a.max(b),ms=BigDecimal.valueOf(dt);
            BigDecimal cross=BigDecimal.valueOf(minute*1000L).divide(BigDecimal.valueOf(60L*km),MC);
            if(a.signum()==0&&b.signum()==0){
                zeroMs+=dt;
                blocks+=(stopped+dt)/60000-stopped/60000;
                graceMs+=Math.max(0,stopped+dt-60000)-Math.max(0,stopped-60000);
                stopped+=dt;
                longest=Math.max(longest,stopped);
            }else stopped=0;
            if((a.compareTo(cross)<0)!=(b.compareTo(cross)<0))switches++;
            BigDecimal path=a.add(b).multiply(ms).movePointLeft(3).divide(BigDecimal.valueOf(2));
            compare.stationary(dt,speed,v,path);compare.add(dt,path.doubleValue());distance=distance.add(path);
            if(lo.compareTo(cross)>=0)charged=charged.add(path);
            else if(hi.compareTo(cross)<=0)waiting=waiting.add(ms);
            else {
                BigDecimal slow=ms.multiply(cross.subtract(lo)).divide(hi.subtract(lo),MC);
                waiting=waiting.add(slow);
                charged=charged.add(ms.subtract(slow).multiply(hi.add(cross)).divide(BigDecimal.valueOf(2000)));
            }
            if(covered>=0)covered+=dt;elapsed+=dt;publish();
        }
        last=high=now;speed=v;
        return lost?"RECUPERACION":"GPS";
    }
    synchronized BigDecimal subtotal(){
        if(state==FREE)return BigDecimal.ZERO;
        return amount(billedDistance(),billedTime());
    }
    private BigDecimal amount(BigDecimal charged,BigDecimal waiting){
        BigDecimal value=charged.multiply(BigDecimal.valueOf(60L*km)).add(waiting.multiply(BigDecimal.valueOf(minute)))
            .divide(MIN,MC).add(BigDecimal.valueOf(base));
        return value;
    }
    boolean continued;
    synchronized boolean resumeTrip(long now,double velocity){
        if(state!=END||now<high||!Double.isFinite(velocity)||velocity<0||velocity>55)return false;
        last=high=now;
        speed=velocity;
        continued=true;
        state=RUN;
        return true;
    }
    synchronized BigDecimal raw(){
        BigDecimal value=subtotal();
        return (state==END||continued&&state==RUN)?value.max(BigDecimal.valueOf(minimum)):value;
    }
    synchronized long cents(){return raw().setScale(0,RoundingMode.HALF_UP).longValueExact();}
    synchronized long subtotalCents(){return subtotal().setScale(0,RoundingMode.HALF_UP).longValueExact();}
    synchronized String breakdown(boolean gps){
        BigDecimal travel=billedDistance().multiply(BigDecimal.valueOf(km)).movePointLeft(5);
        BigDecimal idle=billedTime().multiply(BigDecimal.valueOf(minute)).divide(MIN,MC).movePointLeft(2);
        return String.format(java.util.Locale.US,
            "Km por distancia %.4f%nKm en espera %.4f%nDistancia USD %.5f%nEspera USD %.5f%nSubtotal USD %.5f%nAntes del minimo USD %.2f%nAjuste minimo USD %.2f%n",
            billedDistance().movePointLeft(3),distance.subtract(billedDistance()).movePointLeft(3),travel,idle,subtotal().movePointLeft(2),
            subtotalCents()/100.,(cents()-subtotalCents())/100.)+
            alternatives()+comparison()+audit()+compare.obd()+(!gps?"":covered<0?"Cobertura no disponible\n":String.format(java.util.Locale.US,
            "Intervalos integrados %.3f s%nTiempo sin integrar %.3f s%n",covered/1000.,Math.max(0,elapsed-covered)/1000.));
    }
    synchronized void finishGps(long now,long start){if(refStart>=0)toggleReference(now);elapsed=Math.max(0,now-start);finish();}
    synchronized void finish(){if(state==RUN)state=END;}
}
