package com.movitour.driver.meter;
public final class TestStillness {
 static boolean check(Stillness s,long t,long end){return s.supported(t,end,2,4,4,0,0,.2,.2);}
 public static void main(String[] args){
    for(int step:new int[]{6,30,60}){
        Stillness s=new Stillness(); Meter m=new Meter();
        m.minuteMode=m.pulse25=true;m.minute=10;m.start(0,0);
        s.add(0,0,0,9.81f);
        for(int t=100;t<=3600000;t+=100){
            s.add(t,0,0,9.81f);
            if(t%(step*1000)==0){
                assert check(s,m.last,t);
                m.stationaryGap(t);
            }
        }
        assert m.waitMs==3600000 && m.metres==0 && m.cents()==650 && m.interrupted;
        assert !check(s,0,3600000);
        System.out.println(step+" s: "+m.paidMinutes()+" min");
    }
    Stillness s=new Stillness();
    for(int t=0;t<=10000;t+=100)s.add(t,0,0,t==3000?12:9.81f);
    assert !check(s,0,10000);
    assert check(s,4000,10000);
    assert !s.supported(4000,10000,20,4,4,0,0,.2,.2);
    assert !s.supported(4000,10000,2,4,4,0,2,.2,.2);
    assert !s.supported(4000,10000,2,4,18,0,0,.2,.2);
    s.add(14000,0,0,9.81f);assert !check(s,4000,14000);
    Meter m=new Meter();m.minuteMode=m.pulse25=true;m.start(0,0);m.toggleReference(0);
    for(int i=1;i<=55;i++)m.sample(i*1000,0);
    m.stationaryGap(61000);assert m.waitMs==60000;
    m.sample(1414000,0);assert m.waitMs==60000 && m.interrupted;
    m.finishGps(3600000,0);assert m.refTotal==3600000&&m.waitMs==60000&&m.refStart<0;
    System.out.println("OK sin doble cargo, sensor interrumpido, movimiento, señal deficiente y cierre");
 }
}
