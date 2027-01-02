package com.movitour.driver.meter;
public final class TestFixHealth {
    public static void main(String[] args){
        assert FixHealth.earlyRetry(15000,12000,14000,12000); // three seconds of quality rejection
        assert !FixHealth.earlyRetry(14000,12000,14000,12000); // isolated rejection
        assert !FixHealth.earlyRetry(15000,12000,14000,14000); // backup continues
        assert !FixHealth.earlyRetry(15000,12000,-1,12000); // normal silence: old watchdog
        assert !FixHealth.earlyRetry(15000,14000,13000,14000); // good primary recovered
        assert !FixHealth.earlyRetry(15000,12000,16000,12000); // future invalid
        assert !FixHealth.earlyRetry(16001,12000,14000,12000); // stale event
        assert FixHealth.earlyRetry(15000,12000,14000,-1); // no accepted measurement yet
        System.out.println("8 comprobaciones recuperación anticipada: OK");
    }
}
