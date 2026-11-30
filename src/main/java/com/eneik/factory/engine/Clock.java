package com.eneik.factory.engine;

/** Injectable time source so heartbeat and retry timing are reproducible in tests. */
public interface Clock {

    long nowMillis();
}
