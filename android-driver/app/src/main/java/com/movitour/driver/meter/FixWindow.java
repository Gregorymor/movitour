package com.movitour.driver.meter;

import java.util.TreeMap;

// Only hold after a possible gap. Earlier fixes from another channel may still be in flight.
final class FixWindow<T> {
    private final TreeMap<Long,T> ordered=new TreeMap<>();
    boolean waiting(){return !ordered.isEmpty();}
    void offer(long time,T value){ordered.put(time,value);}
    void offerFallback(long time,T value){ordered.putIfAbsent(time,value);}
    T next(){return ordered.isEmpty()?null:ordered.pollFirstEntry().getValue();}
    void clear(){ordered.clear();}
}
