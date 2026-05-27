package com.example.aiot;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import com.example.aiot.databinding.ActivityMainBinding;

public class MainActivity extends AppCompatActivity {

    private ActivityMainBinding b;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

//        // Chưa login -> đá qua LoginActivity
//        if (!AppPrefs.hasToken(this)) {
//            startActivity(new Intent(this, LoginActivity.class));
//            finish();
//            return;
//        }

        b = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(b.getRoot());

        // default tab
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(R.id.container, new HomeFragment())
                    .commit();
        }

        b.bottomNav.setOnItemSelectedListener(item -> {
            int id = item.getItemId();

            if (id == R.id.nav_home) {
                getSupportFragmentManager().beginTransaction()
                        .replace(R.id.container, new HomeFragment()).commit();
                return true;
            } else if (id == R.id.nav_voice) {
                getSupportFragmentManager().beginTransaction()
                        .replace(R.id.container, new VoiceFragment()).commit();
                return true;
            } else if (id == R.id.nav_logs) {
                getSupportFragmentManager().beginTransaction()
                        .replace(R.id.container, new LogsFragment()).commit();
                return true;
            } else if (id == R.id.nav_settings) {
                getSupportFragmentManager().beginTransaction()
                        .replace(R.id.container, new SettingsFragment()).commit();
                return true;
            }

            return false;
        });
    }
}
