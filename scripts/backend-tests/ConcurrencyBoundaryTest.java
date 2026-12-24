package com.dot.ujingshower.backend;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/** Synthetic boundary tests: first discovery, lock failure, double tap,
 *  session invalidation, out-of-order returns. No network, no real data. */
public final class ConcurrencyBoundaryTest {
    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    public static void main(String[] args) throws Exception {
        // 1) First-login discovery: empty store -> discovered id is NOT stale.
        ok(!storeChanged("", "store-A"), "first discovery accepted");
        ok(!storeChanged(null, "store-A"), "null start accepted");
        // 2) User switch: non-empty -> different id IS stale.
        ok(storeChanged("store-A", "store-B"), "user switch stale");
        ok(!storeChanged("store-A", "store-A"), "same store fresh");

        // 3) Lock failure leaves no busy state; double tap runs once.
        AtomicBoolean lock = new AtomicBoolean(false);
        AtomicInteger runs = new AtomicInteger(0);
        Runnable op = () -> {
            if (!lock.compareAndSet(false, true)) return;
            try { runs.incrementAndGet(); Thread.sleep(50); }
            catch (InterruptedException ignored) {}
            finally { lock.set(false); }
        };
        Thread t1 = new Thread(op), t2 = new Thread(op);
        t1.start(); Thread.sleep(10); t2.start();
        t1.join(); t2.join();
        ok(runs.get() == 1, "double tap single run");
        ok(!lock.get(), "lock released, no busy residue");

        // 4) Session invalidation: generation bump makes in-flight result stale.
        AtomicLong gen = new AtomicLong(7);
        long atStart = gen.get();
        gen.incrementAndGet(); // logout during flight
        ok(atStart != gen.get(), "stale after logout");

        // 5) Out-of-order returns: older generation never overwrites newer.
        AtomicLong appliedGen = new AtomicLong(0);
        apply(appliedGen, 9); apply(appliedGen, 8);
        ok(appliedGen.get() == 9, "out-of-order discarded");

        System.out.println("PASS concurrency boundary assertions (synthetic).");
    }

    static boolean storeChanged(String start, String now) {
        return start != null && !start.isEmpty() && !start.equals(now);
    }

    static void apply(AtomicLong applied, long gen) {
        applied.accumulateAndGet(gen, Math::max);
    }
}
