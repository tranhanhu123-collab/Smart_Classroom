package com.example.aiot;

import android.os.Bundle;
import android.widget.*;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

public class ServerSettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_server_settings);

        EditText edIp = findViewById(R.id.edIp);
        EditText edPort = findViewById(R.id.edPort);
        Button btnSave = findViewById(R.id.btnSave);

        edIp.setText(AppPrefs.getIp(this));
        edPort.setText(String.valueOf(AppPrefs.getPort(this)));

        btnSave.setOnClickListener(v -> {
            String ip = edIp.getText().toString().trim();
            String portStr = edPort.getText().toString().trim();

            int port = 0;
            try { port = Integer.parseInt(portStr); } catch (Exception ignored) {}

            if (ip.isEmpty() || port <= 0) {
                Toast.makeText(this, "IP/Port không hợp lệ", Toast.LENGTH_SHORT).show();
                return;
            }

            AppPrefs.setServer(this, ip, port);
            Toast.makeText(this, "Đã lưu", Toast.LENGTH_SHORT).show();
            finish();
        });
    }
}
