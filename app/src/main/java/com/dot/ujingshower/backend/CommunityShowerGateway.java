package com.dot.ujingshower.backend;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Shower business calls following the SchedR community-client scheme
 * (github.com/Alansmaolt/SchedR commit 29f799e; personal non-commercial use).
 *
 *   GET  shower/serviceSubject/store?serviceSubjectId=   store list + latestStoreId
 *   GET  shower/user/status?serviceSubjectId=            status 0/3 = inactive, ttl seconds
 *   GET  shower/showerCode?serviceSubjectId=             8-digit code
 *   GET  shower/store/realtime?storeId=                  free/busy/fault
 *   GET  bill/user/balance?serviceSubjectId=             balances in fen (app code BA)
 *   POST shower/showerCode/activate {serviceSubjectId,storeId,code,activateTime,force}
 *   POST shower/showerCode/cancel   {serviceSubjectId,storeId,code}
 *   POST shower/showerCode/create|update {serviceSubjectId,code(6 digits)}
 * Shower calls use app code DA. Envelope: {"code":0,"message":"..","data":..}
 */
public final class CommunityShowerGateway implements ShowerGateway {
    private static final String APP_VERSION = "2.4.14";
    private static final String WEEX_VERSION = "1.1.68";

    private final NativeLogin login;
    private final ProviderHttp.Exchange http;
    private final TimeSource clock;
    private final String brand;
    private final String model;

    private String selectedStoreId = "";
    private List<Place> places = new ArrayList<>();
    private String lastError = "";
    private String diagnostic = "";
    private long resolvedSid = -1;

    public static final class Place {
        public final String id, name;
        public final int free, total;
        Place(String id, String name, int free, int total) {
            this.id = id; this.name = name; this.free = free; this.total = total;
        }
    }

    CommunityShowerGateway(NativeLogin login, ProviderHttp.Exchange http, TimeSource clock,
                           String brand, String model) {
        this.login = login;
        this.http = http;
        this.clock = clock;
        this.brand = clean(brand);
        this.model = clean(model);
    }

    public static CommunityShowerGateway production(NativeLogin login, String brand, String model) {
        return new CommunityShowerGateway(login, new ProviderHttp.Https(),
                System::currentTimeMillis, brand, model);
    }

    private static String clean(String v) {
        if (v == null) return "Android";
        String t = v.trim();
        if (t.isEmpty() || t.length() > 64) return "Android";
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c < 32 || c > 126) return "Android";
        }
        return t;
    }

    public synchronized void selectStore(String storeId) {
        selectedStoreId = storeId == null ? "" : storeId;
    }

    public synchronized List<Place> places() { return new ArrayList<>(places); }
    public synchronized String selectedStoreId() { return selectedStoreId; }
    public synchronized String lastError() { return lastError; }
    public synchronized String diagnostic() { return diagnostic; }

    private Map<String, String> headers(String appCode) throws IOException {
        NativeLogin.Grant grant = login.currentGrant();
        if (grant == null) throw new IOException("未登录或登录已过期");
        Map<String, String> h = new LinkedHashMap<>();
        h.put("x-app-code", appCode);
        h.put("x-app-version", APP_VERSION);
        h.put("x-mobile-brand", brand);
        h.put("x-mobile-model", model);
        h.put("x-mobile-id", "");
        h.put("weex-version", WEEX_VERSION);
        h.put("User-Agent", "okhttp/4.3.1");
        h.put("Authorization", "Bearer " + new String(grant.transientCopy(), StandardCharsets.UTF_8));
        return h;
    }

    private static final class Envelope {
        int code = -1;
        String message = "";
        Object data;
        @SuppressWarnings("unchecked")
        Map<String, Object> obj() { return data instanceof Map ? (Map<String, Object>) data : null; }
    }

    private Envelope call(String verb, String path, String appCode, String jsonBody) throws IOException {
        byte[] body = jsonBody == null ? new byte[0] : jsonBody.getBytes(StandardCharsets.UTF_8);
        ProviderHttp.Request req = new ProviderHttp.Request(verb, path, body, headers(appCode));
        ProviderHttp.Reply rep = null;
        try {
            rep = http.once(req);
            if (rep.status == 401 || rep.status == 403) {
                login.invalidate();
                throw new IOException("登录已过期，请重新登录");
            }
            if (rep.status < 200 || rep.status >= 300) {
                String shown = path.contains("?") ? path.substring(0, path.indexOf('?')) : path;
                throw new IOException("服务返回 HTTP " + rep.status + "（" + verb + " " + shown + "）");
            }
            Envelope env = new Envelope();
            if (rep.data.length == 0) throw new IOException("服务未返回业务结果，请刷新核对。");
            Map<String, Object> root = MiniJson.object(rep.data);
            Object c = root.get("code");
            env.code = ShowerStateValidation.resultCode(c);
            Object m = root.get("message");
            env.message = m instanceof String ? ((String) m).trim() : "";
            env.data = root.get("data");
            return env;
        } catch (IllegalArgumentException e) {
            throw new IOException("服务返回格式异常");
        } finally {
            req.destroy();
            if (rep != null) rep.destroy();
        }
    }

    private long subjectId() throws IOException {
        long sid = login.subjectId();
        if (sid > 0) return sid;
        if (resolvedSid >= 0) return resolvedSid;
        // Sessions saved by 0.3.0-login did not persist the subject id; recover it once.
        // users/ is defined but never exercised in the reference project.
        // Do NOT probe captchaHasLogin here: on the real service it sends SMS codes.
        StringBuilder tried = new StringBuilder();
        for (String path : new String[]{"/api/v1/users/"}) {
            try {
                Envelope env = call("GET", path, "ZA", null);
                Map<String, Object> data = env.obj();
                if (data != null) {
                    sid = num(data.get("serviceSubjectId"), -1);
                    if (sid > 0) {
                        login.adoptSubjectId(sid);
                        return sid;
                    }
                }
                tried.append(path).append(" code=").append(env.code).append("；");
            } catch (IOException e) {
                tried.append(e.getMessage()).append("；");
            }
        }
        String keys = login.loginDataKeys();
        throw new IOException("未获取到服务主体（" + tried
                + (keys.isEmpty() ? "" : "登录返回字段=" + keys + "；")
                + "）请把此提示截图反馈");
    }

    public synchronized Record get() throws Exception {
        lastError = "";
        diagnostic = "";
        long sid = login.subjectId();
        Envelope stores;
        if (sid > 0) {
            stores = call("GET",
                    "/api/v1/shower/serviceSubject/store?serviceSubjectId=" + sid, "DA", null);
        } else {
            // Login returned no subject (value in diagnostic). Some deployments infer
            // the subject from the token when 0 is passed; try that before failing.
            try {
                stores = call("GET",
                        "/api/v1/shower/serviceSubject/store?serviceSubjectId=0", "DA", null);
            } catch (IOException e) {
                long discovered = discoverSubjectViaNearStores();
                if (discovered > 0) {
                    login.adoptSubjectId(discovered);
                    resolvedSid = discovered;
                    return get();
                }
                throw new IOException("登录未返回服务主体（serviceSubjectId="
                        + login.subjectIdRaw() + "）。" + diagnostic);
            }
            if (parsePlaces(stores.obj()).isEmpty()) {
                long discovered = discoverSubjectViaNearStores();
                if (discovered > 0) {
                    login.adoptSubjectId(discovered);
                    resolvedSid = discovered;
                    return get();
                }
                throw new IOException("登录未返回服务主体（serviceSubjectId="
                        + login.subjectIdRaw() + "）。" + diagnostic);
            }
            sid = 0;
            resolvedSid = 0;
        }
        Map<String, Object> sObj = stores.obj();
        List<Place> found = parsePlaces(sObj);
        places = found;
        if (found.isEmpty()) {
            diagnostic = "浴室列表为空：code=" + stores.code
                    + " msg=" + (stores.message.isEmpty() ? "-" : stores.message)
                    + " keys=" + (sObj == null ? "null" : String.join("/", sObj.keySet()))
                    + " sid=" + sid;
            throw new IOException(diagnostic);
        }
        String latest = sObj == null ? "" : str(sObj.get("latestStoreId"));
        Place chosen = null;
        for (Place p : found) if (p.id.equals(selectedStoreId)) chosen = p;
        if (chosen == null) for (Place p : found) if (p.id.equals(latest)) chosen = p;
        if (chosen == null) chosen = found.get(0);
        selectedStoreId = chosen.id;

        long statusSampledAt = clock.now();
        Map<String, Object> status = objOrNull(call("GET",
                "/api/v1/shower/user/status?serviceSubjectId=" + sid, "DA", null));
        Map<String, Object> codeObj = objOrNull(call("GET",
                "/api/v1/shower/showerCode?serviceSubjectId=" + sid, "DA", null));
        Map<String, Object> realtime = null;
        try {
            realtime = objOrNull(call("GET",
                    "/api/v1/shower/store/realtime?storeId=" + chosen.id, "DA", null));
        } catch (IOException ignored) { /* availability is optional */ }
        int balanceFen = -1;
        try {
            Map<String, Object> bal = objOrNull(call("GET",
                    "/api/v1/bill/user/balance?serviceSubjectId=" + sid, "BA", null));
            balanceFen = ShowerStateValidation.balance(bal);
        } catch (IOException ignored) { /* balance is optional */ }
        if (balanceFen < 0) balanceFen = ShowerStateValidation.balance(status);

        ShowerStateValidation.Status state = ShowerStateValidation.status(status, statusSampledAt);
        boolean active = state.active;
        long expires = state.expiresAtMillis;
        String code = ShowerStateValidation.code(codeObj);

        int free = realtime != null ? (int) num(realtime.get("free"), chosen.free) : chosen.free;
        int total = chosen.total;
        if (realtime != null) {
            long busy = num(realtime.get("busy"), 0);
            long fault = num(realtime.get("fault"), 0);
            if (total < 0 && free >= 0) total = (int) (free + busy + fault);
        }
        if (total >= 0 && free > total) free = total;
        return new Record(chosen.id, "U净浴室", chosen.name, code, active, expires,
                free, total, balanceFen);
    }

    public synchronized Receipt activate(String roomId, String code, int hours, String ticket)
            throws Exception {
        long sid = subjectId();
        String body = "{\"serviceSubjectId\":" + MiniJson.quote(String.valueOf(sid))
                + ",\"storeId\":" + MiniJson.quote(roomId)
                + ",\"code\":" + MiniJson.quote(code)
                + ",\"activateTime\":" + (hours * 60) // minutes, per official bundle: 60*validTimeHours
                + ",\"force\":1}";
        Envelope env = call("POST", "/api/v1/shower/showerCode/activate", "DA", body);
        if (env.code == 0 || env.code == 2030223) return Receipt.accepted();
        lastError = "激活失败（" + env.code + "）" + (env.message.isEmpty() ? "" : "：" + env.message);
        return Receipt.rejected();
    }

    public synchronized Receipt cancel(String roomId, String code) throws Exception {
        long sid = subjectId();
        String body = "{\"serviceSubjectId\":" + MiniJson.quote(String.valueOf(sid))
                + ",\"storeId\":" + MiniJson.quote(roomId)
                + ",\"code\":" + MiniJson.quote(code) + "}";
        Envelope env = call("POST", "/api/v1/shower/showerCode/cancel", "DA", body);
        if (env.code == 0) return Receipt.accepted();
        lastError = "取消失败（" + env.code + "）" + (env.message.isEmpty() ? "" : "：" + env.message);
        return Receipt.rejected();
    }

    /** Set or update the 6-digit prefix; the server completes it to 8 digits. */
    public synchronized boolean setCode(String code6, boolean hasExisting) throws IOException {
        if (code6 == null || !code6.matches("[0-9]{6}")) {
            lastError = "用水码必须是 6 位数字";
            return false;
        }
        long sid = subjectId();
        String body = "{\"serviceSubjectId\":" + sid + ",\"code\":" + MiniJson.quote(code6) + "}";
        Envelope env = call("POST",
                "/api/v1/shower/showerCode/" + (hasExisting ? "update" : "create"), "DA", body);
        if (env.code == 0) return true;
        lastError = env.message.isEmpty() ? "设置用水码失败（" + env.code + "）" : env.message;
        return false;
    }

    /**
     * Subject discovery via nearby stores (reference: stores/near, mode=DA for shower).
     * Yangling campus coordinates; returns a subject id found in the response, else -1
     * and leaves a human-readable diagnostic. Read-only.
     */
    private long discoverSubjectViaNearStores() {
        StringBuilder out = new StringBuilder("附近浴室探测：");
        for (String mode : new String[]{"DA", "BA"}) {
            try {
                Envelope env = call("GET",
                        "/api/v1/stores/near?lat=34.257&lont=108.065&page=1&size=20&scope=10000&mode=" + mode,
                        mode, null);
                out.append(mode).append(" code=").append(env.code).append(" ");
                long sid = findSubjectId(env.data, out, 0);
                if (sid > 0) {
                    diagnostic = out.toString();
                    return sid;
                }
            } catch (IOException e) {
                out.append(mode).append(" ").append(e.getMessage()).append("；");
            }
        }
        diagnostic = out.toString();
        return -1;
    }

    private long findSubjectId(Object node, StringBuilder out, int depth) {
        if (depth > 6 || node == null) return -1;
        if (node instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) node;
            Object name = m.get("name");
            Object subject = m.get("serviceSubject");
            if (subject instanceof Map) {
                Map<?, ?> sm = (Map<?, ?>) subject;
                long sid = num(sm.get("id"), num(sm.get("serviceSubjectId"), -1));
                out.append("[").append(name).append("/").append(sm.get("name"))
                        .append(" sid=").append(sid).append("]");
                if (sid > 0) return sid;
            }
            long direct = num(m.get("serviceSubjectId"), -1);
            if (direct > 0 && name != null) {
                out.append("[").append(name).append(" sid=").append(direct).append("]");
                return direct;
            }
            for (Object v : m.values()) {
                long r = findSubjectId(v, out, depth + 1);
                if (r > 0) return r;
            }
        } else if (node instanceof List) {
            for (Object v : (List<?>) node) {
                long r = findSubjectId(v, out, depth + 1);
                if (r > 0) return r;
            }
        }
        return -1;
    }

    private static Map<String, Object> objOrNull(Envelope env) {
        return env.code == 0 ? env.obj() : null;
    }

    private static List<Place> parsePlaces(Map<String, Object> sObj) {
        List<Place> out = new ArrayList<>();
        if (sObj == null) return out;
        Object arr = null;
        for (String key : new String[]{"stores", "storeList", "list", "data"}) {
            Object v = sObj.get(key);
            if (v instanceof List && !((List<?>) v).isEmpty()) { arr = v; break; }
        }
        if (!(arr instanceof List)) return out;
        for (Object raw : (List<?>) arr) {
            if (!(raw instanceof Map)) continue;
            Map<?, ?> o = (Map<?, ?>) raw;
            String id = str(o.get("id"));
            if (id.isEmpty()) id = str(o.get("storeId"));
            if (id.isEmpty() && o.get("id") instanceof Number) id = Long.toString(((Number) o.get("id")).longValue());
            if (id.isEmpty() && o.get("storeId") instanceof Number) id = Long.toString(((Number) o.get("storeId")).longValue());
            if (id.isEmpty()) continue;
            String name = str(o.get("name"));
            if (name.isEmpty()) name = str(o.get("storeName"));
            if (name.isEmpty()) name = "浴室";
            int free = (int) num(o.get("free"), num(o.get("idle"), -1));
            int total = (int) num(o.get("total"), num(o.get("num"), -1));
            if (total <= 0) {
                long sum = (long) free + num(o.get("busy"), 0) + num(o.get("fault"), 0);
                total = free >= 0 ? (int) sum : -1;
            }
            out.add(new Place(id, name, free, total));
        }
        return out;
    }

    private static String str(Object o) {
        return o instanceof String ? ((String) o).trim() : "";
    }

    private static long num(Object o, long fallback) {
        if (o instanceof Number) return ((Number) o).longValue();
        if (o instanceof String) {
            try { return Long.parseLong(((String) o).trim()); }
            catch (NumberFormatException e) { return fallback; }
        }
        return fallback;
    }
}
