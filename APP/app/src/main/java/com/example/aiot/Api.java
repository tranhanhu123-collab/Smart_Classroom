package com.example.aiot;

import android.content.Context;

import org.json.JSONObject;

import java.io.IOException;

import okhttp3.*;

public class Api {
    private static final OkHttpClient client = new OkHttpClient();
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    public interface CB {
        void ok(JSONObject j);
        void err(String e);
    }

    // --- helper: add Authorization header if token exists ---
    private static Request.Builder auth(Context c, Request.Builder b) {
        String token = AppPrefs.getToken(c);
        if (token != null && !token.isEmpty()) {
            b.addHeader("Authorization", "Bearer " + token);
        }
        return b;
    }

    // ---------------- AUTH ----------------
    // POST /auth/login  body: {username, password}
    public static void login(Context c, String username, String password, CB cb) {
        String url = AppPrefs.baseUrl(c) + "/auth/login";

        JSONObject p = new JSONObject();
        try {
            p.put("username", username);
            p.put("password", password);
        } catch (Exception ignored) {}

        RequestBody body = RequestBody.create(p.toString(), JSON);

        Request req = new Request.Builder()
                .url(url)
                .post(body)
                .build();

        client.newCall(req).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                cb.err(e.getMessage());
            }

            @Override public void onResponse(Call call, Response res) throws IOException {
                String s = res.body() != null ? res.body().string() : "";
                if (!res.isSuccessful()) {
                    cb.err("HTTP " + res.code() + " " + s);
                    return;
                }
                try {
                    cb.ok(s.isEmpty() ? new JSONObject() : new JSONObject(s));
                } catch (Exception ex) {
                    cb.err("Bad JSON");
                }
            }
        });
    }

    // GET /auth/me (needs Authorization)
    public static void me(Context c, CB cb) {
        String url = AppPrefs.baseUrl(c) + "/auth/me";

        Request req = auth(c, new Request.Builder())
                .url(url)
                .get()
                .build();

        client.newCall(req).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) { cb.err(e.getMessage()); }

            @Override public void onResponse(Call call, Response res) throws IOException {
                String s = res.body() != null ? res.body().string() : "";
                if (!res.isSuccessful()) {
                    cb.err("HTTP " + res.code() + " " + s);
                    return;
                }
                try {
                    cb.ok(s.isEmpty() ? new JSONObject() : new JSONObject(s));
                } catch (Exception ex) {
                    cb.err("Bad JSON");
                }
            }
        });
    }

    // ---------------- EXISTING APIs (now attach token if exists) ----------------
    public static void getStatus(Context c, CB cb) {
        Request req = auth(c, new Request.Builder())
                .url(AppPrefs.baseUrl(c) + "/api/status")
                .get()
                .build();

        client.newCall(req).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                cb.err(e.getMessage());
            }

            @Override public void onResponse(Call call, Response res) throws IOException {
                if (!res.isSuccessful()) {
                    cb.err("HTTP " + res.code());
                    return;
                }
                try {
                    cb.ok(new JSONObject(res.body().string()));
                } catch (Exception ex) {
                    cb.err("Bad JSON");
                }
            }
        });
    }

    public static void postDevice(Context c, String dev,
                                  boolean power, int level, boolean auto,
                                  int luxOn, int tempOn, CB cb) {

        String url = AppPrefs.baseUrl(c) + "/api/device/" + dev;

        JSONObject p = new JSONObject();
        try {
            p.put("power", power);
            p.put("level", Math.max(0, Math.min(100, level)));
            p.put("auto", auto);
            p.put("lux_on", luxOn);
            p.put("temp_on", tempOn);
        } catch (Exception ignored) {}

        RequestBody body = RequestBody.create(p.toString(), JSON);

        Request req = auth(c, new Request.Builder())
                .url(url)
                .post(body)
                .build();

        client.newCall(req).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                cb.err(e.getMessage());
            }

            @Override public void onResponse(Call call, Response res) throws IOException {
                if (!res.isSuccessful()) {
                    cb.err("HTTP " + res.code());
                    return;
                }
                cb.ok(new JSONObject());
            }
        });
    }

    public static void getLogs(Context c, CB cb) {
        Request req = auth(c, new Request.Builder())
                .url(AppPrefs.baseUrl(c) + "/api/logs")
                .get()
                .build();

        client.newCall(req).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException e) {
                cb.err(e.getMessage());
            }

            @Override public void onResponse(Call call, Response res) throws IOException {
                if (!res.isSuccessful()) {
                    cb.err("HTTP " + res.code());
                    return;
                }
                try {
                    cb.ok(new JSONObject(res.body().string()));
                } catch (Exception ex) {
                    cb.err("Bad JSON");
                }
            }
        });
    }
}
