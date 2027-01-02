package com.movitour.driver.meter;
// Only accelerate recovery, never classify movement, fill a gap or change fare.
final class FixHealth {
    // Probe before watchdog re-enrollment, only with a fresh quality rejection.
    // Never probe when an accepted primary or fallback fix is recent.
    static boolean shouldProbe(long now,long primary,long rejected,long accepted,long nextProbe){
        return now>=nextProbe && primary>=0 && rejected>primary && rejected<=now
            && now-rejected<=2000 && now-primary>=2000
            && (accepted<0 || (accepted<=now && now-accepted>=2000));
    }
    static boolean freshProbe(long t,long now,long accepted){
        return t>=0 && t>accepted && t<=now && now-t<=2000;
    }
    static boolean earlyRetry(long now,long primary,long rejected,long accepted){
        return primary>=0 && rejected>primary && rejected<=now
            && now-rejected<=2000 && now-primary>=3000
            && (accepted<0 || (accepted<=now && now-accepted>=3000));
    }
}
