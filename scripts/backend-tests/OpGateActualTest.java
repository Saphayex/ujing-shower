package com.dot.ujingshower.backend;

import com.dot.ujingshower.ui.OpGate;

import java.util.concurrent.atomic.AtomicInteger;

/** Exercises the actual OpGate lock used by main UI and widget. */
public final class OpGateActualTest {
    public static void main(String[] args) throws Exception {
        AtomicInteger runs = new AtomicInteger(0);
        Runnable op = () -> {
            if (!OpGate.tryAcquire()) return;
            try { runs.incrementAndGet(); Thread.sleep(60); }
            catch (InterruptedException ignored) {}
            finally { OpGate.release(); }
        };
        Thread a = new Thread(op), b = new Thread(op);
        a.start(); Thread.sleep(15); b.start();
        a.join(); b.join();
        if (runs.get() != 1) throw new AssertionError("double tap ran " + runs.get());
        if (OpGate.busy()) throw new AssertionError("busy residue");
        if (!OpGate.tryAcquire()) throw new AssertionError("lock not reusable");
        OpGate.release();
        System.out.println("PASS actual OpGate lock assertions.");
    }
}
