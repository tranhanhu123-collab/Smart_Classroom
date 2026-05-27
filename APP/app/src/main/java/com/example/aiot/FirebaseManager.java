package com.example.aiot;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Task;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.Query;
import com.google.firebase.database.ValueEventListener;

import java.util.HashMap;
import java.util.Map;

public class FirebaseManager {

    public static final String ROOT = "smart_classroom";

    private static final int FAN_MIN_PWM = 80;
    private static final int PWM_MAX = 255;

    private final DatabaseReference root;

    public FirebaseManager() {
        root = FirebaseDatabase.getInstance().getReference(ROOT);
    }

    public DatabaseReference root() {
        return root;
    }

    public DatabaseReference aiRef() {
        return root.child("ai");
    }

    public DatabaseReference controlRef() {
        return root.child("control");
    }

    public DatabaseReference outputRef() {
        return root.child("output");
    }

    public DatabaseReference sensorRef() {
        return root.child("sensor");
    }

    public DatabaseReference logsRef() {
        return root.child("logs");
    }

    public Query logsQuery(int limit) {
        return logsRef().limitToLast(limit);
    }

    public void removeListener(@Nullable DatabaseReference ref, @Nullable ValueEventListener listener) {
        if (ref != null && listener != null) {
            ref.removeEventListener(listener);
        }
    }

    public int clampPercent(int value) {
        return Math.max(0, Math.min(100, value));
    }

    public int clampPwm(int value) {
        return Math.max(0, Math.min(PWM_MAX, value));
    }

    public int percentToLightPwm(int percent) {
        int p = clampPercent(percent);
        return (int) Math.round(p * PWM_MAX / 100.0);
    }

    public int percentToFanPwm(int percent) {
        int p = clampPercent(percent);
        if (p <= 0) return 0;
        return FAN_MIN_PWM + (int) Math.round(p * (PWM_MAX - FAN_MIN_PWM) / 100.0);
    }

    public int lightPwmToPercent(int pwm) {
        int p = clampPwm(pwm);
        return (int) Math.round(p * 100.0 / PWM_MAX);
    }

    public int fanPwmToPercent(int pwm) {
        int p = clampPwm(pwm);
        if (p < FAN_MIN_PWM) return 0;
        return clampPercent((int) Math.round((p - FAN_MIN_PWM) * 100.0 / (PWM_MAX - FAN_MIN_PWM)));
    }

    // Giữ lại để tương thích nếu file khác còn gọi
    public int percentToPwm(int percent) {
        return percentToLightPwm(percent);
    }

    // Giữ lại để tương thích nếu file khác còn gọi
    public int pwmToPercent(int pwm) {
        return lightPwmToPercent(pwm);
    }

    public Task<Void> writeMode(@NonNull String mode) {
        return controlRef().child("mode").setValue(mode);
    }

    public Task<Void> writeManualFanPercent(int percent) {
        int pwm = percentToFanPwm(percent);
        return controlRef().child("fan_pwm_manual").setValue(pwm);
    }

    public Task<Void> writeManualLightPercent(int percent) {
        int pwm = percentToLightPwm(percent);
        return controlRef().child("light_pwm_manual").setValue(pwm);
    }

    public Task<Void> writeManualBothPercent(int fanPercent, int lightPercent) {
        Map<String, Object> map = new HashMap<>();
        map.put("mode", "manual");
        map.put("fan_pwm_manual", percentToFanPwm(fanPercent));
        map.put("light_pwm_manual", percentToLightPwm(lightPercent));
        return controlRef().updateChildren(map);
    }

    public Task<Void> writeTestPing() {
        return root.child("app_test").setValue(System.currentTimeMillis());
    }

    public Task<Void> addLog(@NonNull String message) {
        Map<String, Object> map = new HashMap<>();
        map.put("time", System.currentTimeMillis());
        map.put("message", message);
        return logsRef().push().setValue(map);
    }

    public static int readInt(DataSnapshot snapshot, String... keys) {
        for (String key : keys) {
            Object value = snapshot.child(key).getValue();
            if (value instanceof Number) return ((Number) value).intValue();
            if (value instanceof String) {
                try {
                    return Integer.parseInt((String) value);
                } catch (Exception ignored) {
                }
            }
        }
        return 0;
    }

    public static long readLong(DataSnapshot snapshot, String... keys) {
        for (String key : keys) {
            Object value = snapshot.child(key).getValue();
            if (value instanceof Number) return ((Number) value).longValue();
            if (value instanceof String) {
                try {
                    return Long.parseLong((String) value);
                } catch (Exception ignored) {
                }
            }
        }
        return 0L;
    }

    public static double readDouble(DataSnapshot snapshot, String... keys) {
        for (String key : keys) {
            Object value = snapshot.child(key).getValue();
            if (value instanceof Number) return ((Number) value).doubleValue();
            if (value instanceof String) {
                try {
                    return Double.parseDouble((String) value);
                } catch (Exception ignored) {
                }
            }
        }
        return 0.0;
    }

    @NonNull
    public static String readString(DataSnapshot snapshot, String... keys) {
        for (String key : keys) {
            Object value = snapshot.child(key).getValue();
            if (value != null) return String.valueOf(value);
        }
        return "";
    }
}