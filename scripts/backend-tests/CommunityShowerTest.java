package com.dot.ujingshower.backend;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Queue;

/** Fixture tests for the SchedR-scheme shower gateway. No network, no real account. */
public final class CommunityShowerTest {
    static int n;
    static long now = 1_000_000L;

    static void ok(boolean yes, String m) {
        if (!yes) throw new AssertionError(m);
        n++;
        System.out.println("PASS " + m);
    }

    static class Wire implements ProviderHttp.Exchange {
        final Queue<String> bodies = new ArrayDeque<>();
        final Queue<String> seen = new ArrayDeque<>();
        String lastBody = "";

        public ProviderHttp.Reply once(ProviderHttp.Request req) throws IOException {
            seen.add(req.verb + " " + req.path + " app=" + req.headers.get("x-app-code")
                    + " auth=" + (req.headers.get("Authorization") != null));
            lastBody = new String(req.json, StandardCharsets.UTF_8);
            String body = bodies.poll();
            if (body == null) throw new IOException("no fixture");
            return new ProviderHttp.Reply(200, body.getBytes(StandardCharsets.UTF_8));
        }
    }

    static NativeLogin loggedIn(Wire wire) {
        CommunityLoginBinding binding = new CommunityLoginBinding("iQOO", "V2463A", () -> now);
        NativeLogin login = new NativeLogin(binding, wire, () -> now);
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":null}");
        login.requestSms("13800000000");
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"token\":\"fixture-token\","
                + "\"mobile\":\"13800000000\",\"serviceSubjectId\":\"12345\",\"college\":\"西农\"}}");
        login.submitSms("123456");
        wire.seen.clear();
        return login;
    }

    static void queueRound(Wire wire, int status, int ttl) {
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"latestStoreId\":\"s2\",\"stores\":["
                + "{\"id\":\"s2\",\"name\":\"男生浴室二楼\",\"free\":7,\"busy\":2,\"fault\":0}]}}");
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"status\":" + status + ",\"ttl\":" + ttl + "}}");
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"code\":\"12345678\"}}");
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"free\":7,\"busy\":2,\"fault\":0}}");
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"rechargeBalance\":500,\"giftBalance\":100}}");
    }

    public static void main(String[] unused) throws Exception {
        Wire wire = new Wire();
        NativeLogin login = loggedIn(wire);
        ok(login.subjectId() == 12345, "subject id retained from login");
        CommunityShowerGateway gw = new CommunityShowerGateway(login, wire, () -> now, "iQOO", "V2463A");

        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"latestStoreId\":\"s2\",\"stores\":["
                + "{\"id\":\"s1\",\"name\":\"男生浴室一楼\",\"free\":3,\"busy\":5,\"fault\":1},"
                + "{\"id\":\"s2\",\"name\":\"男生浴室二楼\",\"free\":7,\"busy\":2,\"fault\":0}]}}");
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"status\":0,\"ttl\":0,"
                + "\"codeMinHours\":1,\"codeDefaultHours\":2,\"codeMaxHours\":6}}");
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"code\":\"12345678\"}}");
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"free\":6,\"busy\":3,\"fault\":0}}");
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"rechargeBalance\":500,\"giftBalance\":100}}");
        ShowerGateway.Record r = gw.get();
        ok("s2".equals(r.roomId) && "男生浴室二楼".equals(r.room), "latest store chosen");
        ok("12345678".equals(r.code) && !r.active, "code read, inactive status");
        ok(r.available == 6 && r.total == 9, "realtime availability merged");
        ok(r.balanceFen == 600, "balance summed in fen");
        ok(wire.seen.poll().contains("shower/serviceSubject/store?serviceSubjectId=12345"), "stores route");
        wire.seen.poll(); wire.seen.poll(); wire.seen.poll();
        ok(wire.seen.poll().contains("bill/user/balance") , "balance route");

        // Activate through the controller: write then authoritative read-back.
        ShowerController ctl = ShowerController.real(gw, () -> now);
        // prime displayed state
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"latestStoreId\":\"s2\",\"stores\":["
                + "{\"id\":\"s2\",\"name\":\"男生浴室二楼\",\"free\":7,\"busy\":2,\"fault\":0}]}}");
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"status\":0,\"ttl\":0}}");
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"code\":\"12345678\"}}");
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"free\":7,\"busy\":2,\"fault\":0}}");
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"rechargeBalance\":500,\"giftBalance\":100}}");
        ShowerSnapshot ready = ctl.refresh();
        ok(ready.phase == ShowerSnapshot.Phase.READY, "controller ready snapshot");

        // controller re-reads (inactive), writes once, then read-back (active)
        queueRound(wire, 0, 0);
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":null}"); // activate write
        queueRound(wire, 1, 3600);
        ShowerSnapshot after = ctl.activate(1);
        ok(after.phase == ShowerSnapshot.Phase.ACTIVE, "activate verified by read-back: "+after.phase+" "+after.message);

        // Direct gateway activate body shape
        wire.bodies.add("{\"code\":2030223,\"message\":\"already\",\"data\":null}");
        ShowerGateway.Receipt rec = gw.activate("s2", "12345678", 1, null);
        ok(rec.decision == ShowerGateway.Decision.ACCEPTED, "already-active code accepted");
        ok(wire.lastBody.contains("\"activateTime\":60") && wire.lastBody.contains("\"force\":1")
                && wire.lastBody.contains("\"storeId\":\"s2\""), "activate body shape");

        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":null}");
        ok(gw.cancel("s2", "12345678").decision == ShowerGateway.Decision.ACCEPTED, "cancel accepted");
        ok(wire.lastBody.contains("\"serviceSubjectId\":\"12345\""), "cancel body carries subject");

        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"code\":\"65432100\"}}");
        ok(gw.setCode("654321", true), "set code update accepted");
        ok(!gw.setCode("123", true), "short code refused locally");

        // Empty store list yields diagnostic, not silent failure
        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"stores\":[]}}");
        boolean threw = false;
        try { gw.get(); } catch (IOException e) { threw = e.getMessage().contains("浴室列表为空"); }
        ok(threw, "empty stores diagnostic");

        System.out.println(n + " community shower assertions passed.");
    }
}
