package com.movitour.driver.meter;
public final class TestProbe {
 public static void main(String[] args){
  // Real 3.9.18 gap: latest valid +0, fresh quality rejection +1s/+2s.
  assert !FixHealth.shouldProbe(11000,10000,11000,10000,0);
  assert FixHealth.shouldProbe(12000,10000,12000,10000,0);
  assert !FixHealth.shouldProbe(12000,10000,12000,11500,0); // backup healthy
  assert !FixHealth.shouldProbe(12000,10000,12000,10000,27000); // rate limit
  assert !FixHealth.shouldProbe(12000,10000,-1,10000,0); // no degradation evidence
  assert !FixHealth.shouldProbe(12000,11000,10500,11000,0); // older rejection
  assert !FixHealth.shouldProbe(12000,10000,13000,10000,0); // future
  assert !FixHealth.shouldProbe(15001,10000,13000,10000,0); // stale
  assert FixHealth.freshProbe(12000,12001,11000);
  assert !FixHealth.freshProbe(11000,12001,11000); // duplicate
  assert !FixHealth.freshProbe(9000,12001,8000); // cached/stale
  assert !FixHealth.freshProbe(13000,12001,11000); // future
  // Reconstruct timing only, no invented location samples.
  // Times use the recorded six-second diagnostic interval.
  assert FixHealth.shouldProbe(219839012,219836444,219838444,219836444,0);
  assert !FixHealth.earlyRetry(219839012,219836444,219838444,219836444);
  System.out.println("14 comprobaciones nuevo sondeo: OK");
 }
}
