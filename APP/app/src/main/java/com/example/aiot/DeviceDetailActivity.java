package com.example.aiot;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.ValueEventListener;

public class DeviceDetailActivity extends AppCompatActivity {

    public static final String EXTRA_DEVICE = "device";

    private TextView tvTitle, tvLevel, tvHint;
    private SwitchMaterial swPower;
    private SeekBar sbLevel;
    private Button btnApply;

    private FirebaseManager firebase;

    private String device = "light";
    private int level = 0;
    private boolean suppressUi = false;

    private ValueEventListener controlListener;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_device_detail);

        firebase = new FirebaseManager();

        tvTitle = findViewById(R.id.tvTitle);
        swPower = findViewById(R.id.swPower);
        tvLevel = findViewById(R.id.tvLevel);
        sbLevel = findViewById(R.id.sbLevel);
        btnApply = findViewById(R.id.btnApply);
        tvHint = findViewById(R.id.tvHint);

        Intent it = getIntent();
        if (it != null) {
            String dev = it.getStringExtra(EXTRA_DEVICE);
            if (dev != null && !dev.trim().isEmpty()) {
                device = dev.trim().toLowerCase();
            }
        }

        tvTitle.setText(device.equals("fan") ? "Fan" : "Light");
        sbLevel.setMax(100);

        swPower.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressUi) return;
            if (!isChecked) level = 0;
            else if (level == 0) level = device.equals("fan") ? 60 : 70;
            updateUi();
        });

        sbLevel.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || suppressUi) return;
                level = clamp(progress);
                updateUi();
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) { }
            @Override public void onStopTrackingTouch(SeekBar seekBar) { }
        });

        btnApply.setOnClickListener(v -> send());

        updateUi();
    }

    @Override
    protected void onStart() {
        super.onStart();
        observeControl();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (controlListener != null) {
            firebase.controlRef().removeEventListener(controlListener);
        }
    }

    private void observeControl() {
        controlListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                int pwm;
                if ("fan".equals(device)) {
                    pwm = FirebaseManager.readInt(snapshot, "fan_pwm_manual");
                    level = firebase.fanPwmToPercent(pwm);
                } else {
                    pwm = FirebaseManager.readInt(snapshot, "light_pwm_manual");
                    level = firebase.lightPwmToPercent(pwm);
                }

                suppressUi = true;
                swPower.setChecked(level > 0);
                sbLevel.setProgress(level);
                suppressUi = false;

                updateUi();
            }

            @Override
            public void onCancelled(DatabaseError error) {
                Toast.makeText(DeviceDetailActivity.this, error.getMessage(), Toast.LENGTH_SHORT).show();
            }
        };

        firebase.controlRef().addValueEventListener(controlListener);
    }

    private void updateUi() {
        suppressUi = true;
        swPower.setChecked(level > 0);
        sbLevel.setProgress(level);
        tvLevel.setText("Level: " + level + "%");

        if ("fan".equals(device)) {
            tvHint.setText("Hint: Quạt 1%..100% sẽ được đổi sang PWM 80..255");
        } else {
            tvHint.setText("Hint: Đèn 0%..100% sẽ được đổi sang PWM 0..255");
        }

        suppressUi = false;
    }

    private void send() {
        if ("fan".equals(device)) {
            firebase.writeMode("manual")
                    .continueWithTask(task -> firebase.writeManualFanPercent(level))
                    .addOnSuccessListener(unused ->
                            Toast.makeText(this, "Đã ghi fan_pwm_manual", Toast.LENGTH_SHORT).show())
                    .addOnFailureListener(e ->
                            Toast.makeText(this, "Lỗi: " + e.getMessage(), Toast.LENGTH_SHORT).show());
        } else {
            firebase.writeMode("manual")
                    .continueWithTask(task -> firebase.writeManualLightPercent(level))
                    .addOnSuccessListener(unused ->
                            Toast.makeText(this, "Đã ghi light_pwm_manual", Toast.LENGTH_SHORT).show())
                    .addOnFailureListener(e ->
                            Toast.makeText(this, "Lỗi: " + e.getMessage(), Toast.LENGTH_SHORT).show());
        }
    }

    private int clamp(int v) {
        return Math.max(0, Math.min(100, v));
    }
}