package com.example.aiot;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.aiot.databinding.FragmentSettingsBinding;

public class SettingsFragment extends Fragment {

    private FragmentSettingsBinding b;
    private FirebaseManager firebase;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        b = FragmentSettingsBinding.inflate(inflater, container, false);
        firebase = new FirebaseManager();

        b.tvUserName.setText(AppPrefs.getUserName(requireContext()));
        b.tvUserSub.setText("Firebase Realtime Database");

        b.btnServerSettings.setOnClickListener(v ->
                b.tvResult.setText("Result: App đang dùng Firebase, không dùng IP/Port cho điều khiển realtime"));

        b.btnTest.setOnClickListener(v -> {
            b.tvResult.setText("Result: testing Firebase...");
            firebase.writeTestPing()
                    .addOnSuccessListener(unused -> b.tvResult.setText("Result: Firebase OK ✅"))
                    .addOnFailureListener(e -> b.tvResult.setText("Result: Firebase FAIL ❌ (" + e.getMessage() + ")"));
        });

        b.btnLogout.setOnClickListener(v -> {
            AppPrefs.clearAuth(requireContext());
            startActivity(new Intent(requireContext(), LoginActivity.class));
            requireActivity().finish();
        });

        return b.getRoot();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        b = null;
    }
}