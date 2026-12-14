package com.chimi.menu;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small JSON reader used by the live chat code (YouTube replies, TikTok helper lines).
 * Objects become Map, arrays become List, numbers become Double. Bad input gives null instead of an exception.
 */
final class MiniJson {
    private final String s;
    private int i;

    private MiniJson(String s, int start) {
        this.s = s;
        this.i = start;
    }

    static Object parse(String text) {
        return text == null ? null : parseAt(text, 0);
    }

    /** Reads the first JSON value that starts at or after index start; anything after it is ignored. */
    static Object parseAt(String text, int start) {
        try {
            MiniJson p = new MiniJson(text, start);
            p.ws();
            return p.value(0);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Walks a path of String keys (objects) and Integer indexes (arrays); null if any step is missing. */
    static Object at(Object o, Object... path) {
        for (Object key : path) {
            if (o == null) return null;
            if (key instanceof String k && o instanceof Map<?, ?> m) o = m.get(k);
            else if (key instanceof Integer n && o instanceof List<?> l) o = n >= 0 && n < l.size() ? l.get(n) : null;
            else return null;
        }
        return o;
    }

    static String str(Object o) {
        return o instanceof String x ? x : null;
    }

    static List<?> list(Object o) {
        return o instanceof List<?> l ? l : List.of();
    }

    static long num(Object o, long dflt) {
        if (o instanceof Double d) return d.longValue();
        if (o instanceof String x) {
            try { return Long.parseLong(x.trim()); } catch (NumberFormatException e) { return dflt; }
        }
        return dflt;
    }

    /** JSON string literal (with quotes) for text we put into a request body. */
    static String quote(String t) {
        StringBuilder b = new StringBuilder("\"");
        for (int k = 0; k < t.length(); k++) {
            char c = t.charAt(k);
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> {
                    if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
                    else b.append(c);
                }
            }
        }
        return b.append('"').toString();
    }

    // ---------- parser ----------
    private void ws() {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
    }

    private Object value(int depth) {
        if (depth > 200) throw new IllegalStateException("too deep");
        if (i >= s.length()) throw new IllegalStateException("end");
        char c = s.charAt(i);
        switch (c) {
            case '{': {
                i++;
                Map<String, Object> m = new LinkedHashMap<>();
                ws();
                if (peek() == '}') { i++; return m; }
                while (true) {
                    ws();
                    if (peek() != '"') throw new IllegalStateException("key");
                    String k = string();
                    ws();
                    expect(':');
                    ws();
                    m.put(k, value(depth + 1));
                    ws();
                    char n = next();
                    if (n == '}') return m;
                    if (n != ',') throw new IllegalStateException("object");
                }
            }
            case '[': {
                i++;
                List<Object> l = new ArrayList<>();
                ws();
                if (peek() == ']') { i++; return l; }
                while (true) {
                    ws();
                    l.add(value(depth + 1));
                    ws();
                    char n = next();
                    if (n == ']') return l;
                    if (n != ',') throw new IllegalStateException("array");
                }
            }
            case '"':
                return string();
            case 't':
                lit("true");
                return Boolean.TRUE;
            case 'f':
                lit("false");
                return Boolean.FALSE;
            case 'n':
                lit("null");
                return null;
            default:
                return number();
        }
    }

    private char peek() {
        if (i >= s.length()) throw new IllegalStateException("end");
        return s.charAt(i);
    }

    private char next() {
        char c = peek();
        i++;
        return c;
    }

    private void expect(char c) {
        if (next() != c) throw new IllegalStateException("expected " + c);
    }

    private void lit(String word) {
        if (!s.startsWith(word, i)) throw new IllegalStateException("literal");
        i += word.length();
    }

    private Double number() {
        int st = i;
        while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
        if (st == i) throw new IllegalStateException("value");
        return Double.parseDouble(s.substring(st, i));
    }

    private String string() {
        expect('"');
        StringBuilder b = new StringBuilder();
        while (true) {
            char c = next();
            if (c == '"') return b.toString();
            if (c != '\\') { b.append(c); continue; }
            char e = next();
            switch (e) {
                case 'n' -> b.append('\n');
                case 't' -> b.append('\t');
                case 'r' -> b.append('\r');
                case 'b' -> b.append('\b');
                case 'f' -> b.append('\f');
                case 'u' -> {
                    if (i + 4 > s.length()) throw new IllegalStateException("unicode");
                    b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                    i += 4;
                }
                default -> b.append(e); // \" \\ \/
            }
        }
    }
}
