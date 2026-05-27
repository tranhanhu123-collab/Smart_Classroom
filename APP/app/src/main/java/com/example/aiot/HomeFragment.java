package com.example.aiot;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.SeekBar;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.aiot.databinding.FragmentHomeBinding;
import com.github.mikephil.charting.components.Description;
import com.github.mikephil.charting.data.Entry;
import com.github.mikephil.charting.data.LineData;
import com.github.mikephil.charting.data.LineDataSet;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

import java.util.ArrayList;
import java.util.Locale;

public class HomeFragment extends Fragment {

    private FragmentHomeBinding b;
    private FirebaseManager firebase;
    private final Handler main = new Handler(Looper.getMainLooper());

    private static final long DEBOUNCE_MS = 200;

    private Runnable pendingLight;
    private Runnable pendingFan;

    private DatabaseReference sensorRef;
    private DatabaseReference aiRef;
    private DatabaseReference controlRef;
    private DatabaseReference outputRef;

    private ValueEventListener sensorListener;
    private ValueEventListener aiListener;
    private ValueEventListener controlListener;
    private ValueEventListener outputListener;

    private double temp = 0;
    private double hum = 0;
    private double lux = 0;
    private int people = 0;

    private int lightManualPercent = 0;
    private int fanManualPercent = 0;

    private int lightOutputPercent = 0;
    private int fanOutputPercent = 0;

    private boolean suppressUi = false;
    private boolean draggingLight = false;
    private boolean draggingFan = false;

    private enum ControlMode { MANUAL, AUTO }
    private ControlMode controlMode = ControlMode.MANUAL;

    private enum Metric { TEMP, HUM, LUX, PEOPLE }
    private Metric metric = Metric.TEMP;

    private final ArrayList<Float> histTemp = new ArrayList<>();
    private final ArrayList<Float> histHum = new ArrayList<>();
    private final ArrayList<Float> histLux = new ArrayList<>();
    private final ArrayList<Float> histPeople = new ArrayList<>();
    private static final int HIST_MAX = 40;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        b = FragmentHomeBinding.inflate(inflater, container, false);
        firebase = new FirebaseManager();

        setupChart();
        setupMetricChips();
        setupModeChips();
        setupControls();

        b.btnRefresh.setOnClickListener(v -> {
            if (!isAdded()) return;
            Toast.makeText(requireContext(), "Firebase đang cập nhật realtime", Toast.LENGTH_SHORT).show();
        });

        updateModeUi();
        updateControlUi();
        updateSensorCards();
        updatePeopleCard();
        renderChart();

        return b.getRoot();
    }

    @Override
    public void onStart() {
        super.onStart();
        attachFirebaseListeners();
    }

    @Override
    public void onStop() {
        super.onStop();
        detachFirebaseListeners();
    }

    private void attachFirebaseListeners() {
        sensorRef = firebase.sensorRef();
        aiRef = firebase.aiRef();
        controlRef = firebase.controlRef();
        outputRef = firebase.outputRef();

        sensorListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                temp = FirebaseManager.readDouble(snapshot, "temperature");
                hum = FirebaseManager.readDouble(snapshot, "humidity");
                lux = FirebaseManager.readDouble(snapshot, "lux");

                addHist(histTemp, (float) temp);
                addHist(histHum, (float) hum);
                addHist(histLux, (float) lux);

                updateSensorCards();
                renderChart();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                showToast(error.getMessage());
            }
        };

        aiListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                people = FirebaseManager.readInt(snapshot, "people_count");
                addHist(histPeople, (float) people);
                updatePeopleCard();
                renderChart();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                showToast(error.getMessage());
            }
        };

        controlListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                String mode = FirebaseManager.readString(snapshot, "mode");
                controlMode = "auto".equalsIgnoreCase(mode) ? ControlMode.AUTO : ControlMode.MANUAL;

                int fanPwm = FirebaseManager.readInt(snapshot, "fan_pwm_manual");
                int lightPwm = FirebaseManager.readInt(snapshot, "light_pwm_manual");

                fanManualPercent = firebase.fanPwmToPercent(fanPwm);
                lightManualPercent = firebase.lightPwmToPercent(lightPwm);

                updateModeUi();
                updateControlUi();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                showToast(error.getMessage());
            }
        };

        outputListener = new ValueEventListener() {
            @Override
            public void onDataChange(@NonNull DataSnapshot snapshot) {
                int fanPwm = FirebaseManager.readInt(snapshot, "fan_pwm");
                int lightPwm = FirebaseManager.readInt(snapshot, "light_pwm");

                fanOutputPercent = firebase.fanPwmToPercent(fanPwm);
                lightOutputPercent = firebase.lightPwmToPercent(lightPwm);

                updateControlUi();
            }

            @Override
            public void onCancelled(@NonNull DatabaseError error) {
                showToast(error.getMessage());
            }
        };

        sensorRef.addValueEventListener(sensorListener);
        aiRef.addValueEventListener(aiListener);
        controlRef.addValueEventListener(controlListener);
        outputRef.addValueEventListener(outputListener);
    }

    private void detachFirebaseListeners() {
        firebase.removeListener(sensorRef, sensorListener);
        firebase.removeListener(aiRef, aiListener);
        firebase.removeListener(controlRef, controlListener);
        firebase.removeListener(outputRef, outputListener);
    }

    private void setupModeChips() {
        b.cgControlMode.setOnCheckedChangeListener((group, checkedId) -> {
            if (suppressUi || checkedId == View.NO_ID) return;

            ControlMode newMode = (checkedId == b.chAutoMode.getId())
                    ? ControlMode.AUTO : ControlMode.MANUAL;

            if (controlMode == newMode) return;

            controlMode = newMode;
            updateModeUi();
            updateControlUi();

            firebase.writeMode(controlMode == ControlMode.AUTO ? "auto" : "manual")
                    .addOnFailureListener(e -> showToast("Lỗi ghi mode: " + e.getMessage()));
        });
    }

    private void setupControls() {
        b.swLight.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressUi) return;
            if (controlMode != ControlMode.MANUAL) {
                updateControlUi();
                return;
            }

            int newPercent = isChecked ? (lightManualPercent == 0 ? 70 : lightManualPercent) : 0;
            lightManualPercent = newPercent;
            updateControlUi();
            publishLight(newPercent);
        });

        b.swFan.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressUi) return;
            if (controlMode != ControlMode.MANUAL) {
                updateControlUi();
                return;
            }

            int newPercent = isChecked ? (fanManualPercent == 0 ? 60 : fanManualPercent) : 0;
            fanManualPercent = newPercent;
            updateControlUi();
            publishFan(newPercent);
        });

        b.sbLight.setMax(100);
        b.sbLight.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                draggingLight = true;
            }

            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || suppressUi) return;
                if (controlMode != ControlMode.MANUAL) {
                    updateControlUi();
                    return;
                }

                lightManualPercent = clamp(progress);
                b.tvLightLevel.setText("Mức đèn: " + lightManualPercent + "%");
                b.swLight.setChecked(lightManualPercent > 0);

                if (pendingLight != null) main.removeCallbacks(pendingLight);
                pendingLight = () -> publishLight(lightManualPercent);
                main.postDelayed(pendingLight, DEBOUNCE_MS);
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                draggingLight = false;
                if (controlMode != ControlMode.MANUAL) {
                    updateControlUi();
                    return;
                }
                lightManualPercent = clamp(seekBar.getProgress());
                publishLight(lightManualPercent);
            }
        });

        b.sbFan.setMax(100);
        b.sbFan.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                draggingFan = true;
            }

            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser || suppressUi) return;
                if (controlMode != ControlMode.MANUAL) {
                    updateControlUi();
                    return;
                }

                fanManualPercent = clamp(progress);
                b.tvFanLevel.setText("Mức quạt: " + fanManualPercent + "%");
                b.swFan.setChecked(fanManualPercent > 0);

                if (pendingFan != null) main.removeCallbacks(pendingFan);
                pendingFan = () -> publishFan(fanManualPercent);
                main.postDelayed(pendingFan, DEBOUNCE_MS);
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                draggingFan = false;
                if (controlMode != ControlMode.MANUAL) {
                    updateControlUi();
                    return;
                }
                fanManualPercent = clamp(seekBar.getProgress());
                publishFan(fanManualPercent);
            }
        });
    }

    private void publishLight(int percent) {
        firebase.writeManualLightPercent(percent)
                .addOnFailureListener(e -> showToast("Lỗi ghi đèn: " + e.getMessage()));
    }

    private void publishFan(int percent) {
        firebase.writeManualFanPercent(percent)
                .addOnFailureListener(e -> showToast("Lỗi ghi quạt: " + e.getMessage()));
    }

    private void updateModeUi() {
        suppressUi = true;
        boolean isManual = controlMode == ControlMode.MANUAL;
        b.chManualMode.setChecked(isManual);
        b.chAutoMode.setChecked(!isManual);
        b.tvModeStatus.setText(isManual ? "Đang ở chế độ Manual" : "Đang ở chế độ Auto");
        suppressUi = false;
    }

    private void updateControlUi() {
        suppressUi = true;

        boolean isManual = controlMode == ControlMode.MANUAL;

        int shownLight = isManual ? lightManualPercent : lightOutputPercent;
        int shownFan = isManual ? fanManualPercent : fanOutputPercent;

        b.swLight.setChecked(shownLight > 0);
        b.swFan.setChecked(shownFan > 0);

        b.tvLightLevel.setText("Mức đèn: " + shownLight + "%");
        b.tvFanLevel.setText("Mức quạt: " + shownFan + "%");

        if (!draggingLight) b.sbLight.setProgress(shownLight);
        if (!draggingFan) b.sbFan.setProgress(shownFan);

        b.swLight.setEnabled(isManual);
        b.swFan.setEnabled(isManual);
        b.sbLight.setEnabled(isManual);
        b.sbFan.setEnabled(isManual);

        float alpha = isManual ? 1f : 0.5f;
        b.swLight.setAlpha(alpha);
        b.swFan.setAlpha(alpha);
        b.sbLight.setAlpha(alpha);
        b.sbFan.setAlpha(alpha);
        b.tvLightLevel.setAlpha(alpha);
        b.tvFanLevel.setAlpha(alpha);

        suppressUi = false;
    }

    private void updateSensorCards() {
        b.tvTempValue.setText(String.format(Locale.US, "%.1f °C", temp));
        b.tvHumValue.setText(String.format(Locale.US, "%.0f %%", hum));
        b.tvLuxValue.setText(String.format(Locale.US, "%.0f lux", lux));

        if (b.tvTempHint != null) {
            b.tvTempHint.setText(temp < 18 ? "Cold" : (temp <= 30 ? "Normal" : "Hot"));
        }
        if (b.tvHumHint != null) {
            b.tvHumHint.setText(hum < 40 ? "Dry" : (hum <= 70 ? "Normal" : "Humid"));
        }
        if (b.tvLuxHint != null) {
            b.tvLuxHint.setText(lux < 150 ? "Dark" : (lux <= 600 ? "Normal" : "Bright"));
        }
    }

    private void updatePeopleCard() {
        b.tvPeopleBig.setText(String.valueOf(people));
        b.tvPeopleHint.setText("AI realtime");
    }

    private void setupChart() {
        Description d = new Description();
        d.setText("");
        b.lineChart.setDescription(d);
    }

    private void setupMetricChips() {
        b.cgMetric.setOnCheckedChangeListener((group, checkedId) -> {
            if (checkedId == b.chTemp.getId()) metric = Metric.TEMP;
            else if (checkedId == b.chHum.getId()) metric = Metric.HUM;
            else if (checkedId == b.chLux.getId()) metric = Metric.LUX;
            else if (checkedId == b.chPeople.getId()) metric = Metric.PEOPLE;
            renderChart();
        });
    }

    private void addHist(ArrayList<Float> list, float v) {
        list.add(v);
        while (list.size() > HIST_MAX) {
            list.remove(0);
        }
    }

    private ArrayList<Float> currentHist() {
        switch (metric) {
            case HUM:
                return histHum;
            case LUX:
                return histLux;
            case PEOPLE:
                return histPeople;
            default:
                return histTemp;
        }
    }

    private void renderChart() {
        ArrayList<Float> data = currentHist();
        ArrayList<Entry> entries = new ArrayList<>();

        for (int i = 0; i < data.size(); i++) {
            entries.add(new Entry(i, data.get(i)));
        }

        LineDataSet ds = new LineDataSet(entries, "");
        ds.setDrawCircles(false);
        ds.setLineWidth(2f);
        ds.setDrawValues(false);

        b.lineChart.setData(new LineData(ds));
        b.lineChart.invalidate();
    }

    private int clamp(int v) {
        return Math.max(0, Math.min(100, v));
    }

    private void showToast(String msg) {
        if (!isAdded()) return;
        Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (pendingLight != null) main.removeCallbacks(pendingLight);
        if (pendingFan != null) main.removeCallbacks(pendingFan);
        b = null;
    }
}