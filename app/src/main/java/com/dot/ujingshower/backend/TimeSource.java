package com.dot.ujingshower.backend;
/** Epoch milliseconds; convenient to inject a deterministic clock during tests. */
public interface TimeSource { long now(); }
