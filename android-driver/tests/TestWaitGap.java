package com.movitour.driver.meter;
import java.io.*;
class TestWaitGap {
 static Meter start(long t,double v){
  Meter m=new Meter();m.minuteMode=m.pulse25=true;m.minute=10;m.start(t,v);return m;
 }
 public static void main(String[] args)throws Exception{
  for(int k=0;k<5;k++){
   Meter m=start(0,0);
   for(int i=1;i<=59;i++)Track.accept(m,i*1000,i*1000,0,4,.1,0,4);
   long t=k==3?240000:207104;
   Track.accept(m,t,t,k==2?4:0,k==4?18:4,.1,k==1?350:3,4);
   assert m.metres==0 && m.waitMs==0 && m.interrupted;
   Track.accept(m,t,t,0,4,.1,0,4);
   Track.accept(m,t+1000,t+1000,0,4,.1,0,4);
   assert m.waitMs==(k==0?60000:0);
  }
  for(String path:args)try(BufferedReader b=new BufferedReader(new FileReader(path))){
   b.readLine();String[] first=b.readLine().split(",");
   Meter m=start(Long.parseLong(first[1]),Double.parseDouble(first[9]));
   double x=0,y=0,a=0;int gaps=0,kept=0;
   for(String l;(l=b.readLine())!=null;){
    String[] r=l.split(",");
    if(!r[3].matches("REFERENCIA_INICIAL|GPS|RECUPERACION"))continue;
    double lat=Double.parseDouble(r[4]),lon=Double.parseDouble(r[5]),acc=Double.parseDouble(r[6]);
    long t=Long.parseLong(r[1]);
    if(t>m.high){
     String code=Track.accept(m,t,t,Double.parseDouble(r[7]),acc,r[8].isEmpty()?-1:Double.parseDouble(r[8]),Math.hypot((lat-x)*110575,(lon-y)*111260),a);
     assert code.equals(r[3]):code+" "+r[0];
     if(code.equals("RECUPERACION")){gaps++;if(m.compare.old.ms>0)kept++;}
    }
    x=lat;y=lon;a=acc;
   }
   System.out.println(path+" m="+m.metres+" wait="+m.waitMs+" cents="+m.cents()+" gaps="+gaps+" kept="+kept);
  }
 }
}
