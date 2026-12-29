package com.movitour.driver.meter;
public class TestViper {
    public static void main(String[] args) {
        Meter m=new Meter();
        m.minuteMode=m.pulse25=true;
        m.start(0,0);
        for(int i=1;i<=1860;i++){
            Track.accept(m,i*1000,i*1000,0,4,.1,0,4);
            assert m.waitMs==i/60*60000L;
        }
        assert m.metres==0 && !m.interrupted;
        Track.accept(m,2160000,2160000,0,4,.1,0,4);
        assert m.waitMs==1860000 && m.interrupted;
        m.start(0,10);
        for(int i=1;i<=300;i++)Track.accept(m,i*1000,i*1000,10,4,.1,10,4);
        assert m.waitMs==0 && Math.abs(m.metres-3000)<.001;
        System.out.println("OK 59/60 s, 26 a 31 min, corte sin respaldo y 3 km en movimiento");
    }
}
