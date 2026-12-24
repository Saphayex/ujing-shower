package com.dot.ujingshower.backend;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Minimal JSON reader/writer for provider envelopes. Pure Java, host-testable, no logging. */
final class MiniJson {
    private final String s;
    private int i;

    private MiniJson(String s) { this.s = s; }

    static Object parse(byte[] data) {
        if (data == null || data.length == 0 || data.length > ProviderHttp.MAX) throw bad();
        String text = new String(data, java.nio.charset.StandardCharsets.UTF_8);
        MiniJson p = new MiniJson(text);
        Object v = p.value(0);
        p.ws();
        if (p.i != text.length()) throw bad();
        return v;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> object(byte[] data) {
        Object v = parse(data);
        if (!(v instanceof Map)) throw bad();
        return (Map<String, Object>) v;
    }

    static String quote(String v) {
        StringBuilder b = new StringBuilder("\"");
        for (int k = 0; k < v.length(); k++) {
            char c = v.charAt(k);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 32) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.append('"').toString();
    }

    private static IllegalArgumentException bad() {
        return new IllegalArgumentException("Invalid JSON");
    }

    private void ws() {
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') i++;
            else break;
        }
    }

    private char peek() {
        ws();
        if (i >= s.length()) throw bad();
        return s.charAt(i);
    }

    private void expect(char c) {
        if (peek() != c) throw bad();
        i++;
    }

    private Object value(int depth) {
        if (depth > 32) throw bad();
        char c = peek();
        switch (c) {
            case '{': return objectValue(depth);
            case '[': return arrayValue(depth);
            case '"': return stringValue();
            case 't': literal("true"); return Boolean.TRUE;
            case 'f': literal("false"); return Boolean.FALSE;
            case 'n': literal("null"); return null;
            default: return numberValue();
        }
    }

    private void literal(String lit) {
        if (!s.startsWith(lit, i)) throw bad();
        i += lit.length();
    }

    private Map<String, Object> objectValue(int depth) {
        expect('{');
        Map<String, Object> out = new LinkedHashMap<>();
        if (peek() == '}') { i++; return out; }
        while (true) {
            String key = stringValue();
            expect(':');
            out.put(key, value(depth + 1));
            char c = peek();
            i++;
            if (c == '}') return out;
            if (c != ',') throw bad();
        }
    }

    private List<Object> arrayValue(int depth) {
        expect('[');
        List<Object> out = new ArrayList<>();
        if (peek() == ']') { i++; return out; }
        while (true) {
            out.add(value(depth + 1));
            char c = peek();
            i++;
            if (c == ']') return out;
            if (c != ',') throw bad();
        }
    }

    private String stringValue() {
        expect('"');
        StringBuilder b = new StringBuilder();
        while (i < s.length()) {
            char c = s.charAt(i++);
            if (c == '"') return b.toString();
            if (c == '\\') {
                if (i >= s.length()) throw bad();
                char e = s.charAt(i++);
                switch (e) {
                    case '"': b.append('"'); break;
                    case '\\': b.append('\\'); break;
                    case '/': b.append('/'); break;
                    case 'b': b.append('\b'); break;
                    case 'f': b.append('\f'); break;
                    case 'n': b.append('\n'); break;
                    case 'r': b.append('\r'); break;
                    case 't': b.append('\t'); break;
                    case 'u':
                        if (i + 4 > s.length()) throw bad();
                        int cp;
                        try { cp = Integer.parseInt(s.substring(i, i + 4), 16); }
                        catch (NumberFormatException ex) { throw bad(); }
                        i += 4;
                        // Combine surrogate pairs when present.
                        if (Character.isHighSurrogate((char) cp)
                                && i + 6 <= s.length() && s.charAt(i) == '\\' && s.charAt(i + 1) == 'u') {
                            int lo;
                            try { lo = Integer.parseInt(s.substring(i + 2, i + 6), 16); }
                            catch (NumberFormatException ex) { throw bad(); }
                            if (Character.isLowSurrogate((char) lo)) {
                                b.appendCodePoint(Character.toCodePoint((char) cp, (char) lo));
                                i += 6;
                                break;
                            }
                        }
                        b.append((char) cp);
                        break;
                    default: throw bad();
                }
            } else {
                if (c < 32) throw bad();
                b.append(c);
            }
        }
        throw bad();
    }

    private Number numberValue() {
        int start = i;
        if (i < s.length() && s.charAt(i) == '-') i++;
        boolean dot = false, exp = false;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') { i++; continue; }
            if (c == '.' && !dot && !exp) { dot = true; i++; continue; }
            if ((c == 'e' || c == 'E') && !exp) {
                exp = true; i++;
                if (i < s.length() && (s.charAt(i) == '+' || s.charAt(i) == '-')) i++;
                continue;
            }
            break;
        }
        if (start == i) throw bad();
        String t = s.substring(start, i);
        try {
            return (dot || exp) ? (Number) Double.valueOf(t) : (Number) Long.valueOf(t);
        } catch (NumberFormatException e) {
            throw bad();
        }
    }
}
