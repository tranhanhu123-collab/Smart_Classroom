package com.example.aiot;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.RecognizerIntent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.example.aiot.databinding.FragmentVoiceBinding;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.ValueEventListener;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class VoiceFragment extends Fragment {

    private static final int REQ_AUDIO = 1001;
    private static final int DEFAULT_LIGHT_ON = 70;
    private static final int DEFAULT_FAN_ON = 60;
    private static final int STEP_PERCENT = 10;

    private FragmentVoiceBinding b;
    private FirebaseManager firebase;

    private String currentMode = "manual";
    private int currentFanPercent = 0;
    private int currentLightPercent = 0;

    private ValueEventListener controlListener;

    private final ActivityResultLauncher<Intent> voiceLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) return;

                ArrayList<String> matches = result.getData()
                        .getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);

                if (matches == null || matches.isEmpty()) return;

                String originalText = matches.get(0);
                String normalizedText = normalizeText(originalText);

                if (b == null) return;

                b.tvRecognized.setText("You said: " + originalText);
                handleCommand(originalText, normalizedText);
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        b = FragmentVoiceBinding.inflate(inflater, container, false);
        firebase = new FirebaseManager();

        b.btnMic.setOnClickListener(v -> startVoice());
        return b.getRoot();
    }

    @Override
    public void onStart() {
        super.onStart();
        observeControlState();
    }

    @Override
    public void onStop() {
        super.onStop();
        if (controlListener != null) {
            firebase.controlRef().removeEventListener(controlListener);
        }
    }

    private void startVoice() {
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {

            ActivityCompat.requestPermissions(
                    requireActivity(),
                    new String[]{Manifest.permission.RECORD_AUDIO},
                    REQ_AUDIO
            );
            return;
        }

        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN");
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Nói lệnh điều khiển...");
        voiceLauncher.launch(i);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == REQ_AUDIO) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startVoice();
            } else {
                Toast.makeText(requireContext(),
                        "Cần quyền microphone để dùng Voice",
                        Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void observeControlState() {
        controlListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                String mode = snapshot.child("mode").getValue(String.class);
                Long fan = snapshot.child("fan_pwm_manual").getValue(Long.class);
                Long light = snapshot.child("light_pwm_manual").getValue(Long.class);

                if (mode != null) currentMode = mode;
                if (fan != null) currentFanPercent = firebase.fanPwmToPercent(fan.intValue());
                if (light != null) currentLightPercent = firebase.lightPwmToPercent(light.intValue());
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
            }
        };

        firebase.controlRef().addValueEventListener(controlListener);
    }

    private void handleCommand(String originalText, String text) {

        if (isAutoCommand(text)) {
            writeModeOnly("auto", "Chuyển sang chế độ Auto");
            return;
        }

        if (isManualCommand(text)) {
            writeModeOnly("manual", "Chuyển sang chế độ Manual");
            return;
        }

        if (isTurnOffAllCommand(text)) {
            writeManualBoth(0, 0, "Tắt toàn bộ thiết bị");
            return;
        }

        if (isTurnOnAllCommand(text)) {
            int fan = currentFanPercent > 0 ? currentFanPercent : DEFAULT_FAN_ON;
            int light = currentLightPercent > 0 ? currentLightPercent : DEFAULT_LIGHT_ON;
            writeManualBoth(fan, light, "Bật quạt và đèn");
            return;
        }

        if (containsAny(text, "quat")) {

            if (isTurnOffCommand(text)) {
                writeManualFan(0, "Tắt quạt");
                return;
            }

            if (containsAny(text, "muc thap", "thap", "nhe")) {
                writeManualFan(30, "Bật quạt mức thấp");
                return;
            }

            if (containsAny(text, "muc vua", "vua")) {
                writeManualFan(60, "Bật quạt mức vừa");
                return;
            }

            if (containsAny(text, "muc cao", "cao", "manh")) {
                writeManualFan(90, "Bật quạt mức cao");
                return;
            }

            int explicitPercent = extractPercent(text);
            if (explicitPercent >= 0) {
                writeManualFan(explicitPercent, "Chỉnh quạt " + explicitPercent + "%");
                return;
            }

            if (isIncreaseCommand(text)) {
                int delta = extractDeltaOrDefault(text, STEP_PERCENT);
                int newValue = clampPercent(currentFanPercent + delta);
                writeManualFan(newValue, "Tăng quạt lên " + newValue + "%");
                return;
            }

            if (isDecreaseCommand(text)) {
                int delta = extractDeltaOrDefault(text, STEP_PERCENT);
                int newValue = clampPercent(currentFanPercent - delta);
                writeManualFan(newValue, "Giảm quạt xuống " + newValue + "%");
                return;
            }

            if (isTurnOnCommand(text)) {
                writeManualFan(DEFAULT_FAN_ON, "Bật quạt " + DEFAULT_FAN_ON + "%");
                return;
            }
        }

        if (containsAny(text, "den")) {

            if (isTurnOffCommand(text)) {
                writeManualLight(0, "Tắt đèn");
                return;
            }

            if (containsAny(text, "muc thap", "thap", "toi bot", "nhe")) {
                writeManualLight(30, "Bật đèn mức thấp");
                return;
            }

            if (containsAny(text, "muc vua", "vua")) {
                writeManualLight(60, "Bật đèn mức vừa");
                return;
            }

            if (containsAny(text, "muc cao", "cao", "sang manh")) {
                writeManualLight(90, "Bật đèn mức cao");
                return;
            }

            int explicitPercent = extractPercent(text);
            if (explicitPercent >= 0) {
                writeManualLight(explicitPercent, "Chỉnh đèn " + explicitPercent + "%");
                return;
            }

            if (isIncreaseCommand(text) || containsAny(text, "sang hon")) {
                int delta = extractDeltaOrDefault(text, STEP_PERCENT);
                int newValue = clampPercent(currentLightPercent + delta);
                writeManualLight(newValue, "Tăng đèn lên " + newValue + "%");
                return;
            }

            if (isDecreaseCommand(text) || containsAny(text, "toi xuong", "toi bot")) {
                int delta = extractDeltaOrDefault(text, STEP_PERCENT);
                int newValue = clampPercent(currentLightPercent - delta);
                writeManualLight(newValue, "Giảm đèn xuống " + newValue + "%");
                return;
            }

            if (isTurnOnCommand(text) || containsAny(text, "sang len")) {
                writeManualLight(DEFAULT_LIGHT_ON, "Bật đèn " + DEFAULT_LIGHT_ON + "%");
                return;
            }
        }

        if (containsAny(text, "bat quat va den", "bat den va quat", "mo quat va den", "mo den va quat")) {
            int fan = currentFanPercent > 0 ? currentFanPercent : DEFAULT_FAN_ON;
            int light = currentLightPercent > 0 ? currentLightPercent : DEFAULT_LIGHT_ON;
            writeManualBoth(fan, light, "Bật quạt và đèn");
            return;
        }

        if (containsAny(text, "tat quat va den", "tat den va quat", "tat ca den quat")) {
            writeManualBoth(0, 0, "Tắt quạt và đèn");
            return;
        }

        if (b != null) {
            b.tvAction.setText("Action: Không hiểu lệnh \"" + originalText + "\"");
        }
    }

    private void writeModeOnly(String mode, String msg) {
        if (b != null) b.tvAction.setText("Action: " + msg + " ...");

        firebase.writeMode(mode)
                .addOnSuccessListener(unused -> {
                    currentMode = mode;
                    if (b != null) b.tvAction.setText("Action: " + msg + " ✅");
                })
                .addOnFailureListener(e -> {
                    if (b != null) b.tvAction.setText("Action: Lỗi (" + e + ")");
                });
    }

    private void writeManualFan(int percent, String msg) {
        final int safePercent = clampPercent(percent);

        if (b != null) b.tvAction.setText("Action: " + msg + " ...");

        firebase.writeMode("manual")
                .continueWithTask(task -> firebase.writeManualFanPercent(safePercent))
                .addOnSuccessListener(unused -> {
                    currentMode = "manual";
                    currentFanPercent = safePercent;
                    if (b != null) b.tvAction.setText("Action: " + msg + " ✅");
                })
                .addOnFailureListener(e -> {
                    if (b != null) b.tvAction.setText("Action: Lỗi (" + e + ")");
                });
    }

    private void writeManualLight(int percent, String msg) {
        final int safePercent = clampPercent(percent);

        if (b != null) b.tvAction.setText("Action: " + msg + " ...");

        firebase.writeMode("manual")
                .continueWithTask(task -> firebase.writeManualLightPercent(safePercent))
                .addOnSuccessListener(unused -> {
                    currentMode = "manual";
                    currentLightPercent = safePercent;
                    if (b != null) b.tvAction.setText("Action: " + msg + " ✅");
                })
                .addOnFailureListener(e -> {
                    if (b != null) b.tvAction.setText("Action: Lỗi (" + e + ")");
                });
    }

    private void writeManualBoth(int fanPercent, int lightPercent, String msg) {
        final int safeFanPercent = clampPercent(fanPercent);
        final int safeLightPercent = clampPercent(lightPercent);

        if (b != null) b.tvAction.setText("Action: " + msg + " ...");

        firebase.writeManualBothPercent(safeFanPercent, safeLightPercent)
                .addOnSuccessListener(unused -> {
                    currentMode = "manual";
                    currentFanPercent = safeFanPercent;
                    currentLightPercent = safeLightPercent;
                    if (b != null) b.tvAction.setText("Action: " + msg + " ✅");
                })
                .addOnFailureListener(e -> {
                    if (b != null) b.tvAction.setText("Action: Lỗi (" + e + ")");
                });
    }

    private boolean isAutoCommand(String text) {
        return containsAny(text, "tu dong", "che do tu dong", "bat tu dong", "bat auto",
                "chuyen sang tu dong", "chuyen auto", "de tu dong", "auto");
    }

    private boolean isManualCommand(String text) {
        return containsAny(text, "thu cong", "bang tay", "manual", "che do thu cong",
                "che do chinh tay", "bat manual", "chuyen sang thu cong",
                "chuyen manual", "de toi chinh tay", "toi tu dieu khien");
    }

    private boolean isTurnOnAllCommand(String text) {
        return containsAny(text, "bat tat ca", "mo tat ca", "bat toan bo", "mo het",
                "bat het", "bat ca hai", "bat quat va den", "bat den va quat",
                "mo quat va den", "mo den va quat");
    }

    private boolean isTurnOffAllCommand(String text) {
        return containsAny(text, "tat tat ca", "tat het", "tat toan bo", "tat ca thiet bi",
                "tat ca", "tat quat va den", "tat den va quat");
    }

    private boolean isTurnOnCommand(String text) {
        return containsAny(text, "bat", "mo", "khoi dong", "cho chay", "bat len", "mo len");
    }

    private boolean isTurnOffCommand(String text) {
        return containsAny(text, "tat", "dong", "ngat", "dung", "tat di");
    }

    private boolean isIncreaseCommand(String text) {
        return containsAny(text, "tang", "tang len", "them", "manh hon", "cao hon");
    }

    private boolean isDecreaseCommand(String text) {
        return containsAny(text, "giam", "giam xuong", "bot", "nhe lai", "thap xuong");
    }

    private boolean containsAny(String text, String... keywords) {
        for (String k : keywords) {
            if (text.contains(k)) return true;
        }
        return false;
    }

    private int extractPercent(String text) {
        Pattern p = Pattern.compile("(\\d{1,3})\\s*(%|phan tram|percent)?");
        Matcher m = p.matcher(text);
        if (m.find()) {
            try {
                int v = Integer.parseInt(m.group(1));
                return clampPercent(v);
            } catch (Exception ignored) {
            }
        }
        return -1;
    }

    private int extractDeltaOrDefault(String text, int defaultStep) {
        int p = extractPercent(text);
        return p >= 0 ? p : defaultStep;
    }

    private String normalizeText(String input) {
        if (input == null) return "";
        String text = input.toLowerCase(Locale.ROOT).trim();
        text = Normalizer.normalize(text, Normalizer.Form.NFD);
        text = text.replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        text = text.replace("%", " % ");
        text = text.replaceAll("[^a-z0-9%\\s]", " ");
        text = text.replaceAll("\\s+", " ").trim();
        text = text.replace("mo", "bat");
        text = text.replace("dong", "tat");
        text = text.replace("phan tram", "%");
        text = text.replace("thu cong", "manual");
        text = text.replace("bang tay", "manual");
        text = text.replace("tu dong", "auto");
        return text;
    }

    private int clampPercent(int value) {
        return Math.max(0, Math.min(100, value));
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        b = null;
    }
}