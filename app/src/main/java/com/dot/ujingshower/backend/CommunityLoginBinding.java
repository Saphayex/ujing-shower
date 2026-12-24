package com.dot.ujingshower.backend;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * SMS login following the community-client scheme documented by SchedR
 * (github.com/Alansmaolt/SchedR, commit 29f799e, based on f3ngka0/youwu, MIT;
 * SchedR modifications are for personal non-commercial use).
 *
 * Protocol, as implemented by that project:
 *   GET  /api/v1/v1/captcha?mobile=..&type=1|3&sessionId=AFS_SWITCH_OFF&token=AFS_SWITCH_OFF&sig=AFS_SWITCH_OFF
 *   POST /api/v1/login   {"mobile":"..","captcha":".."}
 *   headers: x-app-code=ZA, x-app-version, x-mobile-brand/model/id, weex-version
 *   envelope: {"code":0,"message":"..","data":{token,nickName,mobile,userId,serviceSubjectId,college}}
 *
 * This is an unofficial client for the user's own account. It sends the real
 * device brand/model supplied by the host instead of a spoofed handset.
 */
final class CommunityLoginBinding implements NativeLogin.Binding {
    private static final String APP_CODE_LOGIN = "ZA";
    private static final String APP_VERSION = "2.4.14";
    private static final String WEEX_VERSION = "1.1.68";
    private static final long GRANT_TTL_MS = 30L * 24 * 3600 * 1000;

    private final String brand;
    private final String model;
    private final TimeSource clock;
    private String lastError = "";
    private String profileSummary = "";
    private String pendingMobile = "";
    private long subjectId = -1;
    private String loginDataKeys = "";
    private String subjectIdRaw = "";

    CommunityLoginBinding(String brand, String model, TimeSource clock) {
        this.brand = clean(brand, "Android");
        this.model = clean(model, "Android");
        this.clock = clock;
    }

    private static String clean(String v, String fallback) {
        if (v == null) return fallback;
        String t = v.trim();
        if (t.isEmpty() || t.length() > 64) return fallback;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c < 32 || c > 126) return fallback;
        }
        return t;
    }

    private Map<String, String> headers() {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("x-app-code", APP_CODE_LOGIN);
        h.put("x-app-version", APP_VERSION);
        h.put("x-mobile-brand", brand);
        h.put("x-mobile-model", model);
        h.put("x-mobile-id", "");
        h.put("weex-version", WEEX_VERSION);
        h.put("User-Agent", "okhttp/4.3.1");
        return h;
    }

    public boolean registrationVerifiedForThisApplication() { return true; }

    /** The reference scheme has no interactive challenge step. */
    public boolean hasValidInteractiveProof(String mobile) { return true; }

    public ProviderHttp.Request createSmsRequest(String mobile) {
        return createSmsRequest(mobile, false);
    }

    public ProviderHttp.Request createSmsRequest(String mobile, boolean voice) {
        lastError = "";
        pendingMobile = mobile;
        String path = "/api/v1/v1/captcha?mobile=" + mobile
                + "&type=" + (voice ? 3 : 1)
                + "&sessionId=AFS_SWITCH_OFF&token=AFS_SWITCH_OFF&sig=AFS_SWITCH_OFF";
        return new ProviderHttp.Request("GET", path, new byte[0], headers());
    }

    public boolean acceptedDelivery(ProviderHttp.Reply reply) {
        Map<String, Object> env = envelope(reply);
        if (env == null) return false;
        int code = code(env);
        if (code == 0) return true;
        lastError = friendly(code, message(env), "验证码发送失败");
        return false;
    }

    public ProviderHttp.Request redeemSms(String mobile, char[] userCode) {
        String body = "{\"mobile\":" + MiniJson.quote(mobile)
                + ",\"captcha\":" + MiniJson.quote(new String(userCode)) + "}";
        return new ProviderHttp.Request("POST", "/api/v1/login",
                body.getBytes(StandardCharsets.UTF_8), headers());
    }

    public NativeLogin.Grant validateGrant(ProviderHttp.Reply reply) {
        Map<String, Object> env = envelope(reply);
        if (env == null) { lastError = "服务返回格式异常，请稍后重试"; return null; }
        int code = code(env);
        Object data = env.get("data");
        if (code != 0 || !(data instanceof Map)) {
            lastError = friendly(code, message(env), "登录失败");
            return null;
        }
        Map<?, ?> d = (Map<?, ?>) data;
        String token = str(d.get("token"));
        if (token.isEmpty()) { lastError = "服务未返回登录凭据"; return null; }
        String mobile = str(d.get("mobile"));
        if (mobile.isEmpty()) mobile = pendingMobile;
        String nick = str(d.get("nickName"));
        String college = str(d.get("college"));
        long sid = -1;
        for (String key : new String[]{"serviceSubjectId","serviceSubjectID","subjectId","collegeId","schoolId"}) {
            sid = num(d.get(key));
            if (sid > 0) break;
        }
        StringBuilder kb=new StringBuilder();for(Object k:d.keySet()){if(kb.length()>0)kb.append("/");kb.append(k);}loginDataKeys=kb.toString();
        StringBuilder summary = new StringBuilder();
        if (!nick.isEmpty() && !nick.matches("1[0-9]{10}")) summary.append(nick);
        if (!mobile.isEmpty()) {
            if (summary.length() > 0) summary.append(" · ");
            summary.append(maskMobile(mobile));
        }
        if (!college.isEmpty()) {
            if (summary.length() > 0) summary.append(" · ");
            summary.append(college);
        }
        if (sid > 0) {
            if (summary.length() > 0) summary.append(" · ");
            summary.append("服务主体 ").append(sid);
        }
        profileSummary = summary.toString();
        subjectId = sid;
        String subject = mobile.isEmpty() ? "ujing-account" : mobile;
        return new NativeLogin.Grant(token.getBytes(StandardCharsets.UTF_8),
                clock.now() + GRANT_TTL_MS, subject);
    }

    public void clear() {
        pendingMobile = "";
        // Keep profileSummary while authenticated; NativeLogin clears it on logout via clearProfile.
    }

    public String lastError() { return lastError; }
    public String profileSummary() { return profileSummary; }
    public void restoreProfile(String summary) { profileSummary = summary == null ? "" : summary; }
    public long subjectId() { return subjectId; }
    public String loginDataKeys() { return loginDataKeys; }
    public String subjectIdRaw() { return subjectIdRaw; }
    public void restoreSubjectId(long sid) { subjectId = sid; }
    public void clearProfile() { profileSummary = ""; lastError = ""; subjectId = -1; }

    private Map<String, Object> envelope(ProviderHttp.Reply reply) {
        try {
            return MiniJson.object(reply.data);
        } catch (RuntimeException e) {
            lastError = "服务返回格式异常，请稍后重试";
            return null;
        }
    }

    private static int code(Map<String, Object> env) {
        Object c = env.get("code");
        return c instanceof Number ? ((Number) c).intValue() : -1;
    }

    private static String message(Map<String, Object> env) {
        return str(env.get("message"));
    }

    private static String str(Object o) {
        return o instanceof String ? ((String) o).trim() : "";
    }

    private static long num(Object o) {
        if (o instanceof Number) return ((Number) o).longValue();
        if (o instanceof String) {
            try { return Long.parseLong(((String) o).trim()); }
            catch (NumberFormatException e) { return -1; }
        }
        return -1;
    }

    private static String maskMobile(String mobile) {
        if (mobile.length() == 11) return mobile.substring(0, 3) + "****" + mobile.substring(7);
        return mobile;
    }

    private static String friendly(int code, String msg, String fallback) {
        switch (code) {
            case 1012: return "验证码发送太频繁，请稍后再试";
            case 1101: return "验证码不存在或已过期，请重新获取";
            case 1102: return "验证码错误，请核对后重试";
            default:
                if (!msg.isEmpty() && msg.length() <= 60) return msg;
                return fallback + (code > 0 ? "（" + code + "）" : "");
        }
    }
}
