package com.navree.openmuse.core;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * JSON helpers that hide Android's checked JSONException, so the core
 * compiles the same against Android's org.json and the desktop one.
 */
public final class J {
    private J() {}

    public static JSONObject o(Object... kv) {
        JSONObject o = new JSONObject();
        for (int i = 0; i + 1 < kv.length; i += 2) put(o, (String) kv[i], kv[i + 1]);
        return o;
    }

    public static JSONObject put(JSONObject o, String k, Object v) {
        try { o.put(k, v == null ? JSONObject.NULL : v); } catch (Exception e) { throw new IllegalArgumentException(e); }
        return o;
    }

    public static JSONObject parse(String s) {
        try { return new JSONObject(s); } catch (Exception e) { return null; }
    }

    public static JSONArray parseArray(String s) {
        try { return new JSONArray(s); } catch (Exception e) { return null; }
    }

    public static JSONObject obj(JSONArray a, int i) {
        Object x = a.opt(i);
        return x instanceof JSONObject ? (JSONObject) x : new JSONObject();
    }

    public static Object get(JSONObject o, String k) { return o.opt(k); }

    public static JSONObject copy(JSONObject o) {
        JSONObject c = parse(o.toString());
        return c == null ? new JSONObject() : c;
    }

    public static String pretty(JSONObject o) {
        try { return o.toString(1); } catch (Exception e) { return o.toString(); }
    }

    public static JSONArray arr(Object... v) {
        JSONArray a = new JSONArray();
        for (Object x : v) a.put(x);
        return a;
    }
}
