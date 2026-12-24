package com.dot.ujingshower.backend;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Queue;

/** Fixture tests for the SchedR-scheme login binding. No network, no real account. */
public final class CommunityLoginTest {
    static int n;
    static long now = 1_000_000L;

    static void ok(boolean yes, String m) {
        if (!yes) throw new AssertionError(m);
        n++;
        System.out.println("PASS " + m);
    }

    static class Wire implements ProviderHttp.Exchange {
        final Queue<String> bodies = new ArrayDeque<>();
        ProviderHttp.Request last;
        String lastBody = "";
        int calls;

        public ProviderHttp.Reply once(ProviderHttp.Request req) throws IOException {
            calls++;
            last = req;
            lastBody = new String(req.json, StandardCharsets.UTF_8);
            String body = bodies.poll();
            if (body == null) throw new IOException("no fixture");
            return new ProviderHttp.Reply(200, body.getBytes(StandardCharsets.UTF_8));
        }
    }

    public static void main(String[] unused) {
        Wire wire = new Wire();
        CommunityLoginBinding binding = new CommunityLoginBinding("iQOO", "V2463A", () -> now);
        NativeLogin login = new NativeLogin(binding, wire, () -> now);
        ok(login.state() == NativeLogin.Stage.IDLE, "community binding starts at phone entry");

        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":null}");
        ok(login.requestSms("13800000000") == NativeLogin.Stage.SMS_SENT, "captcha accepted enables code entry");
        ok("GET".equals(wire.last.verb)
                && wire.last.path.equals("/api/v1/v1/captcha?mobile=13800000000&type=1"
                + "&sessionId=AFS_SWITCH_OFF&token=AFS_SWITCH_OFF&sig=AFS_SWITCH_OFF"),
                "captcha route matches reference scheme");
        ok("ZA".equals(wire.last.headers.get("x-app-code"))
                && "iQOO".equals(wire.last.headers.get("x-mobile-brand"))
                && "V2463A".equals(wire.last.headers.get("x-mobile-model")),
                "login headers carry app code and real device");

        wire.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":{\"token\":\"fixture-token\","
                + "\"nickName\":\"测试\",\"mobile\":\"13800000000\",\"userId\":42,"
                + "\"serviceSubjectId\":12345,\"college\":\"西北农林科技大学\"}}");
        ok(login.submitSms("123456") == NativeLogin.Stage.AUTHENTICATED, "login envelope authenticates");
        ok("POST".equals(wire.last.verb) && "/api/v1/login".equals(wire.last.path),
                "login route matches reference scheme");
        String sent = wire.lastBody;
        ok(sent.equals("{\"mobile\":\"13800000000\",\"captcha\":\"123456\"}"), "login body shape");
        ok(login.accountSummary().contains("138****0000")
                && login.accountSummary().contains("服务主体 12345"), "account summary masked and complete");
        String[] snap = login.snapshotForStore();
        ok(snap != null && "fixture-token".equals(snap[0]), "snapshot available for encrypted store");

        NativeLogin restored = new NativeLogin(
                new CommunityLoginBinding("iQOO", "V2463A", () -> now), wire, () -> now);
        ok(restored.restore(snap[0], Long.parseLong(snap[1]), snap[2], snap[3])
                && restored.state() == NativeLogin.Stage.AUTHENTICATED, "session restores from store snapshot");
        ok(!restored.restore("x", now - 1, "13800000000", ""), "expired snapshot refused");

        // Definite server rejections return to phone entry with a readable error.
        Wire wire2 = new Wire();
        NativeLogin login2 = new NativeLogin(
                new CommunityLoginBinding("iQOO", "V2463A", () -> now), wire2, () -> now);
        wire2.bodies.add("{\"code\":1012,\"message\":\"too frequent\",\"data\":null}");
        ok(login2.requestSms("13800000000") == NativeLogin.Stage.IDLE
                && login2.lastError().contains("太频繁"), "rate limit mapped to readable error");
        wire2.bodies.add("{\"code\":0,\"message\":\"ok\",\"data\":null}");
        ok(login2.requestSms("13800000000", true) == NativeLogin.Stage.SMS_SENT
                && wire2.last.path.contains("type=3"), "voice captcha uses type 3");
        wire2.bodies.add("{\"code\":1102,\"message\":\"bad code\",\"data\":null}");
        ok(login2.submitSms("000000") == NativeLogin.Stage.IDLE
                && login2.lastError().contains("验证码错误"), "wrong code mapped, back to phone entry");

        // Unsafe captcha-like routes stay rejected by the transport guard.
        boolean rejected = false;
        try {
            new ProviderHttp.Request("GET",
                    "/api/v1/v1/captcha?mobile=13800000000&type=1&sessionId=x&token=y&sig=z",
                    new byte[0], java.util.Collections.emptyMap());
        } catch (IllegalArgumentException e) {
            rejected = true;
        }
        ok(rejected, "non-reference captcha query rejected");

        System.out.println(n + " community login assertions passed.");
    }
}
