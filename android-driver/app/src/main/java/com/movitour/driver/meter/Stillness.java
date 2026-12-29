package com.movitour.driver.meter;
// Sensor timestamps use the elapsedRealtime clock. A missing sample stream is not a stop.
final class Stillness {
    private long since=-1,last=-1;
    private float x,y,z;
    synchronized void add(long t,float a,float b,float c){
        if(t<=last)return;
        double g=a*a+b*b+c*c;
        if(!(g>=86 && g<=107)){since=last=-1;return;}
        double change=(a-x)*(a-x)+(b-y)*(b-y)+(c-z)*(c-z);
        if(last<0||t-last>500||change>.16){
            since=t;x=a;y=b;z=c;
        }
        last=t;
    }
    synchronized boolean continuous(long from,long to){
        return since>=0 && since<=from && to>from && last>=to-300;
    }
    synchronized boolean supported(long from,long to,double chord,double a,double b,
                                   double v0,double v1,double e0,double e1){
        return to-from>5000 && to-from<=60000 && continuous(from,to)
            && a>=0 && b>=0 && a<=10 && b<=10 && chord>=0 && chord<=5
            && v0>=0&&v0<=.2&&v1>=0&&v1<=.2&&e0>=0&&e0<=1&&e1>=0&&e1<=1;
    }
}
