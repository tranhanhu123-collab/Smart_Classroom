package com.example.aiot;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.*;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONObject;

public class LoginActivity extends AppCompatActivity {

    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // If already logged in -> go Main
        if (AppPrefs.hasToken(this)) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_login);

        EditText edUser = findViewById(R.id.edUser);
        EditText edPass = findViewById(R.id.edPass);
        Button btnLogin = findViewById(R.id.btnLogin);
        TextView tvResult = findViewById(R.id.tvLoginResult);

        btnLogin.setOnClickListener(v -> {
            String u = edUser.getText().toString().trim();
            String p = edPass.getText().toString().trim();

            if (u.isEmpty() || p.isEmpty()) {
                tvResult.setText("Result: thiếu username/password");
                return;
            }

            tvResult.setText("Result: logging in...");

            Api.login(this, u, p, new Api.CB() {
                @Override public void ok(JSONObject j) {
                    main.post(() -> {
                        String token = j.optString("access_token", "");
                        if (token.isEmpty()) {
                            tvResult.setText("Result: login fail (no token)");
                            return;
                        }

                        AppPrefs.setToken(LoginActivity.this, token);

                        JSONObject user = j.optJSONObject("user");
                        if (user != null) {
                            AppPrefs.setUser(LoginActivity.this,
                                    user.optString("name", "User"),
                                    user.optString("email", ""),
                                    user.optString("role", "Room manager"));
                        } else {
                            // fallback
                            AppPrefs.setUser(LoginActivity.this, "User", "", "Room manager");
                        }

                        tvResult.setText("Result: OK ✅");
                        startActivity(new Intent(LoginActivity.this, MainActivity.class));
                        finish();
                    });
                }

                @Override public void err(String e) {
                    main.post(() -> tvResult.setText("Result: FAIL ❌ (" + e + ")"));
                }
            });
        });
    }
}
