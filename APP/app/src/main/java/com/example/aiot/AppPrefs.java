package com.example.aiot;

import android.content.Context;
import android.content.SharedPreferences;

public class AppPrefs {
    private static final String SP = "aiot_prefs";
    private static final String K_IP = "ip";
    private static final String K_PORT = "port";
    private static final String K_LUX_ON = "lux_on";
    private static final String K_TEMP_ON = "temp_on";

    // --- AUTH ---
    private static final String K_TOKEN = "token";
    private static final String K_USER_NAME = "user_name";
    private static final String K_USER_EMAIL = "user_email";
    private static final String K_USER_ROLE = "user_role";

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(SP, Context.MODE_PRIVATE);
    }

    public static String getIp(Context c) {
        return sp(c).getString(K_IP, "192.168.1.10");
    }

    public static int getPort(Context c) {
        return sp(c).getInt(K_PORT, 8080);
    }

    public static void setServer(Context c, String ip, int port) {
        SharedPreferences.Editor e = sp(c).edit();
        e.putString(K_IP, ip);
        e.putInt(K_PORT, port);
        e.apply();
    }

    public static int getLuxOn(Context c) {
        return sp(c).getInt(K_LUX_ON, 200);
    }

    public static int getTempOn(Context c) {
        return sp(c).getInt(K_TEMP_ON, 30);
    }

    public static void setThresholds(Context c, int luxOn, int tempOn) {
        SharedPreferences.Editor e = sp(c).edit();
        e.putInt(K_LUX_ON, luxOn);
        e.putInt(K_TEMP_ON, tempOn);
        e.apply();
    }
    public static int getMqttPort(Context c) {
        return 1883;
    }

    public static String mqttUri(Context c) {
        // dùng IP tĩnh của Pi (bạn đã set)
        return "tcp://" + getIp(c) + ":" + getMqttPort(c);
    }

    public static String topicTelemetry() { return "aiot/classroom/telemetry"; }
    public static String topicDeviceState() { return "aiot/classroom/device/state"; }
    public static String topicCmd() { return "aiot/classroom/cmd"; }

    public static String baseUrl(Context c) {
        return "http://" + getIp(c) + ":" + getPort(c);
    }

    // -------- AUTH helpers --------
    public static void setToken(Context c, String token) {
        sp(c).edit().putString(K_TOKEN, token).apply();
    }

    public static String getToken(Context c) {
        return sp(c).getString(K_TOKEN, "");
    }

    public static boolean hasToken(Context c) {
        String t = getToken(c);
        return t != null && !t.isEmpty();
    }

    public static void clearAuth(Context c) {
        sp(c).edit()
                .remove(K_TOKEN)
                .remove(K_USER_NAME)
                .remove(K_USER_EMAIL)
                .remove(K_USER_ROLE)
                .apply();
    }

    public static void setUser(Context c, String name, String email, String role) {
        sp(c).edit()
                .putString(K_USER_NAME, name)
                .putString(K_USER_EMAIL, email)
                .putString(K_USER_ROLE, role)
                .apply();
    }

    public static String getUserName(Context c) {
        return sp(c).getString(K_USER_NAME, "User");
    }

    public static String getUserEmail(Context c) {
        return sp(c).getString(K_USER_EMAIL, "");
    }

    public static String getUserRole(Context c) {
        return sp(c).getString(K_USER_ROLE, "Room manager");
    }
}
